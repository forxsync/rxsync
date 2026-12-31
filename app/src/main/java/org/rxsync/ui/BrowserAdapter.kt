package org.rxsync.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.rxsync.app.R

/**
 * Строка списка обзора: название на всю ширину окна, значок сети — слева от текста
 * (одной картинкой в самом TextView, без отдельного вида в строке — иначе текст
 * переносился заметно раньше правого края).
 *
 * При отметках у папок и файлов справа появляется квадратик с галкой; нажатие
 * по строке переключает отметку (см. [BrowserPickUi]).
 */
internal class BrowserAdapter(
    private val ctx: Context,
    private val remote: Boolean,
    private val internet: Boolean,
    private val items: List<BrowserDialog.Row>,
    private val picking: () -> Boolean
) : android.widget.BaseAdapter() {

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): Any = items[position]

    override fun getItemId(position: Int): Long = position.toLong()

    private fun isObject(row: BrowserDialog.Row): Boolean =
        row.kind == BrowserDialog.KIND_DIR || row.kind == BrowserDialog.KIND_FILE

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
        if (remote && isObject(row)) {
            val dr = ContextCompat.getDrawable(ctx, if (internet) R.drawable.ic_folder_net else R.drawable.ic_net_lan)?.mutate()
            if (dr != null) {
                val size = (20 * d).toInt()
                dr.setBounds(0, 0, size, size)
                // Цвет — как у папок на карточке: жёлтый/синий или акцент по галке «в акцентный цвет».
                dr.setColorFilter(AppTheme.folderTintColor(internet), android.graphics.PorterDuff.Mode.SRC_IN)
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
        // Отметки: строка — название и квадратик с галкой справа.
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
}
