package org.rxsync.data

import org.json.JSONObject

/**
 * Поправки экрана «Настройки» → «Внешний вид» поверх выбранной готовой темы.
 * Поля null значат «не менять, как в теме». Хранятся отдельно от темы, поэтому
 * при переключении темы в списке поправки остаются и применяются к новой теме,
 * а кнопка «Сброс» возвращает выбранной теме её значения по умолчанию.
 */
data class ThemeOverride(
    /** «Чёрно-белое» (обесцветить всё приложение). */
    val mono: Boolean? = null,
    /** «Метки статуса оставить цветными» (нижний ряд плашек на карточке). */
    val statusesColored: Boolean? = null,
    val stripesOn: Boolean? = null,
    val stripesStep: Int? = null,
    val stripesAlpha: Int? = null,
    val gradientOn: Boolean? = null,
    val gradientBg: Boolean? = null,
    val gradientCard: Boolean? = null,
    val gradientStrength: Int? = null,
    val gradientAngle: Int? = null,
    val cardAlpha: Int? = null,
    val matte: Int? = null,
    val cardRadius: Int? = null,
    val cardStroke: Int? = null,
    val folderAccent: Boolean? = null,
    val tagAccent: Boolean? = null,
    val tagBorder: Int? = null
) {
    /** Тема с применёнными поправками. */
    fun applyTo(b: ThemeData): ThemeData {
        var t = b
        if (mono != null) t = t.copy(bg = t.bg.copy(mono = mono))
        if (statusesColored != null) t = t.copy(monoStatus = !statusesColored)
        if (stripesOn != null) {
            t = t.copy(stripes = ThemeStripes(
                enabled = stripesOn,
                step = (stripesStep ?: 4).coerceIn(1, 10),
                angle = 0,
                alpha = (stripesAlpha ?: 10).coerceIn(0, 30)
            ))
        }
        if (gradientAngle != null) t = t.copy(gradientAngle = gradientAngle.coerceIn(0, 360))
        if (gradientOn != null) {
            if (gradientOn) {
                val s = (gradientStrength ?: 50).coerceIn(5, 100)
                t = t.copy(
                    cardGradient = if (gradientCard ?: true) s else 0,
                    bgGradient = if (gradientBg ?: false) s else 0
                )
            } else {
                t = t.copy(cardGradient = 0, bgGradient = 0)
            }
        }
        if (cardAlpha != null) t = t.copy(cardAlpha = cardAlpha.coerceIn(0, 100))
        if (matte != null) t = t.copy(matte = matte.coerceIn(0, 100))
        if (cardRadius != null) t = t.copy(cardRadius = cardRadius.coerceIn(0, 28))
        if (cardStroke != null) t = t.copy(cardStroke = cardStroke.coerceIn(0, 4))
        if (folderAccent != null) t = t.copy(folderAccent = folderAccent)
        if (tagAccent != null) t = t.copy(tagAccent = tagAccent)
        if (tagBorder != null) t = t.copy(tagBorder = tagBorder.coerceIn(-100, 100))
        return t
    }

    fun isEmpty(): Boolean = this == ThemeOverride()

    fun toJson(): JSONObject {
        val o = JSONObject()
        fun putB(k: String, v: Boolean?) { if (v != null) o.put(k, v) }
        fun putI(k: String, v: Int?) { if (v != null) o.put(k, v) }
        putB("mono", mono)
        putB("statusesColored", statusesColored)
        putB("stripesOn", stripesOn)
        putI("stripesStep", stripesStep)
        putI("stripesAlpha", stripesAlpha)
        putB("gradientOn", gradientOn)
        putB("gradientBg", gradientBg)
        putB("gradientCard", gradientCard)
        putI("gradientStrength", gradientStrength)
        putI("gradientAngle", gradientAngle)
        putI("cardAlpha", cardAlpha)
        putI("matte", matte)
        putI("cardRadius", cardRadius)
        putI("cardStroke", cardStroke)
        putB("folderAccent", folderAccent)
        putB("tagAccent", tagAccent)
        putI("tagBorder", tagBorder)
        return o
    }

    companion object {
        fun fromJson(text: String): ThemeOverride {
            if (text.isEmpty()) return ThemeOverride()
            return try {
                val o = JSONObject(text)
                fun b(k: String): Boolean? = if (o.has(k)) o.optBoolean(k) else null
                fun i(k: String): Int? = if (o.has(k)) o.optInt(k) else null
                ThemeOverride(
                    mono = b("mono"), statusesColored = b("statusesColored"),
                    stripesOn = b("stripesOn"), stripesStep = i("stripesStep"), stripesAlpha = i("stripesAlpha"),
                    gradientOn = b("gradientOn"), gradientBg = b("gradientBg"), gradientCard = b("gradientCard"),
                    gradientStrength = i("gradientStrength"), gradientAngle = i("gradientAngle"),
                    cardAlpha = i("cardAlpha"), matte = i("matte"), cardRadius = i("cardRadius"),
                    cardStroke = i("cardStroke"), folderAccent = b("folderAccent"),
                    tagAccent = b("tagAccent"), tagBorder = i("tagBorder")
                )
            } catch (e: Exception) {
                ThemeOverride()
            }
        }
    }
}
