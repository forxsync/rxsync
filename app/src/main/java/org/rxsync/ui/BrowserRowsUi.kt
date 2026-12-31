package org.rxsync.ui

import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.net.SmbPaths
import org.rxsync.sync.RsyncList

/** Строки списка окна обзора: что показано по галкам фильтра и какие объекты отмечены. Отделено от
 * [BrowserFragment], чтобы окно не росло. */

/** Пересобирает строки списка по состоянию окна и галкам фильтра. */
internal fun BrowserFragment.renderRows() {
    val b = binding ?: return
    val w = win ?: return
    val act = activity ?: return
    rows.clear()
    val showFiles = b.browserShowFiles.isChecked
    val hideHidden = b.browserHideHidden.isChecked
    if (w.hasParent) {
        rows.add(BrowserDialog.Row(BrowserDialog.KIND_PARENT, "..", -1, "⬆ .."))
    }
    // По rsync-демону папка создаётся только внутри модуля: в списке модулей строки нет.
    // По SMB в корне — список общих папок: папку можно создать только внутри шары.
    val rsyncRoot = !w.local && w.profile.access == Access.RSYNC && w.pathText == RsyncList.ROOT
    val smbRoot = !w.local && w.profile.access == Access.SMB && SmbPaths.isRoot(w.pathText)
    if (!rsyncRoot && !smbRoot) {
        rows.add(BrowserDialog.Row(BrowserDialog.KIND_NEW_DIR, "", -1, act.getString(R.string.browser_new_folder_row)))
    }
    for (d in w.dirs) {
        if (hideHidden && d.startsWith(".")) continue
        val text = if (w.local) "📁 $d" else d
        rows.add(BrowserDialog.Row(BrowserDialog.KIND_DIR, d, -1, text).also { it.checked = w.picked.contains(d) })
    }
    if (showFiles) {
        for ((name, size) in w.files) {
            if (hideHidden && name.startsWith(".")) continue
            val suffix = if (size >= 0) " · " + BrowserFragment.formatSize(act, size) else ""
            rows.add(BrowserDialog.Row(BrowserDialog.KIND_FILE, name, size, "📄 $name$suffix").also {
                it.checked = w.picked.contains(name)
            })
        }
    }
    adapter?.notifyDataSetChanged()
}

internal fun BrowserFragment.refreshCounts() {
    val b = binding ?: return
    val w = win ?: return
    if (!w.countShown) return
    val hide = b.browserHideHidden.isChecked
    val shownDirs = w.dirs.count { !(hide && it.startsWith(".")) }
    val shownFiles = if (b.browserShowFiles.isChecked) w.files.count { !(hide && it.first.startsWith(".")) } else 0
    w.statusText = getString(R.string.browser_counts, shownDirs, shownFiles)
    b.browserStatus.text = w.statusText
}
