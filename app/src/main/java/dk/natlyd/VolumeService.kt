package dk.natlyd

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Forgrundstjeneste, der holder en DynamicsProcessing-effekt med negativ forstærkning.
 *
 * - Global tilstand: effekten sættes på lyd-session 0 (det samlede output-mix),
 *   så alt lyd dæmpes. Det understøttes af de fleste telefoner (også Samsung),
 *   selv om Android officielt har markeret det som forældet.
 * - Session-tilstand: effekten sættes kun på de afspillere, der melder deres
 *   lyd-session (ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION), som equalizer-apps bruger.
 */
class VolumeService : Service() {

    companion object {
        private const val TAG = "NatLyd"
        private const val CHANNEL_ID = "natlyd"
        private const val NOTIF_ID = 1
        const val ACTION_STOP = "dk.natlyd.STOP"

        @Volatile
        var instance: VolumeService? = null
            private set

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, VolumeService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VolumeService::class.java))
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var audioManager: AudioManager
    private val handler = Handler(Looper.getMainLooper())

    private var globalEffect: DynamicsProcessing? = null
    var globalFailed = false
        private set

    /** Åbne sessioner meldt af andre apps: sessionId -> pakkenavn. */
    private val openSessions = linkedMapOf<Int, String>()
    private val sessionEffects = mutableMapOf<Int, DynamicsProcessing>()

    /** Apps der har meldt en session, mens tjenesten kørte. */
    val seenPackages = linkedSetOf<String>()

    var currentGainDb = 0f
        private set

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: "ukendt"
            if (session <= 0) return
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    openSessions[session] = pkg
                    seenPackages.add(pkg)
                }
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    openSessions.remove(session)
                    sessionEffects.remove(session)?.release()
                }
            }
            apply()
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = apply()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = apply()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        instance = this

        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        ContextCompat.registerReceiver(this, sessionReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        audioManager.registerAudioDeviceCallback(deviceCallback, handler)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (intent?.action == ACTION_STOP) {
            prefs.enabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (!prefs.enabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        apply()
        return START_STICKY
    }

    override fun onDestroy() {
        try { unregisterReceiver(sessionReceiver) } catch (_: Exception) {}
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        releaseGlobal()
        releaseSessions()
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Anvender de aktuelle indstillinger. Kaldes også fra appen når skyderen flyttes. */
    fun apply() {
        val active = !prefs.headphonesOnly || headphonesConnected()
        currentGainDb = if (active) prefs.gainDb else 0f

        if (prefs.globalMode) {
            releaseSessions()
            if (globalEffect == null) {
                globalEffect = createEffect(0)
                globalFailed = globalEffect == null
            }
            globalEffect?.let { setGain(it, currentGainDb) }
        } else {
            releaseGlobal()
            globalFailed = false
            for (session in openSessions.keys) {
                val effect = sessionEffects[session] ?: createEffect(session)?.also { sessionEffects[session] = it }
                effect?.let { setGain(it, currentGainDb) }
            }
        }
        updateNotification()
    }

    fun headphonesConnected(): Boolean {
        val types = mutableSetOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            types.add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            types.add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in types }
    }

    val activeSessionPackages: List<String> get() = sessionEffects.keys.mapNotNull { openSessions[it] }.distinct()

    val globalActive: Boolean get() = globalEffect != null

    private fun createEffect(session: Int): DynamicsProcessing? = try {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2,      // kanaler
            false, 0, // pre-EQ
            false, 0, // multibånds-kompressor
            false, 0, // post-EQ
            false,    // limiter
        ).build()
        DynamicsProcessing(Int.MAX_VALUE, session, config).also { it.enabled = true }
    } catch (e: Exception) {
        Log.w(TAG, "Kunne ikke oprette effekt på session $session", e)
        null
    }

    private fun setGain(effect: DynamicsProcessing, db: Float) {
        try {
            effect.setInputGainAllChannelsTo(db)
            if (!effect.enabled) effect.enabled = true
        } catch (e: Exception) {
            Log.w(TAG, "Kunne ikke sætte forstærkning", e)
        }
    }

    private fun releaseGlobal() {
        globalEffect?.let { try { it.release() } catch (_: Exception) {} }
        globalEffect = null
    }

    private fun releaseSessions() {
        sessionEffects.values.forEach { try { it.release() } catch (_: Exception) {} }
        sessionEffects.clear()
    }

    // ---- Notifikation ----

    private fun startInForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Dæmpning aktiv", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
    }

    private fun updateNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        try { nm.notify(NOTIF_ID, buildNotification()) } catch (_: SecurityException) {}
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, VolumeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (currentGainDb == 0f && prefs.headphonesOnly) {
            "Venter på hovedtelefoner"
        } else {
            "Lyd på ${prefs.percent} % (${currentGainDb.roundToInt()} dB)"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_volume)
            .setContentTitle("NatLyd dæmper lyden")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Slå fra", stop)
            .build()
    }
}
