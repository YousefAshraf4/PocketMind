package com.pocketmind.app.phone

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pocketmind.app.PocketMindApp

/** A Quick Settings tile that hands the text on the current screen to PocketMind. */
class ScreenTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        unlockAndRun { (application as PocketMindApp).assistant.askAboutScreen() }
    }
}
