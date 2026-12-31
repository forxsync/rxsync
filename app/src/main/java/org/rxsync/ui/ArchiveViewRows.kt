package org.rxsync.ui

import android.view.View
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.sync.ArchiveManifest
import org.rxsync.sync.ArchiveNode
import org.rxsync.sync.ArchiveTree

/** Окно просмотра архива: показ блоков экрана и строк дерева, отметки файлов и папок, поиск. */

internal fun ArchiveViewActivity.opened(): Boolean {
    val f = state.found ?: return false
    return f.manifest != null && f.dataKey != null
}

internal fun ArchiveViewActivity.entries(): List<ArchiveManifest.Entry> =
    state.found?.manifest?.entries ?: emptyList()

/** Файлы, к которым относится выбор: найденные поиском или все файлы текущей папки. */
internal fun ArchiveViewActivity.choiceEntries(): List<ArchiveManifest.Entry> {
    val list = entries()
    return if (state.query.isNotEmpty()) ArchiveTree.search(list, state.query)
    else ArchiveTree.entriesUnder(list, state.path)
}

internal fun progressLabel(percent: Int, text: String, name: String): String {
    val head = if (text.isEmpty()) "$percent%" else "$percent% · $text"
    return if (name.isEmpty()) head else head + "\n" + name
}

internal fun ArchiveViewActivity.renderProgress() {
    if (!state.running) return
    binding.archiveBar.progress = state.progressPercent
    binding.archiveStatus.text = progressLabel(state.progressPercent, state.progressText, state.progressName)
}

internal fun ArchiveViewActivity.renderAll() {
    val b = binding
    val f = state.found
    val open = opened()
    val running = state.running
    val needPass = f != null && f.manifest == null && !state.loading
    b.archivePassLabel.visibility = if (needPass) View.VISIBLE else View.GONE
    b.archivePassword.visibility = if (needPass) View.VISIBLE else View.GONE
    b.archiveOpen.visibility = if (needPass) View.VISIBLE else View.GONE
    b.archiveOpen.isEnabled = needPass
    b.archiveSearch.visibility = if (open) View.VISIBLE else View.GONE
    b.archiveSearch.isEnabled = open && !running
    b.archiveWhere.visibility = if (open) View.VISIBLE else View.GONE
    b.archiveUp.visibility = if (open && (state.path.isNotEmpty() || state.query.isNotEmpty())) View.VISIBLE else View.GONE
    b.archiveUp.isEnabled = !running
    b.archiveUp.text = getString(if (state.query.isNotEmpty()) R.string.archive_to_folder else R.string.archive_up)
    b.archivePickAll.isEnabled = open && !running
    b.archivePickNone.isEnabled = open && !running
    b.archiveRestoreDevice.isEnabled = open && !running
    b.archiveRestoreServer.isEnabled = open && canServer && !running
    b.archiveStop.visibility = if (running) View.VISIBLE else View.GONE
    b.archiveStop.isEnabled = !state.stopping
    b.archiveSkip.isEnabled = !running
    b.archiveSel.visibility = if (open) View.VISIBLE else View.GONE
    b.archiveSummary.visibility = if (open) View.VISIBLE else View.GONE
    b.archiveBar.visibility = if (running) View.VISIBLE else View.GONE
    if (open) {
        val m = f!!.manifest!!
        b.archiveSummary.text = getString(
            R.string.restore_summary, Fmt.files(this, m.entries.size),
            Fmt.bytes(this, m.entries.sumOf { it.size })
        )
        b.archiveWhere.text = getString(R.string.archive_where, if (state.path.isEmpty()) "/" else "/" + state.path)
        val sel = state.selected
        val bytes = entries().filter { it.path in sel }.sumOf { it.size }
        b.archiveSel.text = if (sel.isEmpty()) getString(R.string.archive_selected_none)
        else getString(R.string.archive_selected, Fmt.files(this, sel.size), Fmt.bytes(this, bytes))
    }
    if (running) {
        b.archiveBar.progress = state.progressPercent
        b.archiveStatus.text = progressLabel(state.progressPercent, state.progressText, state.progressName)
    } else {
        b.archiveStatus.text = state.finishStatus ?: state.status
    }
    renderRows()
}

