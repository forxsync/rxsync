package org.rxsync.ui

import android.content.Context
import android.graphics.drawable.LayerDrawable
import android.widget.ImageView
import androidx.core.content.ContextCompat
import org.rxsync.app.R
import org.rxsync.data.Links
import org.rxsync.data.Profile

/** Вид карточки профиля на главном экране: карточка, значок папки, окантовка метки, плашка итога. */

internal object ProfileCardLook {

    /** Значок папки-кнопки: прямоугольный контур; для нескольких папок — задвоенный. */
    /** Окантовка метки: тонкая рамка со скруглением, цвет и толщина — из темы приложения. */
    internal fun tagBorderDrawable(ctx: android.content.Context, color: Int): android.graphics.drawable.GradientDrawable {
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
    internal fun bindCardLook(ctx: android.content.Context, holder: ProfileAdapter.Holder) {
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
            g.orientation = ThemeColors.gradientOrientation(s.gradientAngle)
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
        ThemePaint.applyShadows(holder.itemView, d, true)
    }

    internal fun bindFolder(view: ImageView, remote: Boolean, internet: Boolean, multiple: Boolean) {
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
            mono -> ThemePaint.monoFilter()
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

    internal fun plateOf(ctx: Context, p: Profile): Plate {
        when (ProfileCards.plateKind(p, System.currentTimeMillis())) {
            ProfileCards.Plate.NEVER -> return Plate(
                ctx.getString(R.string.card_plate_never), R.drawable.plate_idle, R.color.plate_idle_text
            )
            ProfileCards.Plate.STOPPED -> return Plate(
                ctx.getString(R.string.card_plate_stopped), R.drawable.plate_warn, R.color.plate_warn_text
            )
            ProfileCards.Plate.ERROR -> return Plate(
                ctx.getString(R.string.card_plate_error), R.drawable.plate_err, R.color.plate_err_text
            )
            ProfileCards.Plate.OUTDATED -> {
                val days = ProfileCards.outdatedDays(p, System.currentTimeMillis())
                return Plate(
                    ctx.getString(R.string.card_plate_outdated, days),
                    R.drawable.plate_warn, R.color.plate_warn_text
                )
            }
            ProfileCards.Plate.OK -> Unit
        }
        // Ведущий пары с шифрованием и удалением: связанный удалил незашифрованные файлы
        // на устройстве — показываем, сколько.
        val encDeleteLeader = Links.followerOf(p.id)?.let { it.encrypt && it.deletePlain } == true
        val text: CharSequence = when {
            encDeleteLeader && p.plainDeleted > 0 ->
                ctx.getString(R.string.card_no_errors_reason, Fmt.deleted(ctx, p.plainDeleted))
            p.lastFiles < 0 -> ctx.getString(R.string.card_no_errors)
            p.lastFiles == 0 && p.lastDeleted <= 0 -> ctx.getString(R.string.card_no_changes)
            p.encrypt && p.lastFiles > 0 ->
                ctx.getString(
                    R.string.card_no_errors_reason,
                    if (p.lastDeleted > 0) Fmt.encrypted(ctx, p.lastFiles) + " · " + Fmt.deletedLower(ctx, p.lastDeleted)
                    else Fmt.encrypted(ctx, p.lastFiles)
                )
            p.encrypt && p.lastDeleted > 0 ->
                ctx.getString(R.string.card_no_errors_reason, Fmt.deleted(ctx, p.lastDeleted))
            // При --delete удалённые файлы дописываются в конец итога; «Удалено 0 файлов»
            // не пишется — без удалений плашка как у всех профилей.
            p.options.contains("--delete") && p.lastDeleted > 0 ->
                ctx.getString(
                    R.string.card_no_errors_reason,
                    if (p.lastFiles > 0) Fmt.transferred(ctx, p.lastFiles) + " · " + Fmt.deletedLower(ctx, p.lastDeleted)
                    else Fmt.deleted(ctx, p.lastDeleted)
                )
            p.lastBytes > 0 -> ctx.getString(R.string.card_no_errors_reason, Fmt.bytes(ctx, p.lastBytes))
            else -> Fmt.transferred(ctx, p.lastFiles)
        }
        return Plate(text, R.drawable.plate_ok, R.color.plate_ok_text)
    }

    internal class Plate(val text: CharSequence, val bg: Int, val fg: Int)
}
