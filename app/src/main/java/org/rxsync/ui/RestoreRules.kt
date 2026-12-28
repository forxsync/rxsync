package org.rxsync.ui

import org.rxsync.data.Direction
import org.rxsync.data.SshPaths

/**
 * Чистые правила экрана восстановления: сторона архива, стартовая папка обзора,
 * готова ли кнопка «Восстановить», можно ли начать и почему нет, подпись папки
 * назначения, вращение метки хода. Без Android — проверяются юнит-тестом на JVM.
 */
object RestoreRules {

    /** Знаки вращающейся метки хода восстановления. */
    val SPIN_FRAMES = arrayOf("|", "/", "—", "\\")

    /** Почему восстановление не начинается (кроме «всё готово»). */
    enum class Block { NONE, PASS_FIRST, SERVER_FOLDER, NO_DEVICE_DIR }

    /** Архив профиля по умолчанию — на устройстве, если назначение не на сервере. */
    fun archiveSideLocal(direction: String): Boolean = direction != Direction.TO_SERVER

    /** С какой папки начинать ручной обзор на устройстве: назначение профиля, если оно локальное. */
    fun sourceStartLocal(archiveLocal: Boolean, dest: String, startDir: String): String {
        val d = dest.trim()
        return if (archiveLocal && d.isNotEmpty()) d else startDir
    }

    /** С какой папки начинать ручной обзор на сервере: назначение профиля, если оно на сервере. */
    fun sourceStartServer(archiveLocal: Boolean, dest: String): String {
        val d = dest.trim()
        if (!archiveLocal && d.isNotEmpty()) return SshPaths.normalize(d)
        return "/"
    }

    /** Папка назначения выбрана: на устройстве — всегда (по умолчанию есть), на сервере — если путь задан. */
    fun destReady(destLocal: Boolean, serverPath: String?): Boolean =
        destLocal || !serverPath.isNullOrBlank()

    /**
     * Активна ли кнопка «Восстановить»: идёт работа — нет; прочего мало — архив открыт
     * паролем и папка назначения выбрана. Пока архив закрыт паролем, кнопка активна:
     * нажатие подскажет, что сначала «Открыть архив».
     */
    fun startEnabled(running: Boolean, opened: Boolean, keyPrompt: Boolean, destReady: Boolean): Boolean =
        !running && ((opened && destReady) || keyPrompt)

    /**
     * Что мешает начать восстановление: архив не открыт паролем — [Block.PASS_FIRST];
     * назначение на сервере, а папка на сервере не выбрана — [Block.SERVER_FOLDER];
     * назначение на устройстве, а папка не задана — [Block.NO_DEVICE_DIR]; иначе [Block.NONE].
     */
    fun startBlock(opened: Boolean, destLocal: Boolean, serverPath: String?, deviceDirSet: Boolean): Block =
        when {
            !opened -> Block.PASS_FIRST
            !destLocal && serverPath.isNullOrBlank() -> Block.SERVER_FOLDER
            destLocal && !deviceDirSet -> Block.NO_DEVICE_DIR
            else -> Block.NONE
        }

    /**
     * Подпись папки назначения: путь на устройстве или «Сервер: путь»; пустое —
     * текст «не выбрано»/[noServerFolder] (передаются строками ресурсов).
     */
    fun destLabel(
        destLocal: Boolean,
        devicePath: String?,
        serverPath: String?,
        notSelected: String,
        serverColon: String,
        noServerFolder: String
    ): String =
        if (destLocal) {
            devicePath ?: notSelected
        } else {
            serverColon + " " + (serverPath?.ifBlank { null } ?: noServerFolder)
        }

    /** Следующий кадр вращения метки хода. */
    fun nextSpin(frame: Int, frames: Int): Int = if (frames <= 0) 0 else (frame + 1) % frames

    /** Знак вращения по кадру; кадр вне диапазона — первый знак. */
    fun spinMark(frame: Int): String =
        SPIN_FRAMES.getOrElse(frame) { SPIN_FRAMES[0] }
}
