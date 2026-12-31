package org.rxsync.sync

import android.content.Context
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Profile
import org.rxsync.data.Secrets
import org.rxsync.net.Ssh
import org.rxsync.ui.Lang

/**
 * Зашифрованная синхронизация (транзитное шифрование).
 *
 * Каждая папка-источник шифруется в свою папку рядом с её папкой в назначении:
 * обычная синхронизация кладёт источник «Internet» в «<назначение>/Internet», а шифрованная —
 * в «<назначение>/Internet-Encrypted» (объекты со случайными именами в data/ и зашифрованный
 * индекс .rxsync-index). Поэтому обычная синхронизация с --delete архив не трогает: он лежит
 * не внутри её папки-приёмника. Незашифрованные данные читаются на устройстве, открытый текст
 * на диск не пишется. Неизменённые файлы (размер и время совпали с индексом) не перешифровываются.
 * Новый индекс попадает на назначение раньше, чем удаляются устаревшие объекты.
 *
 * Рабочий индекс и архив на устройстве — в [EncryptLocalIndex], запуск — в [EncryptTask],
 * обработка одного источника — в [EncryptSourcePass], доставка — в [EncryptDelivery].
 */
object EncryptRunner {

    /**
     * Памятка в корне архива: как расшифровать, если приложения под рукой нет.
     * Имя файла — на языке приложения (сейчас русский).
     */
    const val NOTE_NAME = "КАК-РАСШИФРОВАТЬ-ENCRYPTED.txt"

    /** Имя файла-памятки в корне архива — на языке приложения в момент создания архива. */
    fun noteName(context: Context): String = when (Lang.active(context)) {
        Lang.EN -> "HOW-TO-DECRYPT-ENCRYPTED.txt"
        Lang.ZH -> "如何解密-ENCRYPTED.txt"
        else -> NOTE_NAME
    }

    fun run(
        context: Context,
        profile: Profile,
        listener: RsyncRunner.Listener?,
        prompt: Ssh.HostKeyPrompt?
    ): SyncOutcome {
        val key = Secrets.encKey(context, profile.id)
        val password = Secrets.encPassword(context, profile.id)
        try {
            if (key.size != 32 || password.isEmpty()) {
                return SyncOutcome(false, context.getString(R.string.enc_err_no_enc_pass))
            }
            return EncryptTask(context, profile, listener, prompt, key, password).run()
        } finally {
            TransitCrypto.wipe(key)
            KeystoreSecret.wipe(password)
        }
    }

    /** Рабочая папка профиля (stage по источникам). */
    fun workDir(context: Context, profileId: String): java.io.File =
        EncryptLocalIndex.workDir(context, profileId)

    /** Есть ли на устройстве рабочий индекс архива хотя бы одного источника. */
    fun hasLocalIndex(context: Context, profileId: String): Boolean =
        EncryptLocalIndex.hasLocalIndex(context, profileId)

    /**
     * Сколько записей в рабочем индексе архива на устройстве (0 — индекса нет или он пуст).
     * Нужно ведущему: если архив ведомого пуст, кэш списка файлов не годится — качать всё заново.
     */
    fun localIndexEntries(context: Context, profileId: String): Int =
        EncryptLocalIndex.localIndexEntries(context, profileId)

    /**
     * Файлы из архива на устройстве: путь «папка/путь», размер и время изменения
     * в секундах — как в кэше списка файлов ведущего ([LeaderCache]). Нужно, чтобы после
     * обновления или смены путей ведущий не качал заново то, что уже лежит в архиве.
     *
     * В индексе путь записан от папки-источника шифрованного профиля («имя источника/…»),
     * а кэш ведущего считает пути от его назначения («папка источника на сервере/…»),
     * поэтому имя папки-источника отрезается: источник связанного профиля — это и есть
     * назначение ведущего.
     */
    fun archivedEntries(context: Context, profileId: String): Map<String, LeaderCache.Item> =
        EncryptLocalIndex.archivedEntries(context, profileId)
}
