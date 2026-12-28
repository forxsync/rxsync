package org.rxsync.ui

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isEmpty
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityAboutBinding
import org.rxsync.app.databinding.ItemComponentBinding
import org.rxsync.net.Sntrup761X25519Sha512
import org.rxsync.net.SshKex

/** Окно «О приложении»: название, версия, лицензия и сторонние компоненты. */
class AboutActivity : ThemedActivity() {

    private lateinit var binding: ActivityAboutBinding

    private class Component(val icon: Int, val name: String, val info: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.aboutBack.setOnClickListener { finish() }
        binding.aboutLicenseText.text = getString(R.string.about_license_text)
        val link = binding.aboutLicenseLink
        link.text = getString(R.string.about_license_url)
        link.movementMethod = LinkMovementMethod.getInstance()
        // Ссылка — цветом акцента темы (в цветных темах он свой).
        link.setLinkTextColor(AppTheme.palette().accent)
        binding.aboutLicenseOpen.setOnClickListener {
            TextPageActivity.open(this, "gpl-3.0.txt", "GNU General Public License v3")
        }
        binding.aboutGuideOpen.setOnClickListener {
            TextPageActivity.open(this, guideAsset(this), getString(R.string.about_manual_title))
        }

        // Название и версия — одна выделяемая строка: копируются вместе.
        val version = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            getString(R.string.about_version) + " ${info.versionName} (${info.versionCode})"
        } catch (e: Exception) {
            getString(R.string.about_version_unknown)
        }
        val name = getString(R.string.app_name)
        val title = SpannableStringBuilder()
        title.append(name)
        title.setSpan(StyleSpan(Typeface.BOLD), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        title.setSpan(RelativeSizeSpan(1.4f), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        title.append("\n")
        val start = title.length
        title.append(version)
        title.setSpan(RelativeSizeSpan(0.8f), start, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // Карточка «О приложении» красится фоном карточек, поэтому текст на ней —
        // по яркости карточки (cardTextPrimary / cardTextSecondary), а не фона окна.
        val pal = AppTheme.palette()
        val grey = pal.cardTextSecondary
        title.setSpan(ForegroundColorSpan(grey), start, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        binding.aboutTitle.setTextColor(pal.cardTextPrimary)
        binding.aboutTitle.text = title
        binding.aboutSubtitle.setTextColor(pal.cardTextSecondary)
        // Карточка с версией — по всем настройкам карточек: скругление, прозрачность,
        // матовость, градиент, обводка, тень и второй слой.
        binding.aboutCard.setBackgroundResource(R.drawable.card_bg)

        // Строки списка компонентов собираются до общего прохода темы по экрану:
        // цвета в разметке статические и без палитры давали тёмно-серый текст на тёмном фоне.
        val box = binding.aboutComponents
        val inflater = LayoutInflater.from(this)
        for (c in components()) addComponent(box, inflater, c, pal)
        // Постквантовый обмен ключами: в блоке под руководством список доступных
        // алгоритмов. Обмен sntrup761x25519-sha512 работает на любом устройстве
        // (облегчённые классы Bouncy Castle), mlkem768x25519-sha256 — по итогу пробы,
        // которая идёт в фоне и поднимает провайдер Bouncy Castle.
        SshKex.probe { ok ->
            if (!isFinishing && !isDestroyed) showPq(ok)
        }
        // Раздел «Пожертвование» — только в английском и китайском интерфейсе:
        // в русском его нет (способ для РФ ещё не выбран).
        if (Lang.active(this) != Lang.RU) buildDonate(pal)
        ThemePaint.applyShadows(findViewById(android.R.id.content), resources.displayMetrics.density, true)
    }

    /**
     * Список постквантовых обменов ключами: название основным цветом, расшифровка
     * в скобках — серым строкой ниже. Если недоступен ни один — одна строка об этом.
     */
    private fun showPq(mlkem: Boolean) {
        val box = binding.aboutPqBox
        box.removeAllViews()
        val pal = AppTheme.palette()
        if (mlkem) addPqAlgorithm(box, pal, SshKex.HYBRID, R.string.about_pq_mlkem_desc)
        if (Sntrup761X25519Sha512.isSupported()) {
            addPqAlgorithm(box, pal, SshKex.SNTRUP, R.string.about_pq_sntrup_desc)
        }
        if (box.isEmpty()) addPqLine(box, pal.textPrimary, 14f, getString(R.string.about_pq_no))
    }

    private fun addPqAlgorithm(box: LinearLayout, pal: Palette, name: String, desc: Int) {
        addPqLine(box, pal.textPrimary, 14f, getString(R.string.about_pq_yes, name))
        addPqLine(box, pal.textSecondary, 12f, getString(desc))
    }

    private fun addPqLine(box: LinearLayout, color: Int, size: Float, text: CharSequence) {
        val line = TextView(this)
        line.text = text
        line.setTextColor(color)
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        box.addView(line)
    }

    /** Добавляет строку в список компонентов; возвращает её для поздней правки текста. */
    private fun addComponent(
        box: LinearLayout,
        inflater: LayoutInflater,
        c: Component,
        pal: Palette
    ): ItemComponentBinding {
        val row = ItemComponentBinding.inflate(inflater, box, false)
        row.componentIcon.setImageResource(c.icon)
        row.componentIcon.setColorFilter(pal.textSecondary)
        row.componentName.text = c.name
        row.componentName.setTextColor(pal.textPrimary)
        row.componentInfo.text = c.info
        row.componentInfo.setTextColor(pal.textSecondary)
        box.addView(row.root)
        return row
    }

    /** Список используемых компонентов и лицензий. */
    private fun components(): List<Component> = listOf(
        Component(R.drawable.ic_comp_rsync, "rsync 3.5.2", getString(R.string.about_license_rsync_desc)),
        Component(R.drawable.ic_comp_androidx, getString(R.string.about_comp_androidx), "Apache License 2.0"),
        Component(R.drawable.ic_comp_kotlin, "Kotlin stdlib, kotlinx.coroutines", "Apache License 2.0"),
        Component(R.drawable.ic_comp_ssh, "sshj 0.50.0 (slf4j)", getString(R.string.about_license_ssh_desc)),
        Component(R.drawable.ic_comp_bouncy, "Bouncy Castle 1.87", getString(R.string.about_license_bc_desc))
    )

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    /**
     * Добровольное безвозмездное пожертвование: строка о проекте и спойлер с криптовалютами.
     * Пока ни один адрес не заполнен, раздела нет.
     */
    private fun buildDonate(pal: Palette) {
        val rows = listOf(
            R.string.about_coin_tron to ADDR_TRON,
            R.string.about_coin_sol to ADDR_SOL,
            R.string.about_coin_ltc to ADDR_LTC
        ).filter { it.second.isNotBlank() }
        if (rows.isEmpty()) return
        val box = binding.aboutDonate
        box.visibility = View.VISIBLE

        val label = TextView(this)
        label.text = getString(R.string.about_donate)
        label.textSize = 13f
        label.setTextColor(pal.textSecondary)
        label.setPadding(0, dp(16), 0, 0)
        box.addView(label)

        val intro = TextView(this)
        intro.text = getString(R.string.about_donate_intro)
        intro.textSize = 13f
        intro.setTextColor(pal.textPrimary)
        intro.setLineSpacing(dp(2).toFloat(), 1f)
        intro.setPadding(0, dp(4), 0, 0)
        box.addView(intro)

        // Спойлер: заголовок со стрелкой, по нажатию раскрывается список валют.
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(0, dp(10), 0, dp(6))
        // В списке валют — только те, чей адрес заполнен.
        val ltcOn = rows.any { it.first == R.string.about_coin_ltc }
        val headText = TextView(this)
        headText.text = getString(if (ltcOn) R.string.about_crypto_full else R.string.about_crypto)
        headText.textSize = 14f
        headText.setTypeface(headText.typeface, Typeface.BOLD)
        headText.setTextColor(pal.textPrimary)
        head.addView(headText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val arrow = TextView(this)
        arrow.text = "▸"
        arrow.textSize = 14f
        arrow.setTextColor(pal.accent)
        arrow.setPadding(dp(8), 0, dp(2), 0)
        head.addView(arrow)

        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.visibility = View.GONE

        val note = TextView(this)
        note.text = getString(if (ltcOn) R.string.about_donate_note_full else R.string.about_donate_note)
        note.textSize = 12f
        note.setTextColor(pal.textSecondary)
        note.setLineSpacing(dp(2).toFloat(), 1f)
        content.addView(note)

        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        for ((caption, address) in rows) {
            val cap = TextView(this)
            cap.text = getString(caption)
            cap.textSize = 12f
            cap.setTextColor(pal.textSecondary)
            cap.setPadding(0, dp(8), 0, 0)
            content.addView(cap)

            val addr = TextView(this)
            addr.text = address
            addr.textSize = 13f
            addr.typeface = Typeface.MONOSPACE
            addr.setTextColor(pal.textPrimary)
            // Не выделяемый: выделение перехватывало первое касание, и адрес
            // копировался только со второго тапа. Копируется вся строка — тапом.
            addr.isFocusable = false
            addr.isLongClickable = false
            addr.setOnClickListener { v ->
                cm.setPrimaryClip(ClipData.newPlainText("address", address))
                Toast.makeText(this, getString(R.string.about_address_copied), Toast.LENGTH_SHORT).show()
            }
            addr.contentDescription = getString(R.string.about_address_tap)
            content.addView(addr)
        }

        head.setOnClickListener {
            val open = content.visibility != View.VISIBLE
            content.visibility = if (open) View.VISIBLE else View.GONE
            arrow.text = if (open) "▾" else "▸"
        }

        box.addView(head)
        box.addView(content)
    }

    companion object {
        /**
         * Публичные адреса для добровольных пожертвований (раздел показывается в EN и ZH).
         * Пустая строка — строка не показывается; пока пусты все, раздела нет.
         */
        private const val ADDR_TRON = "TNrajcnwWDD7g8DHn89s76hHxZpPSydaUY"
        private const val ADDR_SOL = "JC1HU7M7GFrksSvPX48zU6jVr8vmXkUs5xdq95esKfDU"
        private const val ADDR_LTC = "ltc1qjju8w5u0tgtxmtjal9fd4cd4j4ynn70dwdxdct"

        /** Руководство на действующем языке приложения: ru / en / zh. */
        private fun guideAsset(context: Context): String = when (Lang.active(context)) {
            Lang.ZH -> "guide-zh.txt"
            Lang.EN -> "guide-en.txt"
            else -> "guide-ru.txt"
        }

    }
}
