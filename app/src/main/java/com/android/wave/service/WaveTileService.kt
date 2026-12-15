package com.android.wave.service

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.android.wave.R
import com.android.wave.Wave
import com.android.wave.data.formatFrequency
import com.android.wave.fm.FmTuner

/**
 * Quick settings tile: FM radio on or off.
 */
class WaveTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        Wave.radio.toggle()
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val state = Wave.radio.state.value
        tile.state = when (state.power) {
            FmTuner.Power.OFF -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        tile.label = getString(R.string.app_name)
        tile.subtitle = when (state.power) {
            FmTuner.Power.OFF -> getString(R.string.tile_off)
            FmTuner.Power.STARTING -> getString(R.string.state_starting)
            FmTuner.Power.ON -> state.name.ifEmpty { "${formatFrequency(state.frequency)} MHz" }
        }
        tile.updateTile()
    }
}
