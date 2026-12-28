package org.rxsync.sync

import org.rxsync.ui.Lang

/**
 * Памятка в корне архива: как расшифровать архив без приложения Rxsync.
 * Чистый текст на языке приложения — проверяется JVM-тестами.
 */
internal object ArchiveNote {

    private const val REPO_URL = "https://github.com/forxsync/rxsync"

    /** Текст памятки в корне архива: как расшифровать архив без приложения Rxsync. */
    fun text(archiveName: String, lang: String): String = when (lang) {
        Lang.EN -> textEn(archiveName)
        Lang.ZH -> textZh(archiveName)
        else -> textRu(archiveName)
    }

    private fun textEn(archiveName: String): String =
        "HOW TO DECRYPT AN RXSYNC ARCHIVE\n" +
            "\n" +
            "Next to this file is the encrypted archive of the Rxsync app ($archiveName):\n" +
            "the .rxsync-index index and the data folder with encrypted files.\n" +
            "\n" +
            "There are two ways to decrypt.\n" +
            "\n" +
            "1. With the Rxsync app for Android. In Rxsync: «Restore from archive…» in the profile\n" +
            "   menu or «Settings» → «Restore encrypted data».\n" +
            "   Download: $REPO_URL\n" +
            "   The archive password is needed (if the archive was created not on this phone).\n" +
            "\n" +
            "2. With a script on a computer (Python 3): rxsync-decrypt.py from the Releases section\n" +
            "   of the same repository. Copy the archive (folder $archiveName) to the computer\n" +
            "   entirely and run:\n" +
            "\n" +
            "       python3 rxsync-decrypt.py $archiveName <destination>\n" +
            "\n" +
            "   The script will ask for the archive password. Requires the libraries cryptography and argon2-cffi:\n" +
            "       pip install cryptography argon2-cffi\n" +
            "\n" +
            "The archive is not changed during decryption: files are only read.\n"

    private fun textZh(archiveName: String): String =
        "如何解密 RXSYNC 归档\n" +
            "\n" +
            "此文件旁边是 Rxsync 程序的加密归档（$archiveName）：\n" +
            "索引 .rxsync-index 和存放加密文件的 data 文件夹。\n" +
            "\n" +
            "有两种解密方式。\n" +
            "\n" +
            "1. 使用 Android 版 Rxsync。在 Rxsync 中：配置文件菜单里的「从归档恢复…」\n" +
            "   或「设置」→「恢复加密数据」。\n" +
            "   下载：$REPO_URL\n" +
            "   需要归档密码（如果归档不是在此手机上创建的）。\n" +
            "\n" +
            "2. 在电脑上用脚本（Python 3）：同一仓库 Releases 部分的 rxsync-decrypt.py。\n" +
            "   将归档（文件夹 $archiveName）完整复制到电脑并执行：\n" +
            "\n" +
            "       python3 rxsync-decrypt.py $archiveName <恢复到>\n" +
            "\n" +
            "   脚本会询问归档密码。需要 cryptography 和 argon2-cffi 库：\n" +
            "       pip install cryptography argon2-cffi\n" +
            "\n" +
            "解密时归档不会被修改：文件只被读取。\n"

    private fun textRu(archiveName: String): String =
        "КАК РАСШИФРОВАТЬ АРХИВ RXSYNC\n" +
            "\n" +
            "Рядом с этим файлом лежит шифрованный архив программы Rxsync ($archiveName):\n" +
            "индекс .rxsync-index и папка data с зашифрованными файлами.\n" +
            "\n" +
            "Расшифровать можно двумя способами.\n" +
            "\n" +
            "1. Программой Rxsync для Android. В Rxsync: «Восстановить из архива…» в меню\n" +
            "   профиля или «Настройки» → «Восстановление зашифрованных данных».\n" +
            "   Скачать: $REPO_URL\n" +
            "   Нужен пароль архива (если архив создан не на этом телефоне).\n" +
            "\n" +
            "2. Скриптом на компьютере (Python 3): rxsync-decrypt.py из раздела Releases\n" +
            "   того же репозитория. Скопируйте архив (папку $archiveName) на компьютер\n" +
            "   целиком и выполните:\n" +
            "\n" +
            "       python3 rxsync-decrypt.py $archiveName КудаВосстановить\n" +
            "\n" +
            "   Скрипт спросит пароль архива. Нужны библиотеки cryptography и argon2-cffi:\n" +
            "       pip install cryptography argon2-cffi\n" +
            "\n" +
            "Архив при расшифровке не изменяется: файлы только читаются.\n"
}
