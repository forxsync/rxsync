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
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.rxsync.app.R

/** Окно «О приложении»: название, версия, лицензия и сторонние компоненты. */
class AboutActivity : ThemedActivity() {

    private class Component(val icon: Int, val name: String, val info: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        findViewById<TextView>(R.id.about_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.about_license_text)?.text = Tr.t(getString(R.string.about_license_text))
        val link = findViewById<TextView>(R.id.about_license_link)
        link.text = Tr.t("Официальная страница лицензии: https://www.gnu.org/licenses/gpl-3.0.html")
        link.movementMethod = LinkMovementMethod.getInstance()
        // Ссылка — цветом акцента темы (в цветных темах он свой).
        link.setLinkTextColor(AppTheme.palette().accent)
        findViewById<View>(R.id.about_license_open).setOnClickListener {
            TextPageActivity.open(this, "gpl-3.0.txt", "GNU General Public License v3")
        }
        findViewById<View>(R.id.about_guide_open).setOnClickListener {
            TextPageActivity.open(this, guideAsset(this), Tr.t("Руководство пользователя"))
        }

        // Название и версия — одна выделяемая строка: копируются вместе.
        val version = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            Tr.t("Версия") + " ${info.versionName} (${info.versionCode})"
        } catch (e: Exception) {
            Tr.t("Версия неизвестна")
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
        val titleView = findViewById<TextView>(R.id.about_title)
        titleView.setTextColor(pal.cardTextPrimary)
        titleView.text = title
        findViewById<TextView>(R.id.about_subtitle)?.setTextColor(pal.cardTextSecondary)
        // Карточка с версией — по всем настройкам карточек: скругление, прозрачность,
        // матовость, градиент, обводка, тень и второй слой.
        val card = findViewById<View>(R.id.about_card)
        card.setBackgroundResource(R.drawable.card_bg)

        // Строки списка компонентов собираются до общего прохода темы по экрану:
        // цвета в разметке статические и без палитры давали тёмно-серый текст на тёмном фоне.
        val box = findViewById<LinearLayout>(R.id.about_components)
        val inflater = LayoutInflater.from(this)
        for (c in COMPONENTS) {
            val row = inflater.inflate(R.layout.item_component, box, false)
            val icon = row.findViewById<ImageView>(R.id.component_icon)
            icon.setImageResource(c.icon)
            icon.setColorFilter(pal.textSecondary)
            val nameView = row.findViewById<TextView>(R.id.component_name)
            nameView.text = c.name
            nameView.setTextColor(pal.textPrimary)
            val infoView = row.findViewById<TextView>(R.id.component_info)
            infoView.text = c.info
            infoView.setTextColor(pal.textSecondary)
            box.addView(row)
        }
        // Раздел «Пожертвование» — только в английском и китайском интерфейсе:
        // в русском его нет (способ для РФ ещё не выбран).
        if (Lang.active(this) != Lang.RU) buildDonate(pal)
        AppTheme.applyShadows(findViewById(android.R.id.content), resources.displayMetrics.density, true)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    /**
     * Добровольное безвозмездное пожертвование: строка о проекте и спойлер с криптовалютами.
     * Пока ни один адрес не заполнен, раздела нет.
     */
    private fun buildDonate(pal: Palette) {
        val rows = listOf(
            "USDT (TRC-20) / TRX — сеть TRON:" to ADDR_TRON,
            "SOL — сеть Solana:" to ADDR_SOL,
            "LTC — сеть Litecoin:" to ADDR_LTC
        ).filter { it.second.isNotBlank() }
        if (rows.isEmpty()) return
        val box = findViewById<LinearLayout>(R.id.about_donate) ?: return
        box.visibility = View.VISIBLE

        val label = TextView(this)
        label.text = Tr.t("Пожертвование")
        label.textSize = 13f
        label.setTextColor(pal.textSecondary)
        label.setPadding(0, dp(16), 0, 0)
        box.addView(label)

        val intro = TextView(this)
        intro.text = Tr.t(
            "Проект бесплатный и открытый. Если он вам полезен, можно сделать добровольное " +
                "безвозмездное пожертвование.")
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
        val ltcOn = rows.any { it.first.startsWith("LTC") }
        val headText = TextView(this)
        headText.text = Tr.t(
            if (ltcOn) "Криптовалюта (USDT, TRX, SOL, LTC)" else "Криптовалюта (USDT, TRX, SOL)")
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
        note.text = Tr.t(
            if (ltcOn)
                "Принимаются: USDT (TRC-20) и TRX (Tron), SOL (Solana), LTC (Litecoin). " +
                    "Отправляйте только в сети, указанной рядом с адресом, — в другой сети средства потеряются."
            else
                "Принимаются: USDT (TRC-20) и TRX (Tron), SOL (Solana). " +
                    "Отправляйте только в сети, указанной рядом с адресом, — в другой сети средства потеряются.")
        note.textSize = 12f
        note.setTextColor(pal.textSecondary)
        note.setLineSpacing(dp(2).toFloat(), 1f)
        content.addView(note)

        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        for ((caption, address) in rows) {
            val cap = TextView(this)
            cap.text = Tr.t(caption)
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
                Toast.makeText(this, Tr.t("Адрес скопирован"), Toast.LENGTH_SHORT).show()
            }
            addr.contentDescription = Tr.t("Нажмите, чтобы скопировать адрес")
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

    private fun attrColor(attr: Int, fallback: Int): Int {
        val tv = android.util.TypedValue()
        if (!theme.resolveAttribute(attr, tv, true)) return fallback
        return when {
            tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT &&
                tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT -> tv.data
            tv.resourceId != 0 -> getColor(tv.resourceId)
            else -> fallback
        }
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

        private val COMPONENTS = listOf(
            Component(R.drawable.ic_comp_rsync, "rsync 3.1.1", "GNU GPL v3"),
            Component(R.drawable.ic_comp_androidx, "AndroidX и Material Components", "Apache License 2.0"),
            Component(R.drawable.ic_comp_kotlin, "Kotlin stdlib, kotlinx.coroutines", "Apache License 2.0"),
            Component(R.drawable.ic_comp_ssh, "sshj 0.50.0 (slf4j)", "Apache License 2.0 / MIT · SSH, SFTP, rsync через SSH"),
            Component(R.drawable.ic_comp_bouncy, "Bouncy Castle 1.77", "Bouncy Castle Licence · Argon2id, Ed25519/X25519")
        )
    }
}
