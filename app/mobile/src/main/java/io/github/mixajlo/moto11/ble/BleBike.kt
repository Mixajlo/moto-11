package io.github.mixajlo.moto11.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import io.github.mixajlo.moto11.data.BikeStatus
import java.util.UUID

/**
 * BLE client for the ESP's GATT service (ADR-0025). Finds the bike, connects, bonds (Android
 * asks for the PIN once), subscribes to STATUS and writes COMMANDs.
 *
 * - First time: scans for the moto-11 service UUID and remembers that bike's address.
 * - After that: connects straight to the remembered bike with autoConnect, so Android
 *   reconnects by itself whenever the bike comes into range (key on, walking up to it).
 * - GATT operations run one at a time (Android drops overlapping ones), from a small queue.
 *
 * Everything reported to [listener] happens on the main thread.
 */
@SuppressLint("MissingPermission")   // checked in hasPermissions() before anything runs
object BleBike {

    val SERVICE: UUID = UUID.fromString("6d6f7431-0001-4f0b-9a3c-2b1e5d7c8a90")
    val STATUS: UUID = UUID.fromString("6d6f7431-0002-4f0b-9a3c-2b1e5d7c8a90")
    val COMMAND: UUID = UUID.fromString("6d6f7431-0003-4f0b-9a3c-2b1e5d7c8a90")
    /** OUT1-OUT4 names (ADR-0021); missing on firmware older than 2026-12-13 (defaults are used). */
    val NAMES: UUID = UUID.fromString("6d6f7431-0008-4f0b-9a3c-2b1e5d7c8a90")
    private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    // Standard GAP service: Device Name = the bike's name, set on the ESP (`ble name`, or rename()).
    private val GAP: UUID = UUID.fromString("00001800-0000-1000-8000-00805f9b34fb")
    private val GAP_NAME: UUID = UUID.fromString("00002a00-0000-1000-8000-00805f9b34fb")

    private const val PREFS = "moto11"
    private const val KEY_ADDRESS = "bikeAddress"
    private const val KEY_NAME = "bikeName"
    private const val KEY_OUT_NAMES = "outputNames"   // last known, joined by NAMES_SEP
    private const val RETRY_MS = 3_000L
    private const val MTU = 185            // asked for on connect; 23 is the BLE default
    private var mtuNow = 23                // what the link actually agreed

