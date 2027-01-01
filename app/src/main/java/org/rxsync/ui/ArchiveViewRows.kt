package org.rxsync.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.rxsync.app.R
import org.rxsync.data.Network
import org.rxsync.sync.ArchiveManifest
import org.rxsync.sync.ArchiveNode
import org.rxsync.sync.ArchiveTree

/** Строка списка окна просмотра архива: «..», папка или файл. */
internal class ArchiveRow(
    val kind: Int,
    val path: String,
    val text: CharSequence,
    var checked: Boolean
)

/** Список как в окне обзора: у папок на сервере значок сети, при отметках справа квадратик с
 * галкой. */
internal class ArchiveAdapter(
    private val ctx: Context,
    private val remote: () -> Boolean,
    private val internet: () -> Boolean,
    private val items: List<ArchiveRow>,
    private val picking: () -> Boolean
) : BaseAdapter() {

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): Any = items[position]

    override fun getItemId(position: Int): Long = position.toLong()

    private fun isObject(row: ArchiveRow): Boolean = row.kind != KIND_PARENT

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val row = items[position]
        val d = ctx.resources.displayMetrics.density
        val pal = AppTheme.palette()
        val tv = TextView(ctx)
        tv.setTextSize(15f)
        tv.setTextColor(pal.textPrimary)
        tv.text = row.text
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
        tv.minimumHeight = (48 * d).toInt()
        if (remote() && isObject(row)) {
            val web = internet()
            val dr = ContextCompat.getDrawable(ctx, if (web) R.drawable.ic_folder_net else R.drawable.ic_net_lan)?.mutate()
            if (dr != null) {
                val size = (20 * d).toInt()
                dr.setBounds(0, 0, size, size)
                dr.setColorFilter(AppTheme.folderTintColor(web), android.graphics.PorterDuff.Mode.SRC_IN)
                tv.setCompoundDrawables(dr, null, null, null)
                tv.compoundDrawablePadding = (8 * d).toInt()
            }
        }
        ThemePaint.applyTextShadow(tv, d)
        if (!picking() || !isObject(row)) {
            tv.layoutParams = android.widget.AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            return tv
        }
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        tv.setPadding((16 * d).toInt(), (8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt())
        tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        box.addView(tv)
        val check = CheckBox(ctx)
        check.isChecked = row.checked
        check.isClickable = false
        check.isFocusable = false
        check.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        box.addView(check)
        box.layoutParams = android.widget.AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
        return box
    }

    companion object {
        const val KIND_PARENT = 0
        const val KIND_DIR = 1
        const val KIND_FILE = 2
    }
}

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

/** Строка состояния: ход работы, отметки, поиск или итог. */
internal fun ArchiveViewActivity.statusText(): String {
    val st = state
    if (st.running) return progressLabel(st.progressPercent, st.progressText, st.progressName)
    if (st.picking) {
        val sel = entries().filter { it.path in st.selected }
        return getString(R.string.archive_selected, Fmt.files(this, sel.size), Fmt.bytes(this, sel.sumOf { it.size }))
    }
    if (st.query.isNotEmpty()) {
        val n = ArchiveTree.search(entries(), st.query).size
        return if (n == 0) getString(R.string.archive_search_none) else getString(R.string.archive_search_found, n)
    }
    val base = st.finishStatus ?: st.status
    if (base.isNotEmpty() || st.loading || !opened()) return base
    if (rows.isEmpty()) return getString(R.string.archive_empty)
    return ""
}

/** Ход восстановления: полоска и строка состояния. */
internal fun ArchiveViewActivity.renderProgress() {
    if (!state.running) return
    binding.archiveBar.progress = state.progressPercent
    binding.archiveStatus.text = statusText()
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
    if (open) b.archiveWhere.text = if (state.path.isEmpty()) "/" else "/" + state.path
    b.archiveToprow.visibility = if (open) View.VISIBLE else View.GONE
    b.archiveOpsMenu.isEnabled = open && !running
    val picking = state.picking && state.selected.isNotEmpty() && open && !running
    val marks = if (picking) View.VISIBLE else View.GONE
    b.archivePickAll.visibility = marks
    b.archivePickNone.visibility = marks
    b.archiveList.visibility = if (open) View.VISIBLE else View.GONE
    b.archiveActions.visibility = if (running) View.GONE else View.VISIBLE
    b.archiveStop.visibility = if (running) View.VISIBLE else View.GONE
    b.archiveStop.isEnabled = !state.stopping
    b.archiveSkip.isEnabled = !running
    b.archiveRestoreServer.isEnabled = open && canServer && !running && state.selected.isNotEmpty()
    b.archiveRestoreDevice.isEnabled = open && !running && state.selected.isNotEmpty()
    b.archiveBar.visibility = if (running) View.VISIBLE else View.GONE
    if (running) b.archiveBar.progress = state.progressPercent
    rebuildRows()
    b.archiveStatus.text = statusText()
}

