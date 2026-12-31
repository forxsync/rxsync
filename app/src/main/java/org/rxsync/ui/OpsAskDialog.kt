package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import org.rxsync.app.databinding.DialogOpsAskBinding

/**
 * Вопрос о существующем объекте назначения (см. [OpsDialogs]): сообщение с именем объекта
 * и варианты ответа — заменить, слить, пропустить, «для всех». Закрытие окна — пропустить
 * объект.
 */
class OpsAskDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val ask = OpsDialogs.pending ?: return Dialog(ctx)
        val b = DialogOpsAskBinding.inflate(layoutInflater)
        b.opsAskMessage.text = ask.message
        val d = ctx.resources.displayMetrics.density
        val pal = AppTheme.palette()
        for ((i, text) in ask.options.withIndex()) {
            val row = TextView(ctx)
            row.text = text
            row.setTextSize(15f)
            row.setTextColor(pal.textPrimary)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding((4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt())
            row.minimumHeight = (48 * d).toInt()
            row.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            row.setOnClickListener { choose(i) }
            ThemePaint.applyTextShadow(row, d)
            b.opsAskList.addView(row)
        }
        return ThemedDialog.Builder(ctx)
            .setTitle(ask.title)
            .setView(b.root)
            .setCancelable(true)
            .create()
    }

    override fun onStart() {
        super.onStart()
        if (OpsDialogs.pending == null) {
            dismissAllowingStateLoss()
            return
        }
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        OpsDialogs.resolveAsk(-1)
    }

    override fun onDestroy() {
        val act = activity
        val keep = act != null && act.isChangingConfigurations && !act.isFinishing
        // Экран закрыли — вопрос остаётся без ответа: объект пропускается.
        if (!keep) OpsDialogs.resolveAsk(-1)
        super.onDestroy()
    }

    private fun choose(which: Int) {
        OpsDialogs.resolveAsk(which)
        dismissAllowingStateLoss()
    }
}
