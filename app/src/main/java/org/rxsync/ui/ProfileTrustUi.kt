package org.rxsync.ui

import android.view.View
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.data.HostSpec
import org.rxsync.data.Profile
import org.rxsync.data.SshConfig
import org.rxsync.data.SshKnownHosts
import org.rxsync.net.FtpTls
import org.rxsync.net.SshKex

/**
 * Доверие серверу в редакторе профиля: ключ сервера обзора SFTP, ключ сервера rsync
 * через SSH, сертификат FTPS, строка о версии TLS и пометки об обмене ключами.
 * Блоки формы раздуваются по требованию, поэтому все поля ищутся в корне блока,
 * а нераздутый блок пропускается.
 */
class ProfileTrustUi(
    private val activity: ThemedActivity,
    private val state: EditProfileState,
    private val profile: () -> Profile,
    private val hostText: () -> String,
    private val vSsh: () -> View?,
    private val vRssh: () -> View?,
    private val vFtpAuth: () -> View?,
    private val sshPort: () -> Int,
    private val rsshPort: () -> Int,
    private val ftpPort: () -> Int,
    private val ftpCompatChecked: () -> Boolean,
    private val tlsNote: () -> TextView
) {

    /** Обновление после возврата на экран и после закрытия обзора. */
    fun refresh() {
        if (vSsh() != null) {
            updateHostKeyUi()
            updateRsshHostKeyUi()
            updateSshKexNotes()
        }
        if (vFtpAuth() != null) updateFtpCertUi()
    }

    /** Спойлер «Ключ сервера (SSH)»: состояние доверия и сброс. */
    fun updateHostKeyUi() {
        val root = vSsh() ?: return
        val stateView = root.findViewById<TextView>(R.id.ssh_hostkey_state)
        val reset = root.findViewById<View>(R.id.ssh_hostkey_reset)
        val summary = root.findViewById<TextView>(R.id.ssh_hostkey_summary)
        val h = HostSpec.bare(hostText())
        if (h.isEmpty()) {
            stateView.text = activity.getString(R.string.edit_host_empty)
            summary.text = activity.getString(R.string.edit_host_empty)
            reset.visibility = View.GONE
            return
        }
        val port = sshPort()
        val known = SshKnownHosts.get(activity, h, port)
        if (known == null) {
            stateView.text = activity.getString(R.string.edit_host_unchecked)
            reset.visibility = View.GONE
        } else {
            stateView.text = activity.getString(R.string.edit_host_trusted, known.fingerprint, known.type)
            reset.visibility = View.VISIBLE
        }
        summary.text = stateView.text
    }

    /** Спойлер «Ключ сервера (rsync через SSH)»: состояние доверия и сброс. */
    fun updateRsshHostKeyUi() {
        val root = vRssh() ?: return
        val stateView = root.findViewById<TextView>(R.id.rssh_hostkey_state)
        val reset = root.findViewById<View>(R.id.rssh_hostkey_reset)
        val summary = root.findViewById<TextView>(R.id.rssh_hostkey_summary)
        val h = HostSpec.bare(hostText())
        if (h.isEmpty()) {
            stateView.text = activity.getString(R.string.edit_host_empty)
            summary.text = activity.getString(R.string.edit_host_empty)
            reset.visibility = View.GONE
            return
        }
        val port = rsshPort()
        val known = SshKnownHosts.get(activity, h, port)
        if (known == null) {
            stateView.text = activity.getString(R.string.edit_host_unchecked)
            reset.visibility = View.GONE
        } else {
            stateView.text = activity.getString(R.string.edit_host_trusted, known.fingerprint, known.type)
            reset.visibility = View.VISIBLE
        }
        summary.text = stateView.text
    }

    /** Спойлер «Сертификат сервера (FTPS)»: состояние доверия и сброс. */
    fun updateFtpCertUi() {
        val root = vFtpAuth() ?: return
        val stateView = root.findViewById<TextView>(R.id.ftp_cert_state)
        val reset = root.findViewById<View>(R.id.ftp_cert_reset)
        val summary = root.findViewById<TextView>(R.id.ftp_cert_summary)
        val h = HostSpec.bare(hostText())
        if (h.isEmpty()) {
            stateView.text = activity.getString(R.string.edit_host_empty)
            summary.text = activity.getString(R.string.edit_host_empty)
            reset.visibility = View.GONE
            return
        }
        if (state.currentFtpFingerprint.isEmpty()) {
            stateView.text = activity.getString(R.string.edit_host_unchecked)
            reset.visibility = View.GONE
        } else {
            stateView.text = activity.getString(R.string.edit_cert_trusted, state.currentFtpFingerprint)
            reset.visibility = View.VISIBLE
        }
        summary.text = stateView.text
        updateFtpsTlsNote(h)
    }

    /**
     * Строка о версии TLS последнего подключения к FTPS-серверу — под выбором типа доступа:
     * зелёная для TLS 1.2/1.3 и предупреждение цветом для устаревших TLS 1.0/1.1.
     * Показывается только для FTPS и только после первого подключения. Если галочка
     * «Режим совместимости» не совпадает с версией прошлого подключения (например, её
     * выключили после TLS 1.0), строка скрыта до нового успешного подключения: она
     * больше не описывает то, что предложит Rxsync.
     */
    fun updateFtpsTlsNote(hostValue: String) {
        val note = tlsNote()
        if (state.currentAccess != 1 || hostValue.isEmpty()) {
            note.visibility = View.GONE
            return
        }
        val typed = ftpPort()
        val port = if (state.currentAccess == 1) typed else state.securePort
        val protocol = if (hostValue.isEmpty() || port <= 0) null
            else FtpTls.last(activity, profile().id, hostValue, port)
        if (protocol.isNullOrEmpty()) {
            note.visibility = View.GONE
            return
        }
        val legacy = FtpTls.isLegacy(protocol)
        if (legacy != ftpCompatChecked()) {
            note.visibility = View.GONE
            return
        }
        val pal = AppTheme.palette()
        val version = FtpTls.shortVersion(protocol)
        note.text = when {
            legacy -> activity.getString(R.string.ftp_tls_legacy, version)
            version == "1.3" -> activity.getString(R.string.ftp_tls_note13)
            else -> activity.getString(R.string.ftp_tls_note, version)
        }
        // Устаревшие версии — предупреждение цветом, современные — зелёным.
        note.setTextColor(if (legacy) pal.warn else pal.ok)
        note.visibility = View.VISIBLE
    }

    /** Пометки об обмене ключами SSH в раздутых блоках. */
    fun updateSshKexNotes() {
        val ssh = vSsh()
        val rssh = vRssh()
        if (ssh == null && rssh == null) return
        val browse = SshConfig.browse(profile())
        val rsync = SshConfig.rsync(profile())
        ssh?.findViewById<TextView>(R.id.ssh_kex_note)?.text = kexNote(browse.host)
        rssh?.findViewById<TextView>(R.id.rssh_kex_note)?.text = kexNote(rsync.host)
    }

    private fun kexNote(host: String): CharSequence {
        // Пока идёт проба, известен только итог проб и подсказка о будущем выборе;
        // после пробы и первого подключения показывается выбранный сервером обмен.
        val last = SshKex.last(activity, profile().id, host)
        if (last == null) {
            if (SshKex.available() == null) {
                SshKex.probe {
                    if (!activity.isFinishing && !activity.isDestroyed) updateSshKexNotes()
                }
            }
            return activity.getString(R.string.ssh_kex_unknown)
        }
        return when (last) {
            SshKex.HYBRID -> activity.getString(R.string.ssh_kex_hybrid)
            SshKex.SNTRUP, SshKex.SNTRUP_OPENSSH -> activity.getString(R.string.ssh_kex_sntrup, last)
            else -> activity.getString(R.string.ssh_kex_classic)
        }
    }

    /** Сброс доверия к ключу сервера обзора SFTP. */
    fun confirmResetHostKey() {
        val h = HostSpec.bare(hostText())
        if (h.isEmpty()) return
        val port = sshPort()
        ConfirmDialog.show(
            activity,
            CONFIRM_RESET_HOST,
            title = activity.getString(R.string.edit_reset_trust_title),
            message = activity.getString(R.string.edit_reset_host_msg, h, port),
            positive = activity.getString(R.string.common_reset),
            negative = activity.getString(R.string.common_cancel),
            extra = "$h|$port"
        )
    }

    /** Сброс доверия к ключу сервера rsync через SSH. */
    fun confirmResetRsshHostKey() {
        val h = HostSpec.bare(hostText())
        if (h.isEmpty()) return
        val port = rsshPort()
        ConfirmDialog.show(
            activity,
            CONFIRM_RESET_RSSH,
            title = activity.getString(R.string.edit_reset_trust_title),
            message = activity.getString(R.string.edit_reset_host_msg, h, port),
            positive = activity.getString(R.string.common_reset),
            negative = activity.getString(R.string.common_cancel),
            extra = "$h|$port"
        )
    }

    /** Сброс доверия к сертификату сервера FTPS. */
    fun confirmResetFtpCert() {
        val h = HostSpec.bare(hostText())
        if (h.isEmpty()) return
        ConfirmDialog.show(
            activity,
            CONFIRM_RESET_FTP,
            title = activity.getString(R.string.edit_reset_trust_title),
            message = activity.getString(R.string.edit_reset_cert_msg, h),
            positive = activity.getString(R.string.common_reset),
            negative = activity.getString(R.string.common_cancel),
            extra = h
        )
    }

    companion object {
        const val CONFIRM_RESET_HOST = "edit:reset_host"
        const val CONFIRM_RESET_RSSH = "edit:reset_rssh"
        const val CONFIRM_RESET_FTP = "edit:reset_ftp"
    }
}
