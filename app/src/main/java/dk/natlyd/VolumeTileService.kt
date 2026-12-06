package dk.natlyd

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Kvik-indstillings-felt, så dæmpningen kan slås til/fra fra notifikationspanelet. */
class VolumeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        val enable = !prefs.enabled
        prefs.enabled = enable
        if (enable) {
            try {
                VolumeService.start(this)
            } catch (e: Exception) {
                // Nogle Android-versioner tillader ikke start fra feltet: åbn appen i stedet.
                openApp()
            }
        } else {
            VolumeService.stop(this)
        }
        refresh()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        tile.state = if (prefs.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (prefs.enabled) "${prefs.percent} %" else "Fra"
        }
        tile.updateTile()
    }
}
