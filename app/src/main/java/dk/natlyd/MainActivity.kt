package dk.natlyd

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var levelGroup: MaterialButtonToggleGroup
    private lateinit var slider: Slider
    private lateinit var levelText: TextView
    private lateinit var statusText: TextView

    /** Sættes mens vi selv opdaterer knapper/skyder, så lytterne ikke reagerer. */
    private var syncing = false

    private val presetButtons = mapOf(R.id.btn100 to 100, R.id.btn50 to 50, R.id.btn30 to 30)

    private val handler = Handler(Looper.getMainLooper())
    private val statusUpdater = object : Runnable {
        override fun run() {
            syncUi()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        levelGroup = findViewById(R.id.levelGroup)
        slider = findViewById(R.id.slider)
        levelText = findViewById(R.id.levelText)
        statusText = findViewById(R.id.statusText)

        levelGroup.addOnButtonCheckedListener { _, id, isChecked ->
            if (syncing) return@addOnButtonCheckedListener
            if (isChecked) {
                setLevel(presetButtons.getValue(id))
            } else {
                // Et tryk på den allerede valgte knap må ikke fravælge den.
                handler.post { syncUi() }
            }
        }

        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !syncing) setLevel(value.roundToInt())
        }

        val advanced = findViewById<LinearLayout>(R.id.advanced)
        val more = findViewById<Button>(R.id.moreButton)
        more.setOnClickListener {
            val show = advanced.visibility != View.VISIBLE
            advanced.visibility = if (show) View.VISIBLE else View.GONE
            more.text = if (show) "Færre indstillinger ▴" else "Flere indstillinger ▾"
        }

        val modeGroup = findViewById<RadioGroup>(R.id.modeGroup)
        modeGroup.check(if (prefs.globalMode) R.id.modeGlobal else R.id.modeSession)
        modeGroup.setOnCheckedChangeListener { _, id ->
            prefs.globalMode = id == R.id.modeGlobal
            VolumeService.instance?.apply()
            syncUi()
        }

        val headphones = findViewById<MaterialCheckBox>(R.id.headphonesOnly)
        headphones.isChecked = prefs.headphonesOnly
        headphones.setOnCheckedChangeListener { _, checked ->
            prefs.headphonesOnly = checked
            VolumeService.instance?.apply()
            syncUi()
        }

        syncUi()
        // Start tjenesten igen, hvis den var slået til (fx efter genstart af telefonen).
        if (prefs.enabled && VolumeService.instance == null) VolumeService.start(this)
    }

    override fun onResume() {
        super.onResume()
        handler.post(statusUpdater)
    }

    override fun onPause() {
        handler.removeCallbacks(statusUpdater)
        super.onPause()
    }

    /** 100 % = dæmpning slået fra; alt under 100 % = dæmpning slået til med det niveau. */
    private fun setLevel(percent: Int) {
        if (percent >= 100) {
            if (prefs.enabled) {
                prefs.enabled = false
                VolumeService.stop(this)
            }
        } else {
            prefs.percent = percent
            if (!prefs.enabled) {
                prefs.enabled = true
                askNotificationPermission()
                VolumeService.start(this)
            } else {
                VolumeService.instance?.apply()
            }
        }
        syncUi()
        handler.postDelayed({ syncUi() }, 300)
    }

    private val currentLevel: Int get() = if (prefs.enabled) prefs.percent else 100

    private fun syncUi() {
        syncing = true
        val level = currentLevel
        val buttonId = presetButtons.entries.firstOrNull { it.value == level }?.key
        if (buttonId != null) {
            if (levelGroup.checkedButtonId != buttonId) levelGroup.check(buttonId)
        } else {
            levelGroup.clearChecked()
        }
        if (slider.value.roundToInt() != level) slider.value = level.toFloat()
        syncing = false

        levelText.text = if (level >= 100) "100 % (ingen dæmpning)"
        else "$level % af normal lydstyrke (${"%.1f".format(Prefs.percentToDb(level))} dB)"
        updateStatus()
    }

    private fun updateStatus() {
        val s = VolumeService.instance
        val lines = mutableListOf<String>()
        if (s == null || !prefs.enabled) {
            lines += "Dæmpning er slået fra."
        } else {
            if (prefs.headphonesOnly) {
                lines += if (s.headphonesConnected()) "Hovedtelefoner forbundet – dæmper."
                else "Ingen hovedtelefoner – dæmper ikke lige nu."
            }
            if (prefs.globalMode) {
                lines += when {
                    s.globalActive -> "✅ Dæmper al lyd (${s.currentGainDb.roundToInt()} dB)."
                    s.globalFailed -> "❌ Telefonen tillod ikke at dæmpe al lyd. Prøv den anden tilstand."
                    else -> "Starter…"
                }
            } else {
                val active = s.activeSessionPackages
                lines += if (active.isEmpty()) {
                    "Ingen app har meldt sin lyd endnu. Start afspilning i fx Biblo. " +
                        "Sker der intet, understøtter appen det ikke – brug \"Al lyd\"."
                } else {
                    "✅ Dæmper: " + active.joinToString(", ")
                }
            }
            if (s.seenPackages.isNotEmpty()) {
                lines += "Apps der har meldt lyd: " + s.seenPackages.joinToString(", ")
            }
        }
        statusText.text = lines.joinToString("\n")
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
}
