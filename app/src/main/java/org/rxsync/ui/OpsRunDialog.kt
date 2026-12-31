package org.rxsync.ui

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import org.rxsync.app.R
import org.rxsync.app.databinding.DialogOpsRunBinding
import org.rxsync.ops.OpsProgress

/**
 * Окно хода файловых операций: название задания, строка состояния (имя файла, байты
 * и скорость), полоса хода и кнопка «Остановить».
 *
 * Состояние берёт из [OpsDialogs] по номеру задания, поэтому при повороте окно
 * показывается заново с тем же ходом.
 */
class OpsRunDialog : DialogFragment() {

    private var binding: DialogOpsRunBinding? = null
    private val onUpdate: () -> Unit = { update() }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val b = DialogOpsRunBinding.inflate(layoutInflater)
        binding = b
        val dlg = ThemedDialog.Builder(ctx)
            .setTitle(ctx.getString(OpsDialogs.titleRes))
            .setView(b.root)
            .setCancelable(false)
            .setNegativeButton(R.string.ops_stop, null)
            .create()
        dlg.setOnShowListener {
            ThemedDialog.applyTo(dlg)
            // Кнопка «Остановить»: после нажатия — «Останавливаю…», повторно не нажимается.
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener { OpsDialogs.stop() }
        }
        return dlg
    }

    override fun onStart() {
        super.onStart()
        if (!OpsDialogs.running) {
            dismissAllowingStateLoss()
            return
        }
        OpsDialogs.listener = onUpdate
        update()
    }

    override fun onDestroyView() {
        if (OpsDialogs.listener === onUpdate) OpsDialogs.listener = null
        binding = null
        super.onDestroyView()
    }

    /** Перерисовать строку состояния и полосу хода по текущему состоянию задания. */
    private fun update() {
        val b = binding ?: return
        val ctx = context ?: return
        val p = OpsDialogs.progress
        val stopping = OpsDialogs.stopping
        b.opsRunStatus.text = if (stopping) ctx.getString(R.string.ops_stopping) else statusText(ctx, p)
        val total = p?.total ?: 0L
        val done = p?.done ?: 0L
        if (total > 0 && !stopping) {
            b.opsRunBar.isIndeterminate = false
            b.opsRunBar.max = 1000
            b.opsRunBar.progress = ((done * 1000) / total).coerceIn(0, 1000).toInt()
        } else {
            b.opsRunBar.isIndeterminate = true
        }
        val btn = (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEGATIVE) ?: return
        btn.isEnabled = !stopping
        btn.text = ctx.getString(if (stopping) R.string.ops_stopping else R.string.ops_stop)
    }

    /** Строка состояния: имя файла, байты и скорость (что известно). */
    private fun statusText(ctx: Context, p: OpsProgress?): String {
        if (p == null || (p.name.isEmpty() && p.total <= 0 && p.done <= 0)) {
            return ctx.getString(R.string.ops_preparing)
        }
        val done = BrowserFragment.formatSize(ctx, p.done)
        if (p.total > 0) {
            val total = BrowserFragment.formatSize(ctx, p.total)
            if (p.speed > 0) {
                val speed = BrowserFragment.formatSize(ctx, p.speed)
                return ctx.getString(R.string.ops_progress, p.name, done, total, speed)
            }
            return ctx.getString(R.string.ops_progress_plain, p.name, done, total)
        }
        if (p.done > 0) return ctx.getString(R.string.ops_progress_unknown, p.name, done)
        return p.name.ifEmpty { ctx.getString(R.string.ops_preparing) }
    }
}
