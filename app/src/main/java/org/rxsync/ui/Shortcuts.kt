package org.rxsync.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Canvas
import android.graphics.drawable.Icon
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Diag
import org.rxsync.data.ProfileStore
import org.rxsync.sync.ExternalRun
import org.rxsync.sync.RsyncRunner

/** Ярлыки по долгому нажатию на значок приложения: запуск всех профилей и отдельных профилей. */
internal object Shortcuts {

    internal const val ALL_ID = "run_all"
    private const val MAX_LABEL = 25

    fun sync(context: Context) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        try {
            val items = ProfileCards.batchItems(ProfileStore.all()) { RsyncRunner.validate(context, it) == null }
            val max = sm.maxShortcutCountPerActivity
            if (max <= 0) return
            val out = ArrayList<ShortcutInfo>()
            if (items.isNotEmpty()) {
                out.add(build(context, ALL_ID, context.getString(R.string.header_run_all), true, null))
            }
            for (p in items) {
                if (out.size >= max) break
                out.add(build(context, profileId(p.id), p.name, false, p.id))
            }
            if (out.isEmpty()) sm.removeAllDynamicShortcuts() else sm.setDynamicShortcuts(out)
        } catch (e: Exception) {
            Diag.warn("Shortcuts", e)
        }
    }

    /** Значок ярлыка — растровый, на 108dp: адаптивный значок система у ярлыка не принимает. */
    private fun icon(context: Context): Icon {
        val d = ContextCompat.getDrawable(context, R.mipmap.ic_launcher)
        if (d == null) return Icon.createWithResource(context, R.drawable.ic_tile)
        val size = (108 * context.resources.displayMetrics.density).toInt().coerceAtLeast(108)
        val bmp = createBitmap(size, size)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return Icon.createWithBitmap(bmp)
    }

    fun profileId(id: String): String = "run_" + id

    /** Отметить использование ярлыка: система учитывает частоту при подборе порядка ярлыков. */
    fun reportUsed(context: Context, shortcutId: String) {
        try {
            context.getSystemService(ShortcutManager::class.java)?.reportShortcutUsed(shortcutId)
        } catch (e: Exception) {
            // Ярлыка уже нет — учитывать нечего.
        }
    }

    private fun build(context: Context, id: String, label: String, batch: Boolean, profileId: String?): ShortcutInfo {
        val i = Intent(context, MainActivity::class.java).setAction(ExternalRun.SHORTCUT_ACTION)
        if (batch) i.putExtra(ExternalRun.EXTRA_BATCH, true) else i.putExtra(ExternalRun.EXTRA_PROFILE, profileId)
        i.putExtra(ExternalRun.EXTRA_SHORTCUT_TOKEN, AppSettings.shortcutToken(context))
        val short = if (label.length > MAX_LABEL) label.substring(0, MAX_LABEL - 1) + "…" else label
        return ShortcutInfo.Builder(context, id)
            .setShortLabel(short)
            .setLongLabel(label)
            .setIcon(icon(context))
            .setIntent(i)
            .build()
    }
}
