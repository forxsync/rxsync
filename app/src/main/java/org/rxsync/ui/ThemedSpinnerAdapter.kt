package org.rxsync.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.SpinnerAdapter
import androidx.appcompat.widget.AppCompatSpinner
import org.rxsync.app.R

/**
 * Выпадающий список, который перед показом списка пунктов сам ставит ему фон из палитры.
 * Без этого фон остаётся из темы разметки (светлый), а текст пунктов — из палитры
 * (белый в тёмной теме), и в «Как в системе» на тёмной теме список получается белым на белом.
 * Виды, созданные кодом после общей перекраски экрана, иначе так и остались бы без фона.
 */
class ThemedSpinner : AppCompatSpinner {
    constructor(ctx: Context) : super(ctx)

    /** Конструктор для разметки: Spinner из XML создаётся с набором атрибутов. */
    constructor(ctx: Context, attrs: android.util.AttributeSet?) : super(ctx, attrs)

    constructor(ctx: Context, attrs: android.util.AttributeSet?, defStyleAttr: Int) : super(ctx, attrs, defStyleAttr)

    override fun performClick(): Boolean {
        try {
            setPopupBackgroundDrawable(ThemePaint.popupBackground(resources.displayMetrics.density))
        } catch (ignored: Exception) {
            // Фон списка по теме: не применился — остаётся стандартный.
        }
        return super.performClick()
    }
}

/**
 * Список с нашей разметкой пунктов: цвета берутся из палитры темы сразу при
 * раздувании, поэтому перекрашивать и оборачивать его не нужно.
 */
class ThemedSpinnerArrayAdapter(ctx: Context, items: List<String>) :
    ArrayAdapter<String>(ctx, R.layout.lab_spinner_item, items) {
    init {
        setDropDownViewResource(R.layout.lab_spinner_dropdown_item)
    }

    // В разметке цвет статический (#1B1B1D) — на тёмной теме его нужно
    // перекрасить по палитре, иначе тёмный текст на тёмном фоне.
    private fun fix(v: View?): View? {
        if (v != null) ThemePaint.applyShadows(v, v.resources.displayMetrics.density, false)
        return v
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        fix(super.getView(position, convertView, parent)) ?: super.getView(position, convertView, parent)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        fix(super.getDropDownView(position, convertView, parent)) ?: super.getDropDownView(position, convertView, parent)
}

/**
 * Обёртка адаптера выпадающего списка: перед показом пункта перекрашивает его
 * под текущую тему (в платформенных разметках android.R.layout цвета статические).
 */
class ThemedSpinnerAdapter(private val base: SpinnerAdapter) : SpinnerAdapter {

    private fun fix(v: View?): View? {
        if (v != null) {
            val d = v.resources.displayMetrics.density
            ThemePaint.applyShadows(v, d, false)
        }
        return v
    }

    override fun getCount(): Int = base.count
    override fun getItem(position: Int): Any? = base.getItem(position)
    override fun getItemId(position: Int): Long = base.getItemId(position)
    override fun hasStableIds(): Boolean = base.hasStableIds()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View? =
        fix(base.getView(position, convertView, parent))
    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup?): View? =
        fix(base.getDropDownView(position, convertView, parent))
    override fun getItemViewType(position: Int): Int = base.getItemViewType(position)
    override fun getViewTypeCount(): Int = base.viewTypeCount
    override fun isEmpty(): Boolean = base.isEmpty
    override fun registerDataSetObserver(observer: android.database.DataSetObserver?) {
        base.registerDataSetObserver(observer)
    }
    override fun unregisterDataSetObserver(observer: android.database.DataSetObserver?) {
        base.unregisterDataSetObserver(observer)
    }
}
