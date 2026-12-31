package org.rxsync.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import org.rxsync.data.ProfileSlot
import org.rxsync.data.Schedule

/**
 * Состояние экрана профиля, которое живёт дольше самого экрана: сессия правки
 * (слоты настроек, выбранные ключи, порты протоколов, расписание, признак правок)
 * и черновик верхних полей формы.
 *
 * Нужно, чтобы пересоздание экрана (например, тема «как в системе» сменилась,
 * пока экран был в фоне) не теряло несохранённые правки. Пароли в черновик
 * не попадают: поле восстановится маской, если пароль уже сохранён.
 */
class EditProfileState : ViewModel() {

    /** Ключ текущего слота (направление/сеть). */
    var curKey: String = ""

    /** Настройки всех слотов в пределах сессии правки. */
    val sessionSlots = LinkedHashMap<String, ProfileSlot>()
    val touchedSlots = HashSet<String>()
    val existingKeys = HashSet<String>()

    /** Сохранённое состояние текущего слота и отпечаток FTPS. */
    var baseSlot: ProfileSlot = ProfileSlot()
    var currentFtpFingerprint: String = ""

    /** Выбранные ключи SSH: для обзора SFTP и для rsync через SSH. */
    var selectedSshKeyId: String = ""
    var selectedRsshKeyId: String = ""

    /** Файл ключа, который ждёт парольной фразы в окне ввода (переживает поворот). */
    var pendingKeyUri: Uri? = null

    /** Порты, запомненные для каждого протокола: 0 — FTP, 1 — FTPS. */
    var plainPort: Int = 21
    var securePort: Int = 21
    var currentAccess: Int = 1

    /** В форме есть несохранённые правки (для вопроса при закрытии). */
    var dirty: Boolean = false

    /** Своё расписание профиля. */
    var schedRows: MutableList<Schedule.Row> = ArrayList()

    // ---------- черновик верхних полей формы ----------

    /** Черновик заполнен (экран уже открывался и сохранял поля при уходе в фон). */
    var hasDraft: Boolean = false
    var name: String = ""
    var direction: String = ""
    var internet: Boolean = false
    var options: String = ""
    var slot: ProfileSlot = ProfileSlot()
    var schedEnabled: Boolean = false
    var schedAfter: Boolean = false
    var schedOwnMode: Boolean = false
    var encrypt: Boolean = false
    var deletePlain: Boolean = false
}
