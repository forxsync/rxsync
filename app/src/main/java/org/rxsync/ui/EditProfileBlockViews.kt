package org.rxsync.ui

import android.view.View
import android.view.ViewStub
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import org.rxsync.app.R
import java.util.Locale

    internal val EditProfileBlocks.blockSshKey: View get() = sshBlock.findViewById(R.id.block_ssh_key)
    internal val EditProfileBlocks.blockSshPass: View get() = sshBlock.findViewById(R.id.block_ssh_pass)
    internal val EditProfileBlocks.sshPort: EditText get() = sshBlock.findViewById(R.id.edit_ssh_port)
    internal val EditProfileBlocks.sshUser: EditText get() = sshBlock.findViewById(R.id.edit_ssh_user)
    internal val EditProfileBlocks.sshAuth: Spinner get() = sshBlock.findViewById(R.id.edit_ssh_auth)
    internal val EditProfileBlocks.sshKeyView: TextView get() = sshBlock.findViewById(R.id.ssh_key_view)
    internal val EditProfileBlocks.sshKeyPass: EditText get() = sshBlock.findViewById(R.id.edit_ssh_keypass)
    internal val EditProfileBlocks.sshKeyPassSummary: TextView get() = sshBlock.findViewById(R.id.ssh_keypass_summary)
    internal val EditProfileBlocks.sshKeyPassBody: View get() = sshBlock.findViewById(R.id.ssh_keypass_body)
    internal val EditProfileBlocks.sshPass: EditText get() = sshBlock.findViewById(R.id.edit_ssh_pass)
    internal val EditProfileBlocks.sshPassNote: View get() = sshBlock.findViewById(R.id.ssh_pass_note)

    internal val EditProfileBlocks.ftpPort: EditText get() = ftpAuthBlock.findViewById(R.id.edit_ftp_port)
    internal val EditProfileBlocks.ftpUser: EditText get() = ftpAuthBlock.findViewById(R.id.edit_ftp_user)
    internal val EditProfileBlocks.ftpPass: EditText get() = ftpAuthBlock.findViewById(R.id.edit_ftp_pass)
    internal val EditProfileBlocks.smbDomain: EditText get() = ftpAuthBlock.findViewById(R.id.edit_smb_domain)

    internal val EditProfileBlocks.blockRsyncPass: View get() = rsyncAuthBlock.findViewById(R.id.block_rsync_pass)
    internal val EditProfileBlocks.rsyncPort: EditText get() = rsyncAuthBlock.findViewById(R.id.edit_port)
    internal val EditProfileBlocks.rsyncUser: EditText get() = rsyncAuthBlock.findViewById(R.id.edit_rsync_user)
    internal val EditProfileBlocks.rsyncPass: EditText get() = rsyncAuthBlock.findViewById(R.id.edit_rsync_pass)
    internal val EditProfileBlocks.rsyncAuth: Spinner get() = rsyncAuthBlock.findViewById(R.id.edit_rsync_auth)
    internal val EditProfileBlocks.rsyncAnonNote: View get() = rsyncAuthBlock.findViewById(R.id.rsync_anon_note)

    internal val EditProfileBlocks.blockRsshKey: View get() = rsshBlock.findViewById(R.id.block_rssh_key)
    internal val EditProfileBlocks.blockRsshPass: View get() = rsshBlock.findViewById(R.id.block_rssh_pass)
    internal val EditProfileBlocks.rsyncBrowseLogin: CheckBox get() = rsshBlock.findViewById(R.id.rsync_browse_login)
    internal val EditProfileBlocks.rsyncBrowseAuth: CheckBox get() = rsshBlock.findViewById(R.id.rsync_browse_auth)
    internal val EditProfileBlocks.rsshPassNote: View get() = rsshBlock.findViewById(R.id.rssh_pass_note)
    internal val EditProfileBlocks.rsshPort: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_port)
    internal val EditProfileBlocks.rsshUser: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_user)
    internal val EditProfileBlocks.rsshAuth: Spinner get() = rsshBlock.findViewById(R.id.edit_rssh_auth)
    internal val EditProfileBlocks.rsshKeyView: TextView get() = rsshBlock.findViewById(R.id.rssh_key_view)
    internal val EditProfileBlocks.rsshKeyPass: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_keypass)
    internal val EditProfileBlocks.rsshKeyPassSummary: TextView get() = rsshBlock.findViewById(R.id.rssh_keypass_summary)
    internal val EditProfileBlocks.rsshPass: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_pass)

    internal val EditProfileBlocks.sshRootEdit: EditText get() = advancedBlock.findViewById(R.id.edit_ssh_root)
    internal val EditProfileBlocks.rsshRootEdit: EditText get() = advancedBlock.findViewById(R.id.edit_rssh_root)
    internal val EditProfileBlocks.rsyncRemotePath: EditText get() = advancedBlock.findViewById(R.id.edit_rsync_remote_path)
    internal val EditProfileBlocks.trashDirEdit: EditText get() = advancedBlock.findViewById(R.id.edit_trash_dir)

    internal fun EditProfileBlocks.bindBlock(stub: ViewStub, bind: (View) -> Unit): View {
        val root = stub.inflate()
        LargeFont.stackTaggedRows(activity, root)
        val prev = activity.loading
        activity.loading = true
        try {
            bind(root)
        } finally {
            activity.loading = prev
        }
        // Общий проход по теме: блок раздут после onContentChanged, поэтому цвета разметки
        // (в том числе кнопки «Порт по умолчанию» — красный акцент из стиля) надо перекрасить.
        ThemePaint.applyShadows(root, activity.resources.displayMetrics.density, activity.shadowsAllowed())
        return root
    }

    internal fun EditProfileBlocks.bindFtpAuth(root: View) {
        activity.setupSpoiler(
            root.findViewById(R.id.ftp_cert_header), root.findViewById(R.id.ftp_cert_summary),
            root.findViewById(R.id.ftp_cert_body), root.findViewById(R.id.ftp_cert_arrow)
        )
        root.findViewById<View>(R.id.ftp_port_default).setOnClickListener {
            val def = defaultPort()
            when (state.currentAccess) {
                0 -> state.plainPort = def
                4 -> state.smbPort = def
                else -> state.securePort = def
            }
            ftpPort.setText(num(def))
        }
        root.findViewById<View>(R.id.ftp_cert_reset).setOnClickListener { activity.confirmResetFtpCert() }
        val port = root.findViewById<EditText>(R.id.edit_ftp_port)
        port.addTextChangedListener(activity.simpleWatcher { activity.updateFtpCertUi() })
        InfoTipUi.attach(activity, ProfileTips.FTP)
        fillFtpAuth()
        for (f in listOf(
            port, root.findViewById<EditText>(R.id.edit_ftp_user),
            root.findViewById<EditText>(R.id.edit_ftp_pass),
            root.findViewById<EditText>(R.id.edit_smb_domain)
        )) f.addTextChangedListener(activity.simpleWatcher { activity.markDirty() })
    }

    internal fun EditProfileBlocks.bindSsh(root: View) {
        activity.setupSpoiler(
            root.findViewById(R.id.ssh_hostkey_header), root.findViewById(R.id.ssh_hostkey_summary),
            root.findViewById(R.id.ssh_hostkey_body), root.findViewById(R.id.ssh_hostkey_arrow)
        )
        activity.setupSpoiler(
            root.findViewById(R.id.ssh_keypass_header), root.findViewById(R.id.ssh_keypass_summary),
            root.findViewById(R.id.ssh_keypass_body), root.findViewById(R.id.ssh_keypass_arrow)
        )
        val auth = root.findViewById<Spinner>(R.id.edit_ssh_auth)
        auth.adapter = AppTheme.spinnerAdapter(activity, activity.sshAuthItems())
        auth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateSshAuthUi()
                if (position != selSshAuth) {
                    selSshAuth = position
                    activity.markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.findViewById<View>(R.id.ssh_port_default).setOnClickListener {
            sshPort.setText(activity.getString(R.string.port_ssh_default))
        }
        root.findViewById<View>(R.id.ssh_key_pick).setOnClickListener { keySection.show(false) }
        root.findViewById<View>(R.id.ssh_hostkey_reset).setOnClickListener { activity.confirmResetHostKey() }
        val port = root.findViewById<EditText>(R.id.edit_ssh_port)
        port.addTextChangedListener(activity.simpleWatcher { activity.updateHostKeyUi() })
        val kp = root.findViewById<EditText>(R.id.edit_ssh_keypass)
        kp.addTextChangedListener(activity.simpleWatcher { updatePassPhraseSummaries() })
        InfoTipUi.attach(activity, ProfileTips.SSH)
        fillSsh()
        for (f in listOf(
            port, root.findViewById<EditText>(R.id.edit_ssh_user), kp,
            root.findViewById<EditText>(R.id.edit_ssh_pass)
        )) f.addTextChangedListener(activity.simpleWatcher { activity.markDirty() })
    }

    internal fun EditProfileBlocks.bindRsyncAuth(root: View) {
        val auth = root.findViewById<Spinner>(R.id.edit_rsync_auth)
        auth.adapter = AppTheme.spinnerAdapter(
            activity, listOf(activity.getString(R.string.common_login), activity.getString(R.string.edit_auth_anon))
        )
        auth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateRsyncAuthUi()
                if (position != selRsyncAuth) {
                    selRsyncAuth = position
                    activity.markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.findViewById<View>(R.id.rsync_port_default).setOnClickListener {
            rsyncPort.setText(activity.getString(R.string.port_rsync_default))
        }
        InfoTipUi.attach(activity, ProfileTips.RSYNC)
        fillRsyncAuth()
        for (f in listOf(
            root.findViewById<EditText>(R.id.edit_port), root.findViewById<EditText>(R.id.edit_rsync_user),
            root.findViewById<EditText>(R.id.edit_rsync_pass)
        )) f.addTextChangedListener(activity.simpleWatcher { activity.markDirty() })
    }

    internal fun EditProfileBlocks.bindRssh(root: View) {
        val login = root.findViewById<CheckBox>(R.id.rsync_browse_login)
        val browseAuth = root.findViewById<CheckBox>(R.id.rsync_browse_auth)
        login.setOnCheckedChangeListener { _, checked ->
            slot.rsyncSshUseBrowseLogin = checked
            if (activity.initialized && !activity.loading) {
                activity.updateExtraUi()
                activity.markDirty()
            }
        }
        browseAuth.setOnCheckedChangeListener { _, checked ->
            slot.rsyncSshUseBrowseAuth = checked
            if (activity.initialized && !activity.loading) {
                activity.updateExtraUi()
                activity.markDirty()
            }
        }
        activity.setupSpoiler(
            root.findViewById(R.id.rssh_hostkey_header), root.findViewById(R.id.rssh_hostkey_summary),
            root.findViewById(R.id.rssh_hostkey_body), root.findViewById(R.id.rssh_hostkey_arrow)
        )
        activity.setupSpoiler(
            root.findViewById(R.id.rssh_keypass_header), root.findViewById(R.id.rssh_keypass_summary),
            root.findViewById(R.id.rssh_keypass_body), root.findViewById(R.id.rssh_keypass_arrow)
        )
        val auth = root.findViewById<Spinner>(R.id.edit_rssh_auth)
        auth.adapter = AppTheme.spinnerAdapter(activity, activity.sshAuthItems())
        auth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateRsshAuthUi()
                if (position != selRsshAuth) {
                    selRsshAuth = position
                    activity.markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.findViewById<View>(R.id.rssh_port_default).setOnClickListener {
            rsshPort.setText(activity.getString(R.string.port_ssh_default))
        }
        root.findViewById<View>(R.id.rssh_key_pick).setOnClickListener { keySection.show(true) }
        root.findViewById<View>(R.id.rssh_hostkey_reset).setOnClickListener { activity.confirmResetRsshHostKey() }
        val port = root.findViewById<EditText>(R.id.edit_rssh_port)
        port.addTextChangedListener(activity.simpleWatcher { activity.updateRsshHostKeyUi() })
        val kp = root.findViewById<EditText>(R.id.edit_rssh_keypass)
        kp.addTextChangedListener(activity.simpleWatcher { updatePassPhraseSummaries() })
        InfoTipUi.attach(activity, ProfileTips.RSSH)
        fillRssh()
        for (f in listOf(
            port, root.findViewById<EditText>(R.id.edit_rssh_user), kp,
            root.findViewById<EditText>(R.id.edit_rssh_pass)
        )) f.addTextChangedListener(activity.simpleWatcher { activity.markDirty() })
    }

    internal fun EditProfileBlocks.bindAdvanced(root: View) {
        activity.setupSpoiler(
            root.findViewById(R.id.advanced_header), null,
            root.findViewById(R.id.advanced_body), root.findViewById(R.id.advanced_arrow)
        )
        fillAdvanced()
        for (f in listOf(
            root.findViewById<EditText>(R.id.edit_ssh_root), root.findViewById<EditText>(R.id.edit_rssh_root),
            root.findViewById<EditText>(R.id.edit_rsync_remote_path), root.findViewById<EditText>(R.id.edit_trash_dir)
        )) f.addTextChangedListener(activity.simpleWatcher { activity.markDirty() })
    }

    internal fun EditProfileBlocks.num(v: Int): String = String.format(Locale.ROOT, "%d", v)
