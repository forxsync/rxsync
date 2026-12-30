package org.rxsync.ui

import org.rxsync.app.R
import org.rxsync.ops.OpsSummary

/**
 * Итог файловых операций: сколько объектов сделано и пропущено, где были сбои.
 * Показывается окном сообщения; список сбоев — не больше [MAX_LINES] строк.
 */
internal object BrowserOpsResult {

    private const val RESULT_ID = "browser:ops_result"
    private const val MAX_LINES = 5

    fun show(f: BrowserFragment, sum: OpsSummary) {
        val act = f.activity ?: return
        val text = StringBuilder()
        text.append(
            if (sum.failures.isEmpty()) act.getString(R.string.ops_summary, sum.done, sum.skipped)
            else act.getString(R.string.ops_summary_fail, sum.done, sum.skipped, sum.failures.size)
        )
        for (fail in sum.failures.take(MAX_LINES)) {
            text.append("\n• ").append(fail.path).append(": ").append(fail.message)
        }
        if (sum.failures.size > MAX_LINES) text.append("\n…")
        ConfirmDialog.show(
            act, RESULT_ID,
            title = act.getString(if (sum.failures.isEmpty()) R.string.ops_done else R.string.ops_done_fail),
            message = text.toString(),
            positive = act.getString(R.string.common_close),
            resultKey = BrowserFragment.BROWSER_RESULT
        )
    }
}