    /** (latest status or null, one-line link description, connected and live, bike name). */
    var listener: ((BikeStatus?, String, Boolean, String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var running = false
    private var scanning = false
    private var gatt: BluetoothGatt? = null
    private var statusChar: BluetoothGattCharacteristic? = null
    private var commandChar: BluetoothGattCharacteristic? = null
    private var live = false
    private var last: BikeStatus? = null
    private var lastRaw: StatusCodec.Raw? = null
    private var namesChar: BluetoothGattCharacteristic? = null
    private var labels = StatusCodec.Labels.DEFAULT   // OUT1-OUT4 names + icons
    private var bikeName = "bike"
    private var pendingName: String? = null   // rename sent, applied when the write succeeds

    // One GATT operation in flight at a time.
    private val ops = ArrayDeque<() -> Boolean>()
    private var busy = false

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions(ctx: Context) = requiredPermissions().all {
        ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    fun start(ctx: Context) {
        app = ctx.applicationContext
        if (running) { report(); return }
        running = true
        connectOrScan()
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        stopScan()
        closeGatt()
        live = false
    }

    /** Forget the remembered bike (the Android bond stays; remove it in Bluetooth settings). */
    fun forget(ctx: Context) {
        prefs(ctx).edit().remove(KEY_ADDRESS).remove(KEY_NAME).apply()
        if (running) { stop(); start(ctx) }
    }

    fun rememberedAddress(ctx: Context): String? = prefs(ctx).getString(KEY_ADDRESS, null)

    /** Last known name of the remembered bike (shown while it is out of range). */
    fun rememberedName(ctx: Context): String? = prefs(ctx).getString(KEY_NAME, null)

    /** Rename the bike (stored on the ESP, seen by every phone). Null = sent, else why not. */
    fun rename(name: String): String? {
        StatusCodec.nameProblem(name)?.let { return it }
        if (!send(StatusCodec.rename(name))) return "Not connected to the bike"
        pendingName = name
        return null
    }

    /**
     * Name OUTn (stored on the ESP; every phone and the car screen see it). Null/blank name =
     * back to "Relay n". Null = sent, else why not. The ESP then notifies the new names.
     */
    fun renameOutput(output: Int, name: String?): String? {
        if (!name.isNullOrBlank()) StatusCodec.outputNameProblem(name)?.let { return it }
        if (namesChar == null && live) return "The bike's firmware is too old for output names"
        // The write is 2 + name bytes and must fit one packet (MTU - 3).
        val bytes = 2 + (name?.trim()?.toByteArray(Charsets.UTF_8)?.size ?: 0)
        if (live && bytes > mtuNow - 3) return "This link can't send a name that long; try a shorter one"
        return if (send(StatusCodec.renameOutput(output, name?.trim()))) null else "Not connected to the bike"
    }

    /** Pick OUTn's icon (stored on the ESP). Null = sent, else why not. */
    fun setOutputIcon(output: Int, icon: Int): String? {
        if (namesChar == null && live) return "The bike's firmware is too old for output icons"
        return if (send(StatusCodec.setOutputIcon(output, icon))) null else "Not connected to the bike"
    }

    /** Queue a COMMAND write. False if not connected (the caller shows the reason). */
    fun send(bytes: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = commandChar ?: return false
        if (!live) return false
        enqueue { write(g, c, bytes) }
        return true
    }

    // ---------------------------------------------------------------- connect / scan

    private fun connectOrScan() {
        if (!running) return
        if (!hasPermissions(app)) { report("Bluetooth permission needed: open moto-11 on this device and allow it"); return }
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            report("Bluetooth is off")
            retryLater()
            return
        }
        val addr = rememberedAddress(app)
        if (addr != null) {
            report("Waiting for the bike (key on, in range)")
            connect(adapter.getRemoteDevice(addr), autoConnect = true)
        } else {
            startScan()
        }
    }

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            main.post {
                if (!scanning) return@post
                stopScan()
                prefs(app).edit().putString(KEY_ADDRESS, result.device.address).apply()
                connect(result.device, autoConnect = false)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            main.post { scanning = false; report("Scan failed ($errorCode), retrying"); retryLater() }
        }
    }

    private fun startScan() {
        val scanner = app.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        if (scanner == null) { report("Bluetooth is off"); retryLater(); return }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, scanCb)
        scanning = true
        report("Searching for a moto-11 bike")
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        app.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(scanCb)
    }

    private fun connect(device: BluetoothDevice, autoConnect: Boolean) {
        closeGatt()
        bikeName = rememberedName(app) ?: device.name ?: device.address
        labels = StatusCodec.decodeLabels(prefs(app).getString(KEY_OUT_NAMES, null)?.toByteArray(Charsets.UTF_8))
        gatt = device.connectGatt(app, autoConnect, gattCb, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeGatt() {
        ops.clear(); busy = false
        statusChar = null; commandChar = null; namesChar = null
        mtuNow = 23
        gatt?.close()
        gatt = null
    }

    private fun retryLater() {
        if (running) main.postDelayed({ connectOrScan() }, RETRY_MS)
    }

    // ---------------------------------------------------------------- GATT callbacks

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (g != gatt) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    report("Connected to $bikeName, setting up")
                    // Give the stack a moment (bonded links encrypt first), then ask for bigger
                    // packets (a 32-byte output name doesn't fit the default 20) and discover.
                    main.postDelayed({
                        if (g == gatt && !g.requestMtu(MTU)) g.discoverServices()
                    }, 300)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    live = false
                    closeGatt()
                    report("Lost the bike, reconnecting")
                    retryLater()
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            // Whatever was agreed (the ESP may offer less), carry on with discovery.
            main.post { if (g == gatt) { mtuNow = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23; g.discoverServices() } }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                if (g != gatt) return@post
                val svc = g.getService(SERVICE)
                statusChar = svc?.getCharacteristic(STATUS)
                commandChar = svc?.getCharacteristic(COMMAND)
                namesChar = svc?.getCharacteristic(NAMES)
                if (statusChar == null || commandChar == null) {
                    report("$bikeName is not a moto-11 bike (forget it and search again)")
                    return@post
                }
                // The first read of an encrypted characteristic makes Android pair: it shows the
                // PIN prompt once, then the read completes (or fails and we retry below).
                enqueue { g.readCharacteristic(statusChar) }
            }
        }

