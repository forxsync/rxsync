package org.rxsync.ui

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R

/**
 * Значок «i» в кружке у названия настройки: по нажатию открывается окно с пояснением.
 * Текст в окне можно выделить (копирование — обычным действием системы по выделению);
 * закрывается кнопкой «Закрыть».
 */
object InfoTipUi {

    /**
     * Пояснение к настройке: [viewId] — подпись или само поле, у которого ставится значок;
     * заголовок и текст — строковые ресурсы (перевод дают ресурсы Android).
     */
    data class Tip(val viewId: Int, val title: Int, val text: Int)

    /** Метка строки-обёртки «поле + значок»: по ней [setVisible] находит обёртку. */
    private val ROW_TAG = Any()

    /**
     * Показывает или скрывает поле вместе со значком «i»: значок живёт в строке-обёртке,
     * поэтому при скрытии одного только поля обёртка осталась бы висеть пустой с кружком.
     */
    fun setVisible(view: View, visible: Boolean) {
        view.visibility = if (visible) View.VISIBLE else View.GONE
        val parent = view.parent as? View
        if (parent != null && parent.tag === ROW_TAG) parent.visibility = view.visibility
    }

    fun attach(activity: AppCompatActivity, tips: List<Tip>) {
        val density = activity.resources.displayMetrics.density
        val iconSize = (26 * density).toInt()
        // Кружок меньше самого значка: поле вокруг него — только для удобства нажатия.
        val iconPad = (6 * density).toInt()
        val gap = (2 * density).toInt()
        val tint = resolveColor(activity, android.R.attr.textColorSecondary)
        val rippleColor = (tint and 0x00FFFFFF) or 0x33000000
        for (tip in tips) {
            val view = activity.findViewById<View>(tip.viewId) ?: continue
            val parent = view.parent as? LinearLayout ?: continue
            val index = parent.indexOfChild(view)
            val lp = view.layoutParams as? LinearLayout.LayoutParams ?: continue

            val row = LinearLayout(activity)
            row.tag = ROW_TAG
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val rowLp = LinearLayout.LayoutParams(lp.width, LinearLayout.LayoutParams.WRAP_CONTENT, lp.weight)
            rowLp.setMargins(lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin)
            row.layoutParams = rowLp

            val viewLp = LinearLayout.LayoutParams(0, lp.height, 1f)
            view.layoutParams = viewLp
            parent.removeViewAt(index)
            row.addView(view)

            val icon = ImageView(activity)
            val iconLp = LinearLayout.LayoutParams(iconSize, iconSize)
            iconLp.leftMargin = gap
            icon.layoutParams = iconLp
            icon.setPadding(iconPad, iconPad, iconPad, iconPad)
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            icon.setImageResource(R.drawable.ic_info)
            icon.alpha = 0.55f
            if (tint != 0) icon.setColorFilter(tint)
            // Свой круглый отклик на нажатие для каждого значка: не выходит за его границы
            // и не остаётся светлым пятном после закрытия окна (фокус значку не возвращается).
            icon.background = makeRipple(rippleColor)
            icon.isFocusable = false
            icon.isFocusableInTouchMode = false
            val title = activity.getString(tip.title)
            icon.contentDescription = activity.getString(R.string.tip_explanation, title)
            icon.setOnClickListener { show(activity, title, activity.getString(tip.text)) }
            row.addView(icon)

            parent.addView(row, index)
        }
    }

    /**
     * Значок «i» для настройки, которая собрана в коде, а не в разметке
     * (блок «Внешний вид» на экране настроек). Заголовок и текст — строковые ресурсы.
     * Размер — 26 dp вместе с полем нажатия.
     */
    fun makeIcon(activity: AppCompatActivity, title: Int, text: Int): ImageView {
        val density = activity.resources.displayMetrics.density
        val iconSize = (26 * density).toInt()
        val iconPad = (6 * density).toInt()
        val tint = resolveColor(activity, android.R.attr.textColorSecondary)
        val rippleColor = (tint and 0x00FFFFFF) or 0x33000000
        val icon = ImageView(activity)
        icon.layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
        icon.setPadding(iconPad, iconPad, iconPad, iconPad)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.setImageResource(R.drawable.ic_info)
        icon.alpha = 0.55f
        if (tint != 0) icon.setColorFilter(tint)
        icon.background = makeRipple(rippleColor)
        icon.isFocusable = false
        icon.isFocusableInTouchMode = false
        val titleText = activity.getString(title)
        icon.contentDescription = activity.getString(R.string.tip_explanation, titleText)
        icon.setOnClickListener { show(activity, titleText, activity.getString(text)) }
        return icon
    }

    /**
     * Окно с пояснением: текст можно выделить, отдельной кнопки копирования нет.
     * Окно живёт как фрагмент экрана и переживает поворот (см. [InfoTipFragment]).
     */
    fun show(activity: FragmentActivity, title: String, text: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(TAG) != null) return
        val args = Bundle()
        args.putString(ARG_TITLE, title)
        args.putString(ARG_TEXT, text)
        val f = InfoTipFragment()
        f.arguments = args
        f.show(fm, TAG)
    }

    internal const val TAG = "rx_info_tip"
    internal const val ARG_TITLE = "arg_title"
    internal const val ARG_TEXT = "arg_text"

    /** Круглый отклик на нажатие ровно по размеру значка, без постоянной подложки. */
    private fun makeRipple(color: Int): android.graphics.drawable.Drawable {
        val mask = android.graphics.drawable.GradientDrawable()
        mask.shape = android.graphics.drawable.GradientDrawable.OVAL
        mask.setColor(0xFFFFFFFF.toInt())
        return android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(color), null, mask)
    }

    private fun resolveColor(context: Context, attr: Int): Int {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true)) return 0
        return if (tv.resourceId != 0) context.getColor(tv.resourceId) else tv.data
    }
}

/**
 * Окно с пояснением к настройке (см. [InfoTipUi.show]): заголовок и текст берутся
 * из аргументов, поэтому после поворота окно показывает то же пояснение.
 */
class InfoTipFragment : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val a = requireArguments()
        val ctx = requireContext()
        val title = a.getString(InfoTipUi.ARG_TITLE).orEmpty()
        val text = a.getString(InfoTipUi.ARG_TEXT).orEmpty()
        val density = ctx.resources.displayMetrics.density
        val tv = TextView(ctx)
        tv.text = text
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        tv.setTextIsSelectable(true)
        tv.setLineSpacing(0f, 1.15f)
        tv.setTextColor(resolveColor(ctx, android.R.attr.textColorPrimary))
        val pad = (20 * density).toInt()
        val box = LinearLayout(ctx)
        box.setPadding(pad, (8 * density).toInt(), pad, 0)
        box.addView(tv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val b = ThemedDialog.Builder(ctx)
        b.setTitle(title)
        b.setView(box)
        b.setPositiveButton(R.string.common_close, null)
        return b.create()
    }

    private fun resolveColor(context: Context, attr: Int): Int {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true)) return 0
        return if (tv.resourceId != 0) context.getColor(tv.resourceId) else tv.data
    }
}
