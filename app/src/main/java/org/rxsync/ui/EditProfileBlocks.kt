package org.rxsync.ui

import android.view.View
import android.view.ViewStub
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityEditProfileBinding
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshAuth
import org.rxsync.data.SshKey
import org.rxsync.data.SshKeys
import org.rxsync.data.SshPaths
import java.util.Locale

/**
 * Блоки формы редактора профиля, раздуваемые по требованию (ViewStub): вход FTP/FTPS,
 * вход SSH, вход rsync-демона, rsync через SSH и спойлер «Дополнительно».
 *
 * На экране одновременно нужен один блок типа доступа и спойлер «Дополнительно» —
 * это примерно 130 представлений из 190. Поэтому каждый блок лежит в отдельном макете
 * и раздувается при первом показе, а значения ещё не раздутого блока хранятся
 * в [slot] и переносятся в поля при раздувании (см. [showSlot]).
 */
class EditProfileBlocks(
    internal val activity: EditProfileActivity,
    internal val binding: ActivityEditProfileBinding,
    internal val state: EditProfileState,
    internal val keySection: SshKeySection,
    /** Галка «режим совместимости FTPS» в верхней части формы. */
    internal val ftpCompatChecked: () -> Boolean,
    /** Выбрана сеть «Интернет» в переключателе сети. */
    internal val internet: () -> Boolean,
    internal val profile: () -> Profile
) {

    internal var vFtpAuth: View? = null
    internal var vSsh: View? = null
    internal var vRsyncAuth: View? = null
    internal var vRssh: View? = null
    internal var vAdvanced: View? = null

    /** Слот, показанный в форме сейчас: источник значений для нераздутых блоков. */
    var slot: ProfileSlot = ProfileSlot()

    /** Раздутый блок входа FTP/FTPS или null. */
    val ftpAuthView: View? get() = vFtpAuth

    /** Раздутый блок входа SSH или null. */
    val sshView: View? get() = vSsh

    /** Раздутый блок входа rsync-демона или null. */
    val rsyncAuthView: View? get() = vRsyncAuth

    /** Раздутый блок rsync через SSH или null. */
    val rsshView: View? get() = vRssh

    /** Раздутый спойлер «Дополнительно» или null. */
    val advancedView: View? get() = vAdvanced

    /**
     * Пункты спиннеров входа, выставленные самой формой. Спиннер присылает onItemSelected
     * ещё и после программного выбора — такой приход правкой не считается.
     */
    internal var selSshAuth = 0
    internal var selRsyncAuth = 0
    internal var selRsshAuth = 0

    internal val ftpAuthBlock: View
        get() = vFtpAuth ?: bindBlock(binding.stubFtpAuth) {
            vFtpAuth = it
            bindFtpAuth(it)
        }

    internal val sshBlock: View
        get() = vSsh ?: bindBlock(binding.stubSsh) {
            vSsh = it
            bindSsh(it)
        }

    internal val rsyncAuthBlock: View
        get() = vRsyncAuth ?: bindBlock(binding.stubRsyncAuth) {
            vRsyncAuth = it
            bindRsyncAuth(it)
        }

    internal val rsshBlock: View
        get() = vRssh ?: bindBlock(binding.stubRsyncSsh) {
            vRssh = it
            bindRssh(it)
        }

    internal val advancedBlock: View
        get() = vAdvanced ?: bindBlock(binding.stubAdvanced) {
            vAdvanced = it
            bindAdvanced(it)
        }

    // ---------- Видимость блоков ----------

    /** Показывает или прячет блоки формы по плану видимости текущих значений. */
    fun applyPlan(plan: ProfileVisibility.Plan) {
        arrangeRsync(plan.rsyncFirst)
        showBlock(binding.stubFtpAuth, vFtpAuth, plan.ftpAuth) { ftpAuthBlock }
        // Спойлер сертификата — только для FTPS; предупреждение о незашифрованном FTP — для FTP.
        vFtpAuth?.let { v ->
            v.findViewById<View>(R.id.ftp_cert_spoiler).visibility =
                if (plan.ftpCert) View.VISIBLE else View.GONE
        }
        showBlock(binding.stubSsh, vSsh, plan.sshBlock) { sshBlock }
        showBlock(binding.stubRsyncAuth, vRsyncAuth, plan.rsyncAuthBlock) { rsyncAuthBlock }
        showBlock(binding.stubRsyncSsh, vRssh, plan.rsshBlock) { rsshBlock }
        vRssh?.let { v ->
            // Галочки «взять из SFTP-обзора» имеют смысл, только когда обзор идёт по SFTP.
            InfoTipUi.setVisible(v.findViewById(R.id.rsync_browse_login), plan.browseChecks)
            InfoTipUi.setVisible(v.findViewById(R.id.rsync_browse_auth), plan.browseChecks)
            v.findViewById<View>(R.id.block_rssh_login).visibility = if (plan.rsshLogin) View.VISIBLE else View.GONE
            v.findViewById<View>(R.id.block_rssh_auth).visibility = if (plan.rsshAuth) View.VISIBLE else View.GONE
            v.findViewById<View>(R.id.rssh_hostkey_spoiler).visibility =
                if (plan.rsshHostKey) View.VISIBLE else View.GONE
        }
        // Спойлер опытных настроек: корни путей и путь к rsync.
        showBlock(binding.stubAdvanced, vAdvanced, plan.advanced) { advancedBlock }
        vAdvanced?.let { v ->
            setVisible3(v, R.id.label_ssh_root, R.id.edit_ssh_root, R.id.ssh_root_note, plan.sshRoot)
            setVisible3(v, R.id.label_rssh_root, R.id.edit_rssh_root, R.id.rssh_root_note, plan.rsshRoot)
            setVisible3(v, R.id.label_remote_rsync, R.id.edit_rsync_remote_path, R.id.rsync_path_preview, plan.remoteRsync)
        }
    }

    /** Видимость трёх полей блока разом: подпись, поле, примечание. */
    internal fun setVisible3(root: View, idLabel: Int, idField: Int, idNote: Int, visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        root.findViewById<View>(idLabel).visibility = v
        root.findViewById<View>(idField).visibility = v
        root.findViewById<View>(idNote).visibility = v
    }

    /**
     * Показывает или прячет блок формы. Нераздутый блок — это его ViewStub: прячем сам
     * ViewStub, а видимый блок раздувается (ensure).
     */
    internal inline fun showBlock(stub: ViewStub, inflated: View?, visible: Boolean, ensure: () -> View) {
        if (visible) {
            ensure().visibility = View.VISIBLE
        } else {
            (inflated ?: stub).visibility = View.GONE
        }
    }

    // ---------- Значения полей блоков ----------

    /** Положение спиннера входа SSH-обзора: из поля, если блок раздут, иначе из модели. */
    fun sshAuthPos(): Int = if (vSsh != null) sshAuth.selectedItemPosition.coerceAtLeast(0)
        else if (slot.sshAuth == SshAuth.PASSWORD) 1 else 0

    /** Положение спиннера входа rsync через SSH. */
    fun rsshAuthPos(): Int = if (vRssh != null) rsshAuth.selectedItemPosition.coerceAtLeast(0)
        else if (slot.rsyncSshAuth == SshAuth.PASSWORD) 1 else 0

    /** Положение спиннера входа rsync-демона (0 — логин, 1 — анонимно). */
    fun rsyncAuthPos(): Int = if (vRsyncAuth != null) rsyncAuth.selectedItemPosition.coerceAtLeast(0)
        else if (slot.rsyncAuth == RsyncAuth.ANONYMOUS) 1 else 0

    /** Галочка «взять логин и порт из SFTP-обзора»: из поля, если блок раздут, иначе из модели. */
    fun rsshLoginChecked(): Boolean = if (vRssh != null) rsyncBrowseLogin.isChecked
        else slot.rsyncSshUseBrowseLogin

    /** Галочка «взять ключ/пароль из SFTP-обзора». */
    fun rsshAuthChecked(): Boolean = if (vRssh != null) rsyncBrowseAuth.isChecked
        else slot.rsyncSshUseBrowseAuth

    /** Порт обзора SFTP: из поля, если блок раздут, иначе из модели. */
    fun sshPortNow(): Int = if (vSsh != null) sshPort.text.toString().trim().toIntOrNull() ?: 22
        else slot.sshPort

    /** Порт rsync через SSH: из поля, если блок раздут, иначе из модели. */
    fun rsshPortNow(): Int = if (vRssh != null) rsshPort.text.toString().trim().toIntOrNull() ?: 22
        else slot.rsyncSshPort

    /** Введённый порт FTP, если блок раздут; иначе — порт из состояния. */
    fun typedFtpPort(): Int = if (vFtpAuth != null) ftpPort.text.toString().trim().toIntOrNull() ?: 21
        else if (state.currentAccess == 0) state.plainPort else state.securePort

    /** Введённый порт FTP из поля; поле раздувается, если блока ещё нет на экране. */
    fun ftpPortTyped(): Int = ftpPort.text.toString().trim().toIntOrNull() ?: 21

    /** Показать порт FTP в поле; поле раздувается, если блока ещё нет на экране. */
    fun showFtpPort(port: Int) {
        ftpPort.setText(num(port))
    }

    // ---------- Заполнение блоков из slot ----------

    /** Показывает значения [slot] в раздутых блоках; нераздутые возьмут их при раздувании. */
    fun showSlot() {
        fillFtpAuth()
        fillSsh()
        fillRsyncAuth()
        fillRssh()
        fillAdvanced()
        updateRsyncAuthUi()
    }

    internal fun fillFtpAuth() {
        if (vFtpAuth == null) return
        ftpPort.setText(num(if (state.currentAccess == 1) state.securePort else state.plainPort))
        ftpUser.setText(slot.ftpUser)
        setSecretMasks()
        activity.updateFtpCertUi()
    }

    internal fun fillSsh() {
        if (vSsh == null) return
        sshPort.setText(num(slot.sshPort))
        sshUser.setText(slot.sshUser)
        sshAuth.setSelection(if (slot.sshAuth == SshAuth.PASSWORD) 1 else 0)
        selSshAuth = sshAuth.selectedItemPosition
        setSecretMasks()
        updateKeyLabel()
        updateSshAuthUi()
        activity.updateHostKeyUi()
    }

    internal fun fillRsyncAuth() {
        if (vRsyncAuth == null) return
        rsyncPort.setText(num(slot.port))
        rsyncUser.setText(if (slot.rsyncAuth == RsyncAuth.ANONYMOUS) "" else slot.rsyncUser)
        rsyncAuth.setSelection(if (slot.rsyncAuth == RsyncAuth.ANONYMOUS) 1 else 0)
        selRsyncAuth = rsyncAuth.selectedItemPosition
        setSecretMasks()
        updateRsyncAuthUi()
    }

    internal fun fillRssh() {
        if (vRssh == null) return
        rsyncBrowseLogin.isChecked = slot.rsyncSshUseBrowseLogin
        rsyncBrowseAuth.isChecked = slot.rsyncSshUseBrowseAuth
        rsshPort.setText(num(slot.rsyncSshPort))
        rsshUser.setText(slot.rsyncSshUser)
        rsshAuth.setSelection(if (slot.rsyncSshAuth == SshAuth.PASSWORD) 1 else 0)
        selRsshAuth = rsshAuth.selectedItemPosition
        setSecretMasks()
        updateRsshKeyLabel()
        updateRsshAuthUi()
        activity.updateRsshHostKeyUi()
    }

    internal fun fillAdvanced() {
        if (vAdvanced == null) return
        sshRootEdit.setText(slot.sshRoot.ifEmpty { "/" })
        rsshRootEdit.setText(slot.rsyncSshRoot.ifEmpty { "/" })
        rsyncRemotePath.setText(ProfileForm.sshRsyncPath(slot.sshRsyncPath))
    }

}
