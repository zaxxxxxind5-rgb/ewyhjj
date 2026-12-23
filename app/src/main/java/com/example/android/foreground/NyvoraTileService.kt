package com.example.android.foreground

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.MainActivity
import com.example.android.overlay.FloatingAssistantService
import com.example.domain.agent.AgentRuntimeHub

@RequiresApi(Build.VERSION_CODES.N)
class NyvoraTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (AgentRuntimeHub.overlayRunning.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "NYVORA"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = if (AgentRuntimeHub.overlayRunning.value) "Bubble Active" else "Tap to Launch"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (Settings.canDrawOverlays(this)) {
            val running = AgentRuntimeHub.overlayRunning.value
            val svcIntent = Intent(this, FloatingAssistantService::class.java).apply {
                action = if (running) FloatingAssistantService.ACTION_STOP else FloatingAssistantService.ACTION_START
            }
            if (!running && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent)
            } else {
                startService(svcIntent)
            }
        } else {
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    android.app.PendingIntent.getActivity(
                        this, 0, launchIntent, android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        }
    }
}
