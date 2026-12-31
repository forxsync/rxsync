package org.rxsync.ui

import androidx.lifecycle.ViewModel
import java.io.File
import java.lang.ref.WeakReference
import org.rxsync.crypto.TransitCrypto
import org.rxsync.sync.FoundArchive

/**
 * Состояние экрана восстановления, переживающее пересоздание экрана: найденные архивы
 * и выбранный из них, папка назначения, ход поиска и восстановления, журнал.
 * Ключи данных найденных архивов хранятся здесь и затираются при закрытии экрана
 * ([onCleared]).
 */
class RestoreState : ViewModel() {

    val found = ArrayList<FoundArchive>()

    /** Результат автопоиска (по назначению профиля): не теряется после ручного обзора. */
    val autoFound = ArrayList<FoundArchive>()
    var selected: FoundArchive? = null

    /** Куда восстанавливаем: на устройство (по умолчанию) или на сервер профиля. */
    var destLocal = true
    var destDeviceDir: File? = null
    var destServerPath: String? = null

    /** Какой диалог ждёт разрешения на память (см. onRequestPermissionsResult). */
    var pendingPick = PICK_NONE

    /** Папка, с которой начать после выдачи разрешения на память (из «Настроек»). */
    var pendingExtraDir: String? = null

    /** Папка, из которой взят текущий список архивов: назначение профиля или выбранная вручную. */
    var sourceFolder: String? = null
    var sourceLocal = true

    /** Показан блок пароля архива: архив выбран, но ещё не открыт. */
    var keyPrompt = false

    var scanning = false
    var running = false
    var scanSeq = 0
    val logText = StringBuilder()

    /** Строка хода восстановления: процент, подпись и вращающаяся метка «процесс идёт». */
    var spinFrame = 0
    var progressPercent = 0
    var progressText = ""

    /** Имя текущего файла — выводится второй строкой статуса. */
    var progressName = ""

    /** Ход текущего файла по этапам: скачивание объекта (−1 — не с сервера) и расшифровка. */
    var progressDownload = -1
    var progressDecrypt = 0
    var progressShown = false

    /** Сессии доступа к архиву и серверу профиля: переживают пересоздание экрана, пока он не закрыт. */
    var sessions: org.rxsync.sync.RestoreSessions? = null

    /**
     * Видимый сейчас экран восстановления (null, пока экран пересоздаётся). Ссылка слабая:
     * экран и так живёт, пока он на виду, а закрытый экран сам сбрасывает поле в null.
     */
    @Volatile
    private var hostRef: WeakReference<RestoreActivity>? = null

    var host: RestoreActivity?
        get() = hostRef?.get()
        set(value) {
            hostRef = if (value == null) null else WeakReference(value)
        }

    /** Нажата кнопка «Остановить»: сессии отменены, ждём конца работы. */
    var stopping = false

    /** Итог восстановления — строка состояния, переживает пересоздание экрана. */
    var finishStatus: String? = null

    /** Показать сообщение об успешном завершении, когда экран на виду. */
    var finishToast = false

    /** Окно обзора открыто на устройстве (источник) или на сервере — для ответа окна. */
    var browserSourceLocal = true

    /** Окно обзора открыто на устройстве (назначение) или на сервере. */
    var browserDestLocal = true

    override fun onCleared() {
        wipe(found)
        wipe(autoFound)
        selected = null
    }

    /** Затирает ключи данных и разобранные описания архивов списка. */
    fun wipe(list: MutableList<FoundArchive>) {
        for (f in list) {
            f.dataKey?.let { TransitCrypto.wipe(it) }
            f.dataKey = null
            f.manifest = null
        }
    }

    companion object {
        const val PICK_NONE = 0
        const val PICK_DEST = 1
        const val PICK_SOURCE = 2
    }
}
