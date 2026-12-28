package org.rxsync.ui

import android.os.Bundle
import android.widget.ScrollView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.rxsync.app.databinding.ActivityLogBinding
import org.rxsync.data.ProfileStore
import org.rxsync.sync.RsyncRunner
import org.rxsync.app.R

/**
 * Журнал профиля. Если синхронизация идёт, журнал обновляется по ходу работы:
 * файл читается заново каждые полсекунды, пока процесс жив.
 */
class LogActivity : ThemedActivity() {

    private lateinit var binding: ActivityLogBinding
    private lateinit var id: String
    private lateinit var title: String
    private var lastText: String? = null
    /** Обновление журнала по ходу синхронизации: одна задача, перезапускается на каждый тик. */
    private var tickJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLogBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)

        id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.log_title)

        refresh()

        binding.logCopy.setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("rxsync log", binding.logText.text))
            android.widget.Toast.makeText(this, getString(R.string.log_copied), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun refresh() {
        val running = RsyncRunner.isRunning(id)
        binding.logTitle.text = if (running) {
            getString(R.string.log_title_of_running, getString(R.string.log_title), title, getString(R.string.log_running))
        } else {
            getString(R.string.log_title_of, getString(R.string.log_title), title)
        }
        val file = RsyncRunner.logFile(this, id)
        val fromFile = if (file.exists()) {
            try {
                file.readText()
            } catch (e: Exception) {
                lastText ?: ""
            }
        } else {
            ""
        }
        val content = if (fromFile.isNotBlank() || running) {
            fromFile
        } else {
            // Журнала ещё нет: если профиль не настроен, так и пишем.
            val p = ProfileStore.get(id)
            val problem = if (p != null) RsyncRunner.validate(this, p) else null
            if (problem != null) {
                getString(R.string.log_not_configured, problem)
            } else {
                getString(R.string.log_empty)
            }
        }
        if (content != lastText) {
            lastText = content
            binding.logText.text = content
            binding.logScroll.post { binding.logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
        tickJob?.cancel()
        if (running) {
            tickJob = uiScope.launch {
                delay(500)
                refresh()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        tickJob?.cancel()
    }

    companion object {
        const val EXTRA_ID = "profile_id"
        const val EXTRA_TITLE = "profile_title"
    }
}
