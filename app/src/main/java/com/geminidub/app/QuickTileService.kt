package com.geminidub.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * کاشی تنظیمات سریع همصدا (۲.۲.۰):
 * - اگر دوبله در حال اجراست، لمس کاشی مکث/ادامه می‌کند.
 * - اگر در حال اجرا نیست، برنامه با شروع خودکار (autostart) باز می‌شود.
 * نیازمند تعریف سرویس در AndroidManifest با permission BIND_QUICK_SETTINGS_TILE است.
 */
class QuickTileService : TileService() {

    private fun fa(): Boolean =
        (getSharedPreferences("gld", MODE_PRIVATE).getString("appLang", "fa") ?: "fa") == "fa"

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val running = DubService.isRunning
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (fa()) "همصدا" else "Hamseda"
        tile.contentDescription = when {
            running && DubService.isPaused ->
                if (fa()) "دوبله در مکث است؛ برای ادامه بزنید" else "Dubbing paused; tap to resume"
            running && DubService.isReady ->
                if (fa()) "دوبله آماده است؛ برای مکث بزنید" else "Dubbing ready; tap to pause"
            running ->
                if (fa()) "در حال اتصال؛ برای مکث بزنید" else "Connecting; tap to pause"
            else ->
                if (fa()) "شروع دوبله همصدا" else "Start Hamseda dubbing"
        }
        tile.subtitle = when {
            running && DubService.isPaused -> if (fa()) "مکث" else "Paused"
            running && DubService.isReady -> if (fa()) "آماده ✓" else "Ready ✓"
            running -> if (fa()) "در حال دوبله" else "Dubbing"
            else -> if (fa()) "شروع دوبله" else "Start dubbing"
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (DubService.isRunning) {
            try {
                startForegroundService(
                    Intent(this, DubService::class.java).setAction(DubService.ACTION_TOGGLE_PAUSE)
                )
            } catch (e: Exception) {}
            refreshTile()
            return
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("autostart", true)
        }
        val open = Runnable {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    val pi = PendingIntent.getActivity(
                        this, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            } catch (e: Exception) {
                try { startActivity(intent) } catch (e2: Exception) {}
            }
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }
}
