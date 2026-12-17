plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Play upload key: never in the repo. tools/build-app.ps1 -Release sets these from the key file
// (default ~\.moto11\upload-key.jks) and the password you type; without them a release build
// stays unsigned (fine for checking that it builds, not for Play).
val uploadStore: String? = System.getenv("MOTO11_UPLOAD_STORE")
val uploadPassword: String? = System.getenv("MOTO11_UPLOAD_PASSWORD")

android {
    namespace = "io.github.mixajlo.moto11"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mixajlo.moto11"
        minSdk = 26
        targetSdk = 36          // Play: new apps and updates must target Android 16 since 2026-08-31
        // Bump versionCode by 1 for every upload to Play (Play refuses a code it has seen).
        versionCode = 4
        versionName = "0.4.0"
    }

    signingConfigs {
        if (uploadStore != null && uploadPassword != null) {
            create("upload") {
                storeFile = file(uploadStore)
                storePassword = uploadPassword
                keyAlias = System.getenv("MOTO11_UPLOAD_ALIAS") ?: "upload"
                keyPassword = uploadPassword       // PKCS12 key: one password for store and key
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // Android for Cars App Library: the templates Android Auto draws on the Venbas screen.
    implementation("androidx.car.app:app:1.7.0")
    // Debug-only prototype (src/debug): the bike status as an Android Auto media app.
    debugImplementation("androidx.media:media:1.7.0")

    // Phone/tablet screens: Jetpack Compose + Material 3 (one app, layout by screen width).
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // JVM unit tests (StatusCodecTest: the BLE byte format matches the firmware).
    testImplementation("junit:junit:4.13.2")
}