internal fun ArchiveViewActivity.renderRows() {
    val b = binding
    b.archiveRows.removeAllViews()
    b.archiveSearchStatus.visibility = View.GONE
    if (!opened()) {
        b.archiveEmpty.visibility = View.GONE
        return
    }
    val list = entries()
    val pal = AppTheme.palette()
    val pad = (8 * resources.displayMetrics.density).toInt()
    fun add(text: String, color: Int, onClick: () -> Unit, onLong: (() -> Unit)? = null) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 14f
        tv.setPadding(0, pad, 0, pad)
        tv.setTextColor(color)
        tv.setOnClickListener { onClick() }
        if (onLong != null) tv.setOnLongClickListener {
            onLong()
            true
        }
        b.archiveRows.addView(tv)
    }
    val q = state.query
    if (q.isNotEmpty()) {
        val found = ArchiveTree.search(list, q)
        b.archiveSearchStatus.visibility = View.VISIBLE
        b.archiveSearchStatus.text = if (found.isEmpty()) getString(R.string.archive_search_none)
        else getString(R.string.archive_search_found, found.size)
        b.archiveEmpty.visibility = View.GONE
        for (e in found) {
            val mark = if (e.path in state.selected) "●" else "○"
            add(
                getString(R.string.archive_file_row, mark, e.path, Fmt.bytes(this, e.size)),
                if (e.path in state.selected) pal.accent else pal.textPrimary,
                { toggleFile(e.path) }
            )
        }
        return
    }
    val node: ArchiveNode? = state.tree?.let { ArchiveTree.find(it, state.path) } ?: state.tree
    val children = node?.children ?: emptyList()
    b.archiveEmpty.visibility = if (children.isEmpty()) View.VISIBLE else View.GONE
    for (c in children) {
        if (c.dir) {
            val under = ArchiveTree.entriesUnder(list, c.path)
            val marked = under.count { it.path in state.selected }
            val all = under.isNotEmpty() && marked == under.size
            val mark = if (all) "●" else "○"
            val info = Fmt.files(this, under.size) + " · " + Fmt.bytes(this, c.size)
            val text = if (marked in 1 until under.size) {
                getString(
                    R.string.archive_folder_row_part, mark, c.name, info,
                    getString(R.string.archive_part, marked, under.size)
                )
            } else {
                getString(R.string.archive_folder_row, mark, c.name, info)
            }
            add(text, if (all) pal.accent else pal.textPrimary, { openFolder(c) }, { toggleFolder(c) })
        } else {
            val on = c.path in state.selected
            add(
                getString(R.string.archive_file_row, if (on) "●" else "○", c.name, Fmt.bytes(this, c.size)),
                if (on) pal.accent else pal.textPrimary,
                { toggleFile(c.path) }
            )
        }
    }
}

internal fun ArchiveViewActivity.openFolder(node: ArchiveNode) {
    if (state.running) return
    state.path = node.path
    renderAll()
}

internal fun ArchiveViewActivity.toggleFile(path: String) {
    if (state.running) return
    if (!state.selected.remove(path)) state.selected.add(path)
    renderAll()
}

/** Долгое нажатие на папке: отметить или снять все файлы внутри неё. */
internal fun ArchiveViewActivity.toggleFolder(node: ArchiveNode) {
    if (state.running) return
    val under = ArchiveTree.entriesUnder(entries(), node.path)
    if (under.isNotEmpty() && under.all { it.path in state.selected }) {
        state.selected.removeAll(under.map { it.path }.toSet())
    } else {
        for (e in under) state.selected.add(e.path)
    }
    renderAll()
}

/** «Выбрать все» / «Сбросить выбор» для найденного поиском или для файлов текущей папки. */
internal fun ArchiveViewActivity.markAll(on: Boolean) {
    if (state.running) return
    val paths = choiceEntries().map { it.path }
    if (on) state.selected.addAll(paths) else state.selected.removeAll(paths.toSet())
    renderAll()
}

internal fun ArchiveViewActivity.goUp() {
    if (state.running) return
    if (state.query.isNotEmpty()) {
        binding.archiveSearch.setText("")
        return
    }
    if (state.path.isEmpty()) return
    state.path = ArchiveTree.parent(state.path)
    renderAll()
}