        // API 33+ delivers the value as an argument; older versions only on the characteristic.
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            main.post { onRead(g, c, value, status) }
        }

        @Deprecated("API < 33")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION") val v = c.value ?: ByteArray(0)
            main.post { onRead(g, c, v, status) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            main.post { onNotify(g, c) { value } }
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION") val v = c.value ?: ByteArray(0)
            main.post { onNotify(g, c) { v } }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            main.post {
                if (g != gatt) return@post
                if (d.characteristic.uuid == NAMES) { next(); return@post }   // names subscribed
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    live = true
                    report()
                    // The names may have been changed from another phone or the console.
                    g.getService(GAP)?.getCharacteristic(GAP_NAME)?.let { n -> enqueue { g.readCharacteristic(n) } }
                    namesChar?.let { n ->
                        enqueue { g.readCharacteristic(n) }
                        enqueue { subscribe(g, n) }
                    }
                }
                else report("Could not switch on updates ($status)")
                next()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (status != BluetoothGatt.GATT_SUCCESS) report("Command not accepted ($status)")
                else pendingName?.let { setName(it) }
                pendingName = null
                next()
            }
        }
    }

    private fun onRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        if (g != gatt) return
        next()
        if (c.uuid == GAP_NAME) {
            if (status == BluetoothGatt.GATT_SUCCESS) setName(String(value, Charsets.UTF_8).trim())
            return
        }
        if (c.uuid == NAMES) {
            if (status == BluetoothGatt.GATT_SUCCESS) setOutputNames(value)
            return
        }
        if (c.uuid != STATUS) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            // Usually "insufficient authentication" while pairing is still going on.
            report("Pairing with $bikeName: enter the PIN on this device if asked")
            main.postDelayed({ if (g == gatt) enqueue { g.readCharacteristic(statusChar) } }, RETRY_MS)
            return
        }
        onStatusBytes(value)
        enqueue { subscribe(g, c) }
    }

    private fun setName(name: String) {
        if (name.isEmpty()) return
        bikeName = name
        prefs(app).edit().putString(KEY_NAME, name).apply()
        report()
    }

    /** A notification: STATUS carries its value; NAMES only says "changed", so read it in full. */
    private fun onNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: () -> ByteArray) {
        if (g != gatt) return
        if (c.uuid == NAMES) enqueue { g.readCharacteristic(c) }
        else onStatusBytes(value())
    }

    private fun setOutputNames(value: ByteArray) {
        labels = StatusCodec.decodeLabels(value)
        prefs(app).edit().putString(KEY_OUT_NAMES, StatusCodec.encodeLabels(labels)).apply()
        lastRaw?.let { last = StatusCodec.toStatus(it, labels) }
        report()
    }

    private fun onStatusBytes(value: ByteArray) {
        val raw = StatusCodec.decode(value)
        if (raw == null) { report("$bikeName sends an unknown format: update the app"); return }
        lastRaw = raw
        last = StatusCodec.toStatus(raw, labels)
        report()
    }

    // ---------------------------------------------------------------- GATT operations

    private fun enqueue(op: () -> Boolean) {
        ops.addLast(op)
        if (!busy) next()
    }

    /** Start the next queued operation (called when the previous one completes). */
    private fun next() {
        busy = false
        while (ops.isNotEmpty()) {
            val op = ops.removeFirst()
            if (op()) { busy = true; return }   // started: wait for its callback
        }
    }

    private fun subscribe(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: return false
        val v = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, v) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            d.value = v
            @Suppress("DEPRECATION")
            g.writeDescriptor(d)
        }
    }

    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, bytes, type) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.value = bytes
            c.writeType = type
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
    }

    // ---------------------------------------------------------------- reporting

    private fun report(text: String? = null) {
        val line = text ?: if (live) "Connected" else "Connecting to $bikeName"
        listener?.invoke(last, line, live, bikeName)   // last known values stay visible while reconnecting
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
