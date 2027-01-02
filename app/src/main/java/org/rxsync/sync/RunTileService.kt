package org.rxsync.sync

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore

/** Плитка быстрых настроек: запускает все профили или один выбранный в настройках. */
class RunTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        super.onClick()
        val ctx = applicationContext
        ProfileStore.init(ctx)
        val picked = target(ctx)
        if (picked.isNotEmpty()) SyncService.start(ctx, picked.map { it.id })
        update()
    }

    private fun target(context: Context): List<Profile> {
        val all = ProfileStore.all()
        val id = AppSettings.tileProfile(context)
        return ExternalRun.pick(all, id, id.isEmpty())
    }

    private fun update() {
        val tile = qsTile ?: return
        val picked = target(this)
        tile.label = getString(R.string.app_name)
        tile.state = if (picked.isEmpty()) Tile.STATE_UNAVAILABLE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                picked.isEmpty() -> getString(R.string.tile_nothing)
                picked.size > 1 -> getString(R.string.tile_all)
                else -> picked[0].name
            }
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.updateTile()
    }

    companion object {
        /** Попросить систему обновить плитку (например, после смены профилей или настройки). */
        fun requestUpdate(context: Context) {
            try {
                requestListeningState(context, ComponentName(context, RunTileService::class.java))
            } catch (e: Exception) {
                // Плитка не добавлена — обновлять нечего.
            }
        }
    }
}
