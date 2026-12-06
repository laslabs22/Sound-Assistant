package dk.natlyd

import android.content.Context
import kotlin.math.log10

/** Gemte indstillinger. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("natlyd", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Lydstyrke i procent af normal (signal-amplitude), 1..100. */
    var percent: Int
        get() = sp.getInt("percent", 30)
        set(v) = sp.edit().putInt("percent", v.coerceIn(MIN_PERCENT, 100)).apply()

    /** true = dæmp alle apps (global), false = kun apps der melder deres lyd-session. */
    var globalMode: Boolean
        get() = sp.getBoolean("global", true)
        set(v) = sp.edit().putBoolean("global", v).apply()

    var headphonesOnly: Boolean
        get() = sp.getBoolean("headphonesOnly", false)
        set(v) = sp.edit().putBoolean("headphonesOnly", v).apply()

    val gainDb: Float get() = percentToDb(percent)

    companion object {
        const val MIN_PERCENT = 1
        fun percentToDb(percent: Int): Float = (20.0 * log10(percent / 100.0)).toFloat()
    }
}
