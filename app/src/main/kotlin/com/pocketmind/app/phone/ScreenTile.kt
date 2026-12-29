package com.pocketmind.app.phone

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pocketmind.app.MainActivity
import com.pocketmind.app.PocketMindApp

/** A Quick Settings tile that hands the text on the current screen to PocketMind. */
class ScreenTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        unlockAndRun {
            val assistant = (application as PocketMindApp).assistant
            if (ScreenService.instance != null) assistant.askAboutScreen()
            else {
                assistant.explainScreenAccess()
                openApp()
            }
        }
    }

    /** Without screen control the panel can only be closed by the tile itself. */
    @Suppress("DEPRECATION")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(intent)
    }
}