/** Пересобирает строки списка по текущей папке, поиску и отметкам. */
internal fun ArchiveViewActivity.rebuildRows() {
    rows.clear()
    if (opened()) {
        val list = entries()
        val q = state.query
        if (q.isNotEmpty()) {
            for (e in ArchiveTree.search(list, q)) {
                rows.add(
                    ArchiveRow(
                        ArchiveAdapter.KIND_FILE, e.path,
                        "📄 " + e.path + " · " + Fmt.bytes(this, e.size), e.path in state.selected
                    )
                )
            }
        } else {
            if (state.path.isNotEmpty()) rows.add(ArchiveRow(ArchiveAdapter.KIND_PARENT, "", "⬆ ..", false))
            val node: ArchiveNode? = state.tree?.let { ArchiveTree.find(it, state.path) } ?: state.tree
            val local = state.found?.local != false
            for (c in node?.children ?: emptyList()) {
                if (c.dir) {
                    val under = ArchiveTree.entriesUnder(list, c.path)
                    val marked = under.count { it.path in state.selected }
                    var text: CharSequence = (if (local) "📁 " else "") + c.name + "/ · " +
                        Fmt.files(this, under.size) + " · " + Fmt.bytes(this, c.size)
                    if (marked in 1 until under.size) {
                        text = "$text · " + getString(R.string.archive_part, marked, under.size)
                    }
                    rows.add(
                        ArchiveRow(
                            ArchiveAdapter.KIND_DIR, c.path, text,
                            under.isNotEmpty() && marked == under.size
                        )
                    )
                } else {
                    rows.add(
                        ArchiveRow(
                            ArchiveAdapter.KIND_FILE, c.path,
                            "📄 " + c.name + " · " + Fmt.bytes(this, c.size), c.path in state.selected
                        )
                    )
                }
            }
        }
    }
    adapter?.notifyDataSetChanged()
}

/** Короткое нажатие по строке списка. */
internal fun ArchiveViewActivity.onRowClick(row: ArchiveRow) {
    if (state.running) return
    when (row.kind) {
        ArchiveAdapter.KIND_PARENT -> goUp()
        ArchiveAdapter.KIND_DIR -> if (state.picking) toggleFolder(row.path) else openFolder(row)
        ArchiveAdapter.KIND_FILE -> if (state.picking) toggleFile(row.path)
        else -> Unit
    }
}

/** Долгое нажатие: включает отметки и отмечает объект (у папки — все файлы внутри). */
internal fun ArchiveViewActivity.onRowLong(row: ArchiveRow): Boolean {
    if (state.running || row.kind == ArchiveAdapter.KIND_PARENT) return false
    if (!opened()) return false
    state.picking = true
    if (row.kind == ArchiveAdapter.KIND_DIR) toggleFolder(row.path) else toggleFile(row.path)
    return true
}

internal fun ArchiveViewActivity.openFolder(row: ArchiveRow) {
    state.path = row.path
    renderAll()
}

/** Отметка после нажатия: отметок не осталось — режим отметок выключается. */
internal fun ArchiveViewActivity.afterMark() {
    if (state.selected.isEmpty()) state.picking = false
    renderAll()
}

internal fun ArchiveViewActivity.toggleFile(path: String) {
    if (!state.selected.remove(path)) state.selected.add(path)
    afterMark()
}

/** Папка в режиме отметок (и долгое нажатие): отметить или снять все файлы внутри неё. */
internal fun ArchiveViewActivity.toggleFolder(path: String) {
    val under = ArchiveTree.entriesUnder(entries(), path)
    if (under.isNotEmpty() && under.all { it.path in state.selected }) {
        state.selected.removeAll(under.map { it.path }.toSet())
    } else {
        for (e in under) state.selected.add(e.path)
    }
    afterMark()
}

/** «Выбрать все»: файлы текущей папки (или найденные поиском). */
internal fun ArchiveViewActivity.markAll() {
    if (state.running) return
    state.selected.addAll(choiceEntries().map { it.path })
    state.picking = state.selected.isNotEmpty()
    renderAll()
}

/** «Сбросить выбор»: снимает все отметки. */
internal fun ArchiveViewActivity.markNone() {
    if (state.running) return
    state.selected.clear()
    state.picking = false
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
