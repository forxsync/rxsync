package org.rxsync.ui

import android.graphics.drawable.LayerDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.ScheduleAlarm

class ProfileAdapter(
    private val onClick: (Profile) -> Unit,
    private val onRun: (Profile) -> Unit,
    private val onStop: (Profile) -> Unit,
    private val onFolders: (Profile, Boolean) -> Unit,
    private val onLong: (Profile) -> Unit
) : RecyclerView.Adapter<ProfileAdapter.Holder>() {

    private val items = ArrayList<Profile>()
    private val progress = HashMap<String, String>()
    private val running = HashSet<String>()

    /** Режим правки порядка карточек: тап, меню, ▶ и значки папок не работают. */
    var editMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    /** Порядок карточек (id) — чтобы сохранить его в ProfileStore после перестановки. */
    fun orderIds(): List<String> = items.map { it.id }

    /**
     * Перестановка карточки с учётом связи: связанный профиль всегда под ведущим и
     * перетаскивается вместе с ним. Возвращает true, если что-то сдвинулось.
     */
    fun move(from: Int, to: Int): Boolean {
        if (from !in items.indices || to !in items.indices) return false
        // Блок: ведущий + его связанный (если стоят рядом), иначе одна карточка.
        var lo = from
        var hi = from
        val p = items[from]
        if (p.linkLeaderId.isNotEmpty() && from > 0 && items[from - 1].id == p.linkLeaderId) lo = from - 1
        val leaderId = items[lo].id
        if (lo + 1 <= items.lastIndex && items[lo + 1].linkLeaderId == leaderId) hi = lo + 1
        if (to in lo..hi) return false
        val block = items.subList(lo, hi + 1).toList()
        val rest = items.filterIndexed { i, _ -> i < lo || i > hi }.toMutableList()
        val insert = (if (to > hi) to - block.size + 1 else to).coerceIn(0, rest.size)
        rest.addAll(insert, block)
        // Связанный профиль всегда сразу под ведущим: если карточка встала между ними
        // (например, одиночный профиль перетащили на связанного), она выносится за пару.
        val fixed = Links.normalizeOrder(rest)
        if (fixed.map { it.id } == items.map { it.id }) return false
        items.clear()
        items.addAll(fixed)
        notifyDataSetChanged()
        return true
    }

    /** Обновляет список карточек; возвращает true, если пришлось поправить порядок связок. */
    fun submit(list: List<Profile>): Boolean {
        val ordered = Links.normalizeOrder(list)
        items.clear()
        items.addAll(ordered)
        notifyDataSetChanged()
        return ordered.map { it.id } != list.map { it.id }
    }

    fun setRunning(id: String, value: Boolean) {
        if (value) {
            running.add(id)
        } else {
            running.remove(id)
            progress.remove(id)
        }
        notifyById(id)
    }

    fun setProgress(id: String, text: String) {
        progress[id] = text
        notifyById(id)
    }

    private fun notifyById(id: String) {
        val pos = items.indexOfFirst { it.id == id }
        if (pos >= 0) notifyItemChanged(pos)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_profile, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val p = items[position]
        val ctx = holder.itemView.context

        // Метки в одном порядке для всех направлений: тип обзорного доступа → протокол
        // синхронизации → направление (LAN / Интернет / Локально) → «Авто» (профиль
        // участвует в синхронизации по расписанию). У локального профиля обзорного
        // доступа нет: он на устройстве, поэтому только протокол и «Локально».
        val tags = ArrayList<String>(4)
        if (p.direction != Direction.LOCAL) {
            tags.add(
                when (p.access) {
                    Access.FTP -> "FTP"
                    Access.SFTP -> "SFTP"
                    else -> if (p.ftpSecure) "FTPS" else "FTP"
                }
            )
        }
        // Метка протокола — только если он настроен (у rsync-демона с логином нужен пароль,
        // анонимный вход и локальный rsync настроены всегда).
        if (p.direction == Direction.LOCAL || RsyncRunner.configured(ctx, p)) {
            tags.add(if (p.protocol == Protocol.SSH) "Rsync/SSH" else "Rsync")
        }
        tags.add(
            when {
                p.direction == Direction.LOCAL -> "Локально"
                p.network == Network.INTERNET -> "Интернет"
                else -> "LAN"
            }
        )
        if (ScheduleAlarm.usesSchedule(ctx, p)) tags.add("Авто")
        val tagViews = arrayOf(holder.tag1, holder.tag2, holder.tag3, holder.tag4)
        for (i in tagViews.indices) {
            if (i < tags.size) {
                tagViews[i].text = Tr.t(tags[i])
                tagViews[i].visibility = View.VISIBLE
            } else {
                tagViews[i].visibility = View.GONE
            }
        }
        // Значки шифрования: ключ — у профиля, который шифрует (ведомый или одиночный);
        // корзина — там, где удаляется незашифрованная копия на устройстве (одиночный
        // профиль с удалением, а у пары — на карточке ведущего).
        val follower = Links.followerOf(p.id)
        val isFollower = p.linkLeaderId.isNotEmpty()
        val showKey = if (isFollower) p.encrypt else (follower == null && p.encrypt)
        val showTrash = if (isFollower) false else if (follower != null) {
            follower.encrypt && follower.deletePlain
        } else {
            p.encrypt && p.deletePlain
        }
        holder.tagKey.visibility = if (showKey) View.VISIBLE else View.GONE
        holder.tagTrash.visibility = if (showTrash) View.VISIBLE else View.GONE

        // Значки папок: сторона на устройстве — папка, на сервере в LAN — сетевая папка,
        // в Интернете — папка с глобусом. Стороны считаются отдельно: у направления
        // «с сервера на устройство» источник сетевой, а назначение — локальное.
        val srcRemote = !sideLocal(p.direction, true)
        val dstRemote = !sideLocal(p.direction, false)
        val internet = p.network == Network.INTERNET
        bindFolder(holder.folderSource, srcRemote, srcRemote && internet, p.sources.count { it.isNotBlank() } > 1)
        bindFolder(holder.folderDest, dstRemote, dstRemote && internet, false)
        if (editMode) {
            holder.folderSource.setOnClickListener(null)
            holder.folderDest.setOnClickListener(null)
        } else {
            // У связанного профиля источник — назначение ведущего, менять его нельзя.
            if (p.linkLeaderId.isNotEmpty()) holder.folderSource.setOnClickListener(null)
            else holder.folderSource.setOnClickListener { onFolders(p, true) }
            holder.folderDest.setOnClickListener { onFolders(p, false) }
        }

        val palCard = AppTheme.palette()
        holder.name.setTextColor(palCard.cardTextPrimary)
        holder.updated.setTextColor(palCard.cardTextSecondary)
        val tagViewsCard = arrayOf(holder.tag1, holder.tag2, holder.tag3, holder.tag4)
        val plain = AppTheme.theme().plain != org.rxsync.data.ThemeData.PLAIN_NONE
        for (tv in tagViewsCard) {
            tv.setTextColor(palCard.cardTextSecondary)
            // Своя рамка каждому TextView: общий экземпляр Drawable ломается при прокрутке ряда меток.
            // В простом виде метки без рамки и подложки — просто текст.
            tv.background = if (plain) null else tagBorderDrawable(ctx, palCard.tagStroke)
        }
        holder.tagKey.setColorFilter(palCard.cardTextSecondary)
        holder.tagTrash.setColorFilter(palCard.cardTextSecondary)
        holder.name.text = Links.title(p)
        holder.updated.text = Tr.t("Последнее обновление: ") +
            if (p.lastRun > 0) Fmt.date(p.lastRun) else Tr.t("Никогда")

        // Занятость берётся и у самого запуска: после пересоздания экрана список «running»
        // пуст, а профиль может всё ещё идти.
        val busy = running.contains(p.id) || RsyncRunner.isBusy(p.id)
        // Во время синхронизации — зелёная плашка «Выполняется» вместо итога прошлого запуска.
        val plate = if (busy) Plate("Выполняется", R.drawable.plate_ok, R.color.plate_ok_text) else plateOf(p)
        holder.plate.text = Tr.t(plate.text)
        holder.plate.setBackgroundResource(plate.bg)
        holder.plate.setTextColor(ctx.getColor(plate.fg))
        // После сбоя или остановки шифрованного запуска незашифрованные данные остались
        // на устройстве — предупреждение висит, пока их не заберёт успешный запуск.
        holder.plainWarn.visibility = if (p.plainWarn) View.VISIBLE else View.GONE

        // Деактивированный профиль — бледнее целиком.
        // Неактивная карточка приглушена; на тёмном фоне сильнее, иначе текст не читается.
        holder.card.alpha = if (p.active) 1f else (if (AppTheme.palette().dark && !AppTheme.theme().oldRules) 0.62f else 0.45f)
        bindCardLook(ctx, holder)

        val prog = progress[p.id]
        holder.progress.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) holder.progress.text = Tr.t(prog ?: "Запуск…")

        holder.runIcon.setImageResource(if (busy) R.drawable.ic_stop else R.drawable.ic_play)
        holder.runIcon.contentDescription = Tr.t(if (busy) "Остановить" else "Запустить")
        if (editMode) {
            // В правке порядка карточки только перетаскиваются долгим нажатием.
            holder.itemView.setOnClickListener(null)
            holder.itemView.setOnLongClickListener(null)
            holder.run.setOnClickListener(null)
            holder.itemView.isLongClickable = false
        } else {
            holder.itemView.setOnClickListener { onClick(p) }
            holder.itemView.setOnLongClickListener { onLong(p); true }
            holder.run.setOnClickListener { if (busy) onStop(p) else onRun(p) }
        }
    }

    /** Сторона папки на устройстве: для «Только на устройстве» — обе, для «С сервера» — назначение, иначе источник. */
    private fun sideLocal(direction: String, isSource: Boolean): Boolean = when (direction) {
        Direction.LOCAL -> true
        Direction.FROM_SERVER -> !isSource
        else -> isSource
    }

    /** Значок папки-кнопки: прямоугольный контур; для нескольких папок — задвоенный. */
    /** Окантовка метки: тонкая рамка со скруглением, цвет и толщина — из темы приложения. */
    private fun tagBorderDrawable(ctx: android.content.Context, color: Int): android.graphics.drawable.GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        val s = AppTheme.theme()
        val g = ThemeShape(
            cardShadow = false, itemShadow = true, oval = false,
            radiusPx = s.cardRadius * d, contourColor = color or 0xFF000000.toInt()
        )
        g.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        g.cornerRadius = s.cardRadius * d
        g.setColor(0)
        g.setStroke(Math.max(1, Math.round(d)), color)
        return g
    }

    /** Карточка по параметрам темы: цвет, прозрачность, углы, обводка, тень. */
    private fun bindCardLook(ctx: android.content.Context, holder: Holder) {
        val pal = AppTheme.palette()
        val s = AppTheme.theme()
        val d = ctx.resources.displayMetrics.density
        // Тень карточки — в цвет её рамки (или заливки, если рамки нет).
        val cardOwn = if (s.cardStroke > 0) (if (pal.cardGradient) pal.cardEdge else pal.cardStroke) else pal.card
        val g = ThemeShape(
            cardShadow = true, itemShadow = false, oval = false,
            radiusPx = s.cardRadius * d, contourColor = cardOwn or 0xFF000000.toInt()
        )
        g.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
        g.cornerRadius = s.cardRadius * d
        if (pal.cardGradient) {
            // Матовая карточка или галка «Градиент»: непрозрачная заливка с мягким градиентом и светлым краем.
            g.orientation = AppTheme.gradientOrientation(s.gradientAngle)
            g.colors = intArrayOf(pal.cardTop, pal.cardBottom)
        } else {
            val a = s.cardAlpha.coerceIn(0, 100) * 255 / 100
            g.setColor((pal.card and 0x00FFFFFF) or (a shl 24))
        }
        if (s.cardStroke > 0) {
            g.setStroke(
                (s.cardStroke * d).toInt().coerceAtLeast(1),
                if (pal.cardGradient) pal.cardEdge else pal.cardStroke
            )
        }
        holder.card.background = g
        // Круглая кнопка запуска — фон из темы (тень, второй слой, акцент).
        holder.run.setBackgroundResource(R.drawable.circle_run)
        // Полный проход по карточке: контур второго слоя, тени, тень текста на весь
        // текст (название, «Последнее обновление…», метки, плашка статуса).
        AppTheme.applyShadows(holder.itemView, d, true)
    }

    private fun bindFolder(view: ImageView, remote: Boolean, internet: Boolean, multiple: Boolean) {
        val iconRes = when {
            !remote -> R.drawable.ic_folder
            internet -> R.drawable.ic_folder_net
            else -> R.drawable.ic_folder_lan
        }
        val th = AppTheme.theme()
        val plain = th.plain != org.rxsync.data.ThemeData.PLAIN_NONE
        // В простом виде подложки у папок нет — только сам значок, чёрно-белый.
        if (plain) view.setBackground(null)
        else view.setBackgroundResource(
            if (remote && internet) R.drawable.folder_box_blue else R.drawable.folder_box_gold
        )
        // Галка «Иконки папок на карточке — в акцентный цвет»; при чёрно-белом — серая иконка.
        val mono = th.bg.mono || th.accent.mono
        view.colorFilter = when {
            plain -> android.graphics.PorterDuffColorFilter(
                AppTheme.palette().textPrimary, android.graphics.PorterDuff.Mode.SRC_IN
            )
            th.folderAccent -> android.graphics.PorterDuffColorFilter(
                AppTheme.palette().accent, android.graphics.PorterDuff.Mode.SRC_IN
            )
            mono -> AppTheme.monoFilter()
            else -> null
        }
        if (multiple) {
            val d1 = ContextCompat.getDrawable(view.context, iconRes)?.mutate()
            val d2 = ContextCompat.getDrawable(view.context, iconRes)?.mutate()
            if (d1 != null && d2 != null) {
                val ld = LayerDrawable(arrayOf(d1, d2))
                val dp = Math.round(6 * view.resources.displayMetrics.density)
                ld.setLayerInset(0, 0, 0, dp, dp)
                ld.setLayerInset(1, dp, dp, 0, 0)
                view.setImageDrawable(ld)
                return
            }
        }
        view.setImageResource(iconRes)
    }

    private class Plate(val text: String, val bg: Int, val fg: Int)

    private fun plateOf(p: Profile): Plate {
        val now = System.currentTimeMillis()
        if (p.lastRun == 0L && p.lastStatus.isEmpty()) {
            return Plate("Никогда не запускался", R.drawable.plate_idle, R.color.plate_idle_text)
        }
        if (p.lastStopped) {
            return Plate("Остановлено", R.drawable.plate_warn, R.color.plate_warn_text)
        }
        if (!p.lastOk) {
            return Plate("Ошибка", R.drawable.plate_err, R.color.plate_err_text)
        }
        val week = 7L * 24 * 60 * 60 * 1000
        if (p.lastOkRun > 0 && now - p.lastOkRun > week) {
            val days = (now - p.lastOkRun) / (24 * 60 * 60 * 1000L)
            return Plate("Устарело: $days дн.", R.drawable.plate_warn, R.color.plate_warn_text)
        }
        // Ведущий пары с шифрованием и удалением: связанный удалил незашифрованные файлы
        // на устройстве — показываем, сколько.
        val encDeleteLeader = Links.followerOf(p.id)?.let { it.encrypt && it.deletePlain } == true
        val text = when {
            encDeleteLeader && p.plainDeleted > 0 ->
                "Без ошибок · ${Fmt.deletedWord(p.plainDeleted)} ${p.plainDeleted} ${Fmt.files(p.plainDeleted)}"
            p.lastFiles < 0 -> "Без ошибок"
            p.lastFiles == 0 -> "Без ошибок · Нет изменений"
            p.encrypt && p.lastFiles > 0 ->
                "Без ошибок · Зашифровано ${p.lastFiles} ${Fmt.files(p.lastFiles)}"
            p.options.contains("--delete") ->
                "${Fmt.deletedWord(p.lastDeleted)} ${p.lastDeleted} / ${Fmt.transferred(p.lastFiles)}"
            p.lastBytes > 0 -> "Без ошибок · " + Fmt.bytes(p.lastBytes)
            else -> Fmt.transferred(p.lastFiles)
        }
        return Plate(text, R.drawable.plate_ok, R.color.plate_ok_text)
    }

    override fun getItemCount(): Int = items.size

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.profile_card)
        val tag1: TextView = v.findViewById(R.id.profile_tag1)
        val tag2: TextView = v.findViewById(R.id.profile_tag2)
        val tag3: TextView = v.findViewById(R.id.profile_tag3)
        val tag4: TextView = v.findViewById(R.id.profile_tag4)
        val folderSource: ImageView = v.findViewById(R.id.folder_source)
        val folderDest: ImageView = v.findViewById(R.id.folder_dest)
        val name: TextView = v.findViewById(R.id.profile_name)
        val updated: TextView = v.findViewById(R.id.profile_updated)
        val plate: TextView = v.findViewById(R.id.profile_plate)
        val plainWarn: TextView = v.findViewById(R.id.profile_plain_warn)
        val tagKey: android.widget.ImageView = v.findViewById(R.id.profile_tag_key)
        val tagTrash: android.widget.ImageView = v.findViewById(R.id.profile_tag_trash)
        val progress: TextView = v.findViewById(R.id.profile_progress)
        val run: View = v.findViewById(R.id.profile_run)
        val runIcon: ImageView = v.findViewById(R.id.profile_run_icon)
    }
}
