package io.github.mixajlo.moto11.data

import io.github.mixajlo.moto11.R

/**
 * The icons a rider can pick for an output (ADR-0021). The ESP stores only the number
 * (firmware out_names.h: 0 switch, 1 fog, 2 grips, 3 seat, 4 charger, 5 light), so the order
 * here must not change. Each icon has its own shape and a word, never just a colour.
 */
enum class OutputIcon(val id: Int, val label: String, val drawable: Int) {
    SWITCH(0, "Relay", R.drawable.ic_tile_output),          // the plain relay: name "Relay <n>"
    FOG(1, "Fog lights", R.drawable.ic_tile_fog),
    GRIPS(2, "Heated grips", R.drawable.ic_tile_grips),
    SEAT(3, "Heated seat", R.drawable.ic_out_seat),
    CHARGER(4, "Charging", R.drawable.ic_out_charger),     // battery + bolt
    LIGHT(5, "Aux lights", R.drawable.ic_out_light);        // high-beam symbol

    companion object {
        fun of(id: Int): OutputIcon = entries.firstOrNull { it.id == id } ?: SWITCH
    }
}
