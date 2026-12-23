package org.rxsync.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.rxsync.app.R
import org.rxsync.data.ProfileStore
import org.rxsync.sync.RsyncRunner

/**
 * Журнал профиля. Если синхронизация идёт, журнал обновляется по ходу работы:
 * файл читается заново каждые полсекунды, пока процесс жив.
 */
class LogActivity : ThemedActivity() {

    private lateinit var textView: TextView
    private lateinit var scroll: ScrollView
    private lateinit var titleView: TextView
    private lateinit var id: String
    private lateinit var title: String
    private val handler = Handler(Looper.getMainLooper())
    private var lastText: String? = null

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (RsyncRunner.isRunning(id)) handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)
        ProfileStore.init(this)

        id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        title = intent.getStringExtra(EXTRA_TITLE) ?: "Журнал"
        titleView = findViewById(R.id.log_title)
        textView = findViewById(R.id.log_text)
        scroll = findViewById(R.id.log_scroll)

        refresh()

        findViewById<Button>(R.id.log_copy).setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("rxsync log", textView.text))
            android.widget.Toast.makeText(this, Tr.t("Скопировано"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun refresh() {
        val running = RsyncRunner.isRunning(id)
        titleView.text = Tr.t("Журнал") + ": " + title + if (running) " · " + Tr.t("идёт синхронизация") else ""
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
                "Синхронизация невозможна — сначала настройте профиль: $problem."
            } else {
                "Журнал пуст — синхронизация ещё не запускалась."
            }
        }
        if (content != lastText) {
            lastText = content
            textView.text = content.lines().joinToString("\n") { Tr.t(it) }
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
        handler.removeCallbacks(tick)
        if (running) handler.postDelayed(tick, 500)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    companion object {
        const val EXTRA_ID = "profile_id"
        const val EXTRA_TITLE = "profile_title"
    }
}
