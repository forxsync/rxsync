package org.rxsync.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.rxsync.app.R

/**
 * Текстовая страница из assets: текст лицензии или руководство пользователя.
 * В руководстве строки оглавления и ссылки в тексте («раздел 12», «см. «…»»)
 * нажимаются и прокручивают страницу к нужному разделу.
 */
class TextPageActivity : ThemedActivity() {

    /** Текст лицензии и руководства — без тени: он для чтения. */
    override fun textShadowAllowed(): Boolean = false

    private lateinit var scroll: ScrollView
    private lateinit var page: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_text_page)

        findViewById<View>(R.id.page_back).setOnClickListener { finish() }

        val asset = intent.getStringExtra(EXTRA_ASSET) ?: run { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        findViewById<TextView>(R.id.page_title).text = title
        scroll = findViewById(R.id.page_scroll)
        page = findViewById(R.id.page_text)

        val text = try {
            assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            page.text = Tr.t("Не удалось открыть «$title».")
            return
        }
        if (asset.startsWith(GUIDE_PREFIX)) showGuide(text) else page.text = text
    }

    /** Руководство: обычный текст, но строки оглавления и перекрёстные ссылки — нажимаемые. */
    private fun showGuide(text: String) {
        val lines = text.split("\n")
        val starts = IntArray(lines.size)
        var pos = 0
        for (i in lines.indices) {
            starts[i] = pos
            pos += lines[i].length + 1
        }

        // Заголовки: строка, под которой идёт подчёркивание из «=» или «-».
        data class Heading(val text: String, val start: Int, val line: Int, val level: Int)
        val headings = ArrayList<Heading>()
        for (i in 0 until lines.size - 1) {
            val t = lines[i].trim()
            val u = lines[i + 1].trim()
            if (t.isEmpty()) continue
            if (u.length >= 3 && u.all { it == '=' }) headings.add(Heading(t, starts[i], i, 1))
            else if (u.length >= 3 && u.all { it == '-' }) headings.add(Heading(t, starts[i], i, 2))
        }
        fun target(title: String): Int = headings.firstOrNull { it.text == title }?.start ?: -1

        val span = SpannableStringBuilder(text)
        val accent = ContextCompat.getColor(this, R.color.accent)
        fun link(from: Int, to: Int, offset: Int) {
            if (offset < 0 || from < 0 || to <= from) return
            span.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    val layout = page.layout ?: return
                    val line = layout.getLineForOffset(offset)
                    scroll.smoothScrollTo(0, layout.getLineTop(line))
                }

                override fun updateDrawState(ds: TextPaint) {
                    ds.color = accent
                    ds.isUnderlineText = false
                }
            }, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        // Оглавление: строки «12. Настройки» и подпункты «• Уведомления» до первого раздела.
        val firstSection = headings.firstOrNull { it.level == 2 }?.line ?: lines.size
        val tocNumber = Regex("^\\s*(\\d+\\.\\s+.+?)\\s*$")
        val tocBullet = Regex("^\\s*•\\s+(.+?)\\s*$")
        for (i in 0 until firstSection) {
            val num = tocNumber.matchEntire(lines[i])
            val title = when {
                num != null -> num.groupValues[1]
                else -> tocBullet.matchEntire(lines[i])?.groupValues?.get(1) ?: continue
            }
            val h = headings.firstOrNull { it.text == title } ?: continue
            val from = starts[i] + lines[i].indexOf(title)
            link(from, from + title.length, h.start)
        }

        // Ссылки в тексте: «раздел 12» / «section 12» / «第 12 节» и названия разделов
        // в кавычках «…», "…" или 「…».
        val reSection = Regex(
            "(?:раздел(?:ы|а|е|ов)?|sections?)\\s+(\\d+)|第\\s*(\\d+)\\s*节",
            RegexOption.IGNORE_CASE)
        for (m in reSection.findAll(text)) {
            val num = m.groupValues[1].ifEmpty { m.groupValues[2] }
            val h = headings.firstOrNull { it.text.startsWith("$num. ") } ?: continue
            link(m.range.first, m.range.last + 1, h.start)
        }
        val reQuoted = Regex("[«「]([^»」\\n]{3,80})[»」]|\"([^\"\\n]{3,80})\"")
        for (m in reQuoted.findAll(text)) {
            val inner = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
            val h = headings.firstOrNull { it.text == inner } ?: continue
            link(m.range.first, m.range.last + 1, h.start)
        }

        page.text = span
        page.movementMethod = LinkMovementMethod.getInstance()
        page.setTextIsSelectable(false)
    }

    companion object {
        private const val EXTRA_ASSET = "asset"
        private const val EXTRA_TITLE = "title"
        /** Все руководства лежат в assets как guide-ru.txt, guide-en.txt, guide-zh.txt. */
        private const val GUIDE_PREFIX = "guide-"

        fun open(context: Context, asset: String, title: String) {
            context.startActivity(
                Intent(context, TextPageActivity::class.java)
                    .putExtra(EXTRA_ASSET, asset)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }
}
