package dk.natlyd

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var enabledSwitch: MaterialSwitch
    private lateinit var slider: Slider
    private lateinit var levelText: TextView
    private lateinit var dbText: TextView
    private lateinit var statusText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val statusUpdater = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        enabledSwitch = findViewById(R.id.enabledSwitch)
        slider = findViewById(R.id.slider)
        levelText = findViewById(R.id.levelText)
        dbText = findViewById(R.id.dbText)
        statusText = findViewById(R.id.statusText)

        enabledSwitch.isChecked = prefs.enabled
        enabledSwitch.setOnCheckedChangeListener { _, checked -> setEnabled(checked) }

        slider.value = prefs.percent.toFloat()
        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) setPercent(value.roundToInt())
        }

        val presets = findViewById<LinearLayout>(R.id.presets)
        for (p in listOf(50, 30, 20, 10, 5)) {
            val b = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            b.text = "$p %"
            b.setOnClickListener {
                slider.value = p.toFloat()
                setPercent(p)
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.marginEnd = 6
            presets.addView(b, lp)
        }

        val modeGroup = findViewById<RadioGroup>(R.id.modeGroup)
        modeGroup.check(if (prefs.globalMode) R.id.modeGlobal else R.id.modeSession)
        modeGroup.setOnCheckedChangeListener { _, id ->
            prefs.globalMode = id == R.id.modeGlobal
            VolumeService.instance?.apply()
            updateStatus()
        }

        val headphones = findViewById<MaterialCheckBox>(R.id.headphonesOnly)
        headphones.isChecked = prefs.headphonesOnly
        headphones.setOnCheckedChangeListener { _, checked ->
            prefs.headphonesOnly = checked
            VolumeService.instance?.apply()
            updateStatus()
        }

        updateLevelText()
        // Start tjenesten igen, hvis den var slået til (fx efter genstart af telefonen).
        if (prefs.enabled && VolumeService.instance == null) VolumeService.start(this)
    }

    override fun onResume() {
        super.onResume()
        enabledSwitch.isChecked = prefs.enabled
        handler.post(statusUpdater)
    }

    override fun onPause() {
        handler.removeCallbacks(statusUpdater)
        super.onPause()
    }

    private fun setEnabled(enabled: Boolean) {
        prefs.enabled = enabled
        if (enabled) {
            askNotificationPermission()
            VolumeService.start(this)
        } else {
            VolumeService.stop(this)
        }
        handler.postDelayed({ updateStatus() }, 300)
    }

    private fun setPercent(p: Int) {
        prefs.percent = p
        updateLevelText()
        VolumeService.instance?.apply()
    }

    private fun updateLevelText() {
        levelText.text = "${prefs.percent} %"
        dbText.text = "af normal lydstyrke  (${"%.1f".format(prefs.gainDb)} dB)"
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
        enabledSwitch.isChecked = prefs.enabled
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
