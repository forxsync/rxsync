package org.rxsync.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import org.rxsync.data.ProfileSlot
import org.rxsync.data.Schedule

/** Состояние экрана профиля, которое живёт дольше самого экрана: сессия правки и черновик верхних полей формы. */
class EditProfileState : ViewModel() {

    var curKey: String = ""

    val sessionSlots = LinkedHashMap<String, ProfileSlot>()
    val touchedSlots = HashSet<String>()
    val existingKeys = HashSet<String>()

    var baseSlot: ProfileSlot = ProfileSlot()
    var currentFtpFingerprint: String = ""

    var selectedSshKeyId: String = ""
    var selectedRsshKeyId: String = ""

    var pendingKeyUri: Uri? = null

    var plainPort: Int = 21
    var securePort: Int = 21
    var smbPort: Int = 445
    var currentAccess: Int = 1

    var dirty: Boolean = false

    var schedRows: MutableList<Schedule.Row> = ArrayList()

    var hasDraft: Boolean = false
    var name: String = ""
    var direction: String = ""
    var internet: Boolean = false
    var options: String = ""
    var filters: String = ""
    var trashDir: String = ""
    var slot: ProfileSlot = ProfileSlot()
    var schedEnabled: Boolean = false
    var schedAfter: Boolean = false
    var schedOwnMode: Boolean = false
    var encrypt: Boolean = false
    var deletePlain: Boolean = false
}
