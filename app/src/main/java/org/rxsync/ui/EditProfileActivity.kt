package org.rxsync.ui

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot
import org.rxsync.data.ProfileStore
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshAuth
import org.rxsync.data.SshConfig
import org.rxsync.data.SshKey
import org.rxsync.data.SshKeyException
import org.rxsync.data.SshKeys
import org.rxsync.data.SshPaths
import org.rxsync.data.Schedule
import org.rxsync.data.SshKnownHosts
import org.rxsync.net.Ssh
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.ScheduleAlarm

class EditProfileActivity : ThemedActivity() {

    private lateinit var profile: Profile
    private lateinit var direction: Spinner
    private lateinit var netLan: RadioButton
    private lateinit var netInternet: RadioButton
    private lateinit var name: EditText
    private lateinit var host: EditText
    private lateinit var access: Spinner
    private lateinit var ftpPort: EditText
    private lateinit var ftpUser: EditText
    private lateinit var ftpPass: EditText
    private lateinit var source: EditText
    private lateinit var destination: EditText
    private lateinit var rsyncPort: EditText
    private lateinit var rsyncUser: EditText
    private lateinit var rsyncPass: EditText
    private lateinit var rsyncAuth: Spinner
    private lateinit var blockRsyncPass: View
    private lateinit var rsyncAnonNote: View
    private lateinit var optionsView: EditText
    private lateinit var labelSource: TextView
    private lateinit var labelDest: TextView

    private lateinit var blockWhere: View
    private lateinit var blockHost: View
    private lateinit var blockAccess: View
    private lateinit var blockFtpAuth: View
    private lateinit var blockRsyncAuth: View
    private lateinit var blockSsh: View
    private lateinit var blockSshKey: View
    private lateinit var blockSshPass: View

    private lateinit var sshPort: EditText
    private lateinit var sshUser: EditText
    private lateinit var sshAuth: Spinner
    private lateinit var sshKeyView: TextView
    private lateinit var sshKeyPass: EditText
    private lateinit var sshKeyPassHeader: View
    private lateinit var sshKeyPassSummary: TextView
    private lateinit var sshKeyPassArrow: TextView
    private lateinit var sshKeyPassBody: View
    private lateinit var sshPass: EditText
    private lateinit var sshHostKeyState: TextView
    private lateinit var sshHostKeyReset: View

    // Протокол синхронизации, SSH для rsync и спойлер настроек для опытных.
    private lateinit var protocol: Spinner
    private lateinit var blockProtocol: View
    private lateinit var blockRsyncSsh: View
    private lateinit var blockRsshLogin: View
    private lateinit var blockRsshAuth: View
    private lateinit var blockRsshKey: View
    private lateinit var blockRsshPass: View
    private lateinit var rsyncBrowseLogin: CheckBox
    private lateinit var rsyncBrowseAuth: CheckBox
    private lateinit var ftpCertSpoiler: View
    private lateinit var ftpCertHeader: View
    private lateinit var ftpCertSummary: TextView
    private lateinit var ftpCertArrow: TextView
    private lateinit var ftpCertBody: View
    private lateinit var ftpCertState: TextView
    private lateinit var ftpCertReset: View
    private lateinit var accessFtpNote: View
    private lateinit var sshHostKeyHeader: View
    private lateinit var sshHostKeySummary: TextView
    private lateinit var sshHostKeyArrow: TextView
    private lateinit var sshHostKeyBody: View
    private lateinit var rsshHostKeySpoiler: View
    private lateinit var rsshHostKeyHeader: View
    private lateinit var rsshHostKeySummary: TextView
    private lateinit var rsshHostKeyArrow: TextView
    private lateinit var rsshHostKeyBody: View
    private lateinit var blockAdvanced: View
    private lateinit var advancedHeader: View
    private lateinit var advancedArrow: TextView
    private lateinit var advancedBody: View
    private lateinit var sshPassNote: View
    private lateinit var rsshPassNote: View
    private lateinit var rsshPort: EditText
    private lateinit var rsshUser: EditText
    private lateinit var rsshAuth: Spinner
    private lateinit var rsshKeyView: TextView
    private lateinit var rsshKeyPass: EditText
    private lateinit var rsshKeyPassHeader: View
    private lateinit var rsshKeyPassSummary: TextView
    private lateinit var rsshKeyPassArrow: TextView
    private lateinit var rsshKeyPassBody: View
    private lateinit var rsshPass: EditText
    private lateinit var rsshHostKeyState: TextView
    private lateinit var rsshHostKeyReset: View
    private lateinit var sshRootEdit: EditText
    private lateinit var rsshRootEdit: EditText
    private lateinit var labelSshRoot: View
    private lateinit var sshRootNote: View
    private lateinit var labelRsshRoot: View
    private lateinit var rsshRootNote: View
    private lateinit var labelRemoteRsync: View
    private lateinit var rsyncRemotePath: EditText
    private lateinit var rsyncPathPreview: View

    // Синхронизация по расписанию: участие вообще, общее расписание или своё.
    private lateinit var schedEnabledCheck: CheckBox
    private lateinit var schedModeGroup: View
    private lateinit var schedModeGlobal: RadioButton
    private lateinit var schedModeOwn: RadioButton
    private lateinit var schedNote: TextView
    private lateinit var schedOwnBlock: View
    private lateinit var schedRowsBox: LinearLayout
    private lateinit var schedAfterLeader: CheckBox
    private lateinit var linkNamePrefix: TextView
    private lateinit var createLinked: View
    private lateinit var blockEncrypt: View
    private lateinit var encryptCheck: CheckBox
    private lateinit var encPass: EditText
    private lateinit var labelEncPass: View
    private lateinit var deletePlain: CheckBox
    private lateinit var transitLeaderNote: View
    private var schedRows: MutableList<Schedule.Row> = ArrayList()

    /** Выбранный ключ SSH для rsync через SSH. */
    private var selectedRsshKeyId: String = ""
    /** Куда вернуть результат импорта/создания ключа: false — обзор, true — rsync. */
    private var keyTargetRsync = false

    /** Выбранный ключ SSH (id из SshKeys); переносится в профиль при сохранении. */
    private var selectedSshKeyId: String = ""
    private lateinit var searchNet: View

    /** Порты, запомненные для каждого протокола: 0 — FTP, 1 — FTPS. */
    private var plainPort: Int = 21
    private var securePort: Int = 21
    private var currentAccess: Int = 1

    /** Снимок формы при открытии и после сохранения — для проверки изменений. */
    private var savedSnapshot: String = ""
    private var initialized = false

    /** Какую папку пользователь хотел открыть, когда запрашивалось разрешение на память. */
    private var pendingBrowseSource: Boolean? = null

    /** Ключ текущего слота (направление/сеть) и настройки всех слотов в пределах сессии правки. */
    private var curKey: String = ""
    private val sessionSlots = LinkedHashMap<String, ProfileSlot>()
    private val touchedSlots = HashSet<String>()
    private val existingKeys = HashSet<String>()
    private var baseSlot: ProfileSlot = ProfileSlot()
    private var currentFtpFingerprint: String = ""
    /** Идёт загрузка полей из слота — слушатели переключателей в это время молчат. */
    private var loading = false

    /** Профиль связан с ведущим (транзитная синхронизация). */
    private fun isFollower(): Boolean = profile.linkLeaderId.isNotEmpty()

    /** Позиция направления в спиннере: у связанного только «на сервер» и «только на устройстве». */
    private fun dirPos(dir: String): Int = if (isFollower()) {
        if (dir == Direction.LOCAL) 1 else 0
    } else when (dir) {
        Direction.FROM_SERVER -> 1
        Direction.LOCAL -> 2
        else -> 0
    }

    private fun dirAt(pos: Int): String = if (isFollower()) {
        if (pos == 1) Direction.LOCAL else Direction.TO_SERVER
    } else when (pos) {
        1 -> Direction.FROM_SERVER
        2 -> Direction.LOCAL
        else -> Direction.TO_SERVER
    }

    /** Выбранное направление с учётом того, что у связанного профиля пунктов меньше. */
    private fun selectedDir(): String = dirAt(direction.selectedItemPosition)

    /** Текущее назначение ведущего — источник связанного профиля. */
    private fun leaderDestination(): String = Links.leaderOf(profile)?.destination?.trim().orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit_profile)
        ProfileStore.init(this)

        val id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        profile = ProfileStore.get(id) ?: run { finish(); return }
        if (!profile.optionsSet) profile.options = Profile.DEFAULT_OPTIONS

        direction = findViewById(R.id.edit_direction)
        netLan = findViewById(R.id.net_lan)
        netInternet = findViewById(R.id.net_internet)
        name = findViewById(R.id.edit_name)
        host = findViewById(R.id.edit_host)
        searchNet = findViewById(R.id.search_net)
        access = findViewById(R.id.edit_access)
        ftpPort = findViewById(R.id.edit_ftp_port)
        ftpUser = findViewById(R.id.edit_ftp_user)
        ftpPass = findViewById(R.id.edit_ftp_pass)
        source = findViewById(R.id.edit_source)
        destination = findViewById(R.id.edit_destination)
        rsyncPort = findViewById(R.id.edit_port)
        rsyncUser = findViewById(R.id.edit_rsync_user)
        rsyncPass = findViewById(R.id.edit_rsync_pass)
        rsyncAuth = findViewById(R.id.edit_rsync_auth)
        blockRsyncPass = findViewById(R.id.block_rsync_pass)
        rsyncAnonNote = findViewById(R.id.rsync_anon_note)
        optionsView = findViewById(R.id.edit_options)
        labelSource = findViewById(R.id.label_source)
        labelDest = findViewById(R.id.label_dest)

        blockWhere = findViewById(R.id.block_where)
        blockHost = findViewById(R.id.block_host)
        blockAccess = findViewById(R.id.block_access)
        blockFtpAuth = findViewById(R.id.block_ftp_auth)
        blockRsyncAuth = findViewById(R.id.block_rsync_auth)
        blockProtocol = findViewById(R.id.block_protocol)
        blockSsh = findViewById(R.id.block_ssh)
        blockSshKey = findViewById(R.id.block_ssh_key)
        blockSshPass = findViewById(R.id.block_ssh_pass)
        sshPort = findViewById(R.id.edit_ssh_port)
        sshUser = findViewById(R.id.edit_ssh_user)
        sshAuth = findViewById(R.id.edit_ssh_auth)
        sshKeyView = findViewById(R.id.ssh_key_view)
        sshKeyPass = findViewById(R.id.edit_ssh_keypass)
        sshKeyPassHeader = findViewById(R.id.ssh_keypass_header)
        sshKeyPassSummary = findViewById(R.id.ssh_keypass_summary)
        sshKeyPassArrow = findViewById(R.id.ssh_keypass_arrow)
        sshKeyPassBody = findViewById(R.id.ssh_keypass_body)
        sshPass = findViewById(R.id.edit_ssh_pass)
        ftpCertSpoiler = findViewById(R.id.ftp_cert_spoiler)
        ftpCertHeader = findViewById(R.id.ftp_cert_header)
        ftpCertSummary = findViewById(R.id.ftp_cert_summary)
        ftpCertArrow = findViewById(R.id.ftp_cert_arrow)
        ftpCertBody = findViewById(R.id.ftp_cert_body)
        ftpCertState = findViewById(R.id.ftp_cert_state)
        ftpCertReset = findViewById(R.id.ftp_cert_reset)
        accessFtpNote = findViewById(R.id.access_ftp_note)
        sshHostKeyState = findViewById(R.id.ssh_hostkey_state)
        sshHostKeyReset = findViewById(R.id.ssh_hostkey_reset)
        sshHostKeyHeader = findViewById(R.id.ssh_hostkey_header)
        sshHostKeySummary = findViewById(R.id.ssh_hostkey_summary)
        sshHostKeyArrow = findViewById(R.id.ssh_hostkey_arrow)
        sshHostKeyBody = findViewById(R.id.ssh_hostkey_body)

        protocol = findViewById(R.id.edit_protocol)
        blockRsyncSsh = findViewById(R.id.block_rsync_ssh)
        blockRsshLogin = findViewById(R.id.block_rssh_login)
        blockRsshAuth = findViewById(R.id.block_rssh_auth)
        blockRsshKey = findViewById(R.id.block_rssh_key)
        blockRsshPass = findViewById(R.id.block_rssh_pass)
        rsyncBrowseLogin = findViewById(R.id.rsync_browse_login)
        rsyncBrowseAuth = findViewById(R.id.rsync_browse_auth)
        sshPassNote = findViewById(R.id.ssh_pass_note)
        rsshPassNote = findViewById(R.id.rssh_pass_note)
        rsshPort = findViewById(R.id.edit_rssh_port)
        rsshUser = findViewById(R.id.edit_rssh_user)
        rsshAuth = findViewById(R.id.edit_rssh_auth)
        rsshKeyView = findViewById(R.id.rssh_key_view)
        rsshKeyPass = findViewById(R.id.edit_rssh_keypass)
        rsshKeyPassHeader = findViewById(R.id.rssh_keypass_header)
        rsshKeyPassSummary = findViewById(R.id.rssh_keypass_summary)
        rsshKeyPassArrow = findViewById(R.id.rssh_keypass_arrow)
        rsshKeyPassBody = findViewById(R.id.rssh_keypass_body)
        rsshPass = findViewById(R.id.edit_rssh_pass)
        rsshHostKeyState = findViewById(R.id.rssh_hostkey_state)
        rsshHostKeyReset = findViewById(R.id.rssh_hostkey_reset)
        rsshHostKeySpoiler = findViewById(R.id.rssh_hostkey_spoiler)
        rsshHostKeyHeader = findViewById(R.id.rssh_hostkey_header)
        rsshHostKeySummary = findViewById(R.id.rssh_hostkey_summary)
        rsshHostKeyArrow = findViewById(R.id.rssh_hostkey_arrow)
        rsshHostKeyBody = findViewById(R.id.rssh_hostkey_body)
        sshRootEdit = findViewById(R.id.edit_ssh_root)
        rsshRootEdit = findViewById(R.id.edit_rssh_root)
        labelSshRoot = findViewById(R.id.label_ssh_root)
        sshRootNote = findViewById(R.id.ssh_root_note)
        labelRsshRoot = findViewById(R.id.label_rssh_root)
        rsshRootNote = findViewById(R.id.rssh_root_note)
        labelRemoteRsync = findViewById(R.id.label_remote_rsync)
        rsyncRemotePath = findViewById(R.id.edit_rsync_remote_path)
        rsyncPathPreview = findViewById(R.id.rsync_path_preview)
        blockAdvanced = findViewById(R.id.block_advanced)
        advancedHeader = findViewById(R.id.advanced_header)
        advancedArrow = findViewById(R.id.advanced_arrow)
        advancedBody = findViewById(R.id.advanced_body)
        schedEnabledCheck = findViewById(R.id.sched_enabled)
        schedModeGroup = findViewById(R.id.sched_mode_group)
        schedModeGlobal = findViewById(R.id.sched_mode_global)
        schedModeOwn = findViewById(R.id.sched_mode_own)
        schedNote = findViewById(R.id.sched_note)
        schedOwnBlock = findViewById(R.id.sched_own_block)
        schedRowsBox = findViewById(R.id.sched_rows)
        schedAfterLeader = findViewById(R.id.sched_after_leader)
        linkNamePrefix = findViewById(R.id.link_name_prefix)
        createLinked = findViewById(R.id.create_linked)
        blockEncrypt = findViewById(R.id.block_encrypt)
        encryptCheck = findViewById(R.id.encrypt_check)
        encPass = findViewById(R.id.edit_enc_pass)
        labelEncPass = findViewById(R.id.label_enc_pass)
        deletePlain = findViewById(R.id.delete_plain)
        transitLeaderNote = findViewById(R.id.transit_leader_note)
        SshKeys.init(this)

        direction.adapter = AppTheme.spinnerAdapter(
            this,
            if (isFollower()) listOf("С устройства на сервер", "Только на устройстве")
            else listOf("С устройства на сервер", "С сервера на устройство", "Только на устройстве")
        )
        access.adapter = AppTheme.spinnerAdapter(this, listOf("FTP", "FTPS", "SFTP"))
        sshAuth.adapter = AppTheme.spinnerAdapter(this, listOf("Ключ", "Пароль"))
        rsshAuth.adapter = AppTheme.spinnerAdapter(this, listOf("Ключ", "Пароль"))
        rsyncAuth.adapter = AppTheme.spinnerAdapter(this, listOf("Логин", "Анонимный вход"))
        protocol.adapter = AppTheme.spinnerAdapter(this, listOf("Rsync (демон)", "Rsync (SSH)"))

        // Слоты настроек: текущий экран — в верхних полях профиля, остальные — в profile.slots.
        loading = true
        curKey = Profile.slotKey(profile.direction, profile.network)
        val startSlot = ProfileSlot.fromProfile(profile)
        sessionSlots[curKey] = startSlot
        for ((k, v) in profile.slots) if (k != curKey) sessionSlots[k] = v
        existingKeys.clear()
        existingKeys.addAll(profile.slots.keys)
        existingKeys.add(curKey)
        touchedSlots.clear()
        baseSlot = startSlot
        currentFtpFingerprint = startSlot.ftpFingerprint

        name.setText(profile.name)
        direction.setSelection(dirPos(profile.direction))
        if (profile.network == Network.INTERNET) netInternet.isChecked = true else netLan.isChecked = true
        applySlot(startSlot)
        optionsView.setText(profile.options.joinToString(" "))
        // Своё расписание — из профиля; «Как в общих настройках» — начинаем с общего времени,
        // чтобы при переключении на «Своё расписание» время не пришлось вводить заново.
        schedRows = Schedule.parse(
            if (profile.schedOwn) profile.schedRows
            else Schedule.format(listOf(ScheduleAlarm.generalRow(this)))
        )
        if (profile.schedOwn) schedModeOwn.isChecked = true else schedModeGlobal.isChecked = true
        schedEnabledCheck.isChecked = profile.schedEnabled
        schedAfterLeader.isChecked = profile.runAfterLeader
        schedAfterLeader.visibility = if (isFollower()) View.VISIBLE else View.GONE
        encryptCheck.isChecked = profile.encrypt
        deletePlain.isChecked = profile.deletePlain
        encPass.setText(if (Secrets.hasEncPassword(this, profile.id)) PASS_MASK else "")

        setupSpoiler(ftpCertHeader, ftpCertSummary, ftpCertBody, ftpCertArrow)
        setupSpoiler(sshHostKeyHeader, sshHostKeySummary, sshHostKeyBody, sshHostKeyArrow)
        setupSpoiler(rsshHostKeyHeader, rsshHostKeySummary, rsshHostKeyBody, rsshHostKeyArrow)
        setupSpoiler(sshKeyPassHeader, sshKeyPassSummary, sshKeyPassBody, sshKeyPassArrow)
        setupSpoiler(rsshKeyPassHeader, rsshKeyPassSummary, rsshKeyPassBody, rsshKeyPassArrow)
        setupSpoiler(advancedHeader, null, advancedBody, advancedArrow)
        InfoTipUi.attach(this, ProfileTips.ALL)
        sshKeyPass.addTextChangedListener(simpleWatcher { updatePassPhraseSummaries() })
        rsshKeyPass.addTextChangedListener(simpleWatcher { updatePassPhraseSummaries() })

        access.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != currentAccess) {
                    // Сохраняем введённый порт за тем протоколом, который был выбран, и подставляем порт нового.
                    val typed = ftpPort.text.toString().trim().toIntOrNull() ?: 21
                    if (currentAccess == 0) plainPort = typed
                    if (currentAccess == 1) securePort = typed
                    currentAccess = position
                    if (position == 0) ftpPort.setText(plainPort.toString())
                    if (position == 1) ftpPort.setText(securePort.toString())
                }
                updateAccessUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        sshAuth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateSshAuthUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        rsyncAuth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateRsyncAuthUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        protocol.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (initialized && !loading) updateExtraUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        rsshAuth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateRsshAuthUi()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        rsyncBrowseLogin.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) updateExtraUi()
        }
        rsyncBrowseAuth.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) updateExtraUi()
        }
        schedEnabledCheck.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) updateScheduleUi()
        }
        schedAfterLeader.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) updateScheduleUi()
        }
        createLinked.setOnClickListener { createLinkedProfile() }
        encryptCheck.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) updateEncryptUi()
        }
        deletePlain.setOnCheckedChangeListener { _, checked ->
            if (!initialized || loading) return@setOnCheckedChangeListener
            if (checked) confirmDeletePlain() else updateEncryptUi()
        }
        findViewById<RadioGroup>(R.id.sched_mode_group).setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) updateScheduleUi()
        }
        findViewById<View>(R.id.sched_add).setOnClickListener {
            schedRows.add(Schedule.Row())
            updateScheduleUi()
        }

        direction.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (loading) return
                if (initialized) switchSlot()
                applyDirection(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        findViewById<RadioGroup>(R.id.edit_network_group).setOnCheckedChangeListener { _, _ ->
            if (!initialized || loading) return@setOnCheckedChangeListener
            switchSlot()
            updateSearchNet()
            updateAccessLabels()
            updatePassNotes()
        }
        findViewById<Button>(R.id.rssh_port_default).setOnClickListener {
            rsshPort.setText("22")
        }
        findViewById<View>(R.id.rssh_key_pick).setOnClickListener { showSshKeyDialog(true) }
        rsshHostKeyReset.setOnClickListener { confirmResetRsshHostKey() }
        host.addTextChangedListener(simpleWatcher { updateRsshHostKeyUi() })
        rsshPort.addTextChangedListener(simpleWatcher { updateRsshHostKeyUi() })
        applyDirection(direction.selectedItemPosition)
        updateRsyncAuthUi()

        findViewById<View>(R.id.header_save).setOnClickListener { save() }
        findViewById<View>(R.id.header_close).setOnClickListener { closeWithCheck() }
        findViewById<View>(R.id.header_menu).setOnClickListener { showMenu() }
        findViewById<View>(R.id.search_net).setOnClickListener {
            NetSearchDialog.show(this) { foundHost ->
                host.setText(foundHost)
            }
        }
        findViewById<View>(R.id.browse_source).setOnClickListener { openBrowser(isSource = true) }
        findViewById<View>(R.id.browse_dest).setOnClickListener { openBrowser(isSource = false) }
        findViewById<View>(R.id.browse_options).setOnClickListener { editOptions() }
        optionsView.setOnClickListener { editOptions() }
        findViewById<Button>(R.id.ftp_port_default).setOnClickListener {
            val def = 21
            if (currentAccess == 0) plainPort = def else securePort = def
            ftpPort.setText(def.toString())
        }
        findViewById<Button>(R.id.rsync_port_default).setOnClickListener {
            rsyncPort.setText("873")
        }
        findViewById<Button>(R.id.ssh_port_default).setOnClickListener {
            sshPort.setText("22")
        }
        findViewById<View>(R.id.ssh_key_pick).setOnClickListener { showSshKeyDialog(false) }
        sshHostKeyReset.setOnClickListener { confirmResetHostKey() }
        ftpCertReset.setOnClickListener { confirmResetFtpCert() }
        host.addTextChangedListener(simpleWatcher { updateHostKeyUi() })
        host.addTextChangedListener(simpleWatcher { updateFtpCertUi() })
        sshPort.addTextChangedListener(simpleWatcher { updateHostKeyUi() })
        ftpPort.addTextChangedListener(simpleWatcher { updateFtpCertUi() })

        loading = false
        applyDirection(direction.selectedItemPosition)
        updateAccessLabels()
        updateExtraUi()
        updateHostKeyUi()
        updateRsshHostKeyUi()
        updateFtpCertUi()
        updatePassPhraseSummaries()
        updateScheduleUi()
        savedSnapshot = snapshot()
        initialized = true
    }

    private fun simpleWatcher(onChange: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            onChange()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshTrustUi()
    }

    /**
     * Диалоги обзора папок и подтверждения ключа сервера закрываются в этой же активности,
     * поэтому onResume не вызывается. При возврате фокуса окну перечитываем доверие:
     * иначе после подтверждения host key или сертификата FTPS строка остаётся «ещё не проверялся».
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && initialized) refreshTrustUi()
    }

    private fun refreshTrustUi() {
        if (::sshHostKeyState.isInitialized) {
            updateHostKeyUi()
            updateRsshHostKeyUi()
        }
        if (::ftpCertState.isInitialized) updateFtpCertUi()
    }

    /** Спойлер: нажатие на заголовок (и на строку-сводку) раскрывает или прячет содержимое. */
    private fun setupSpoiler(header: View, summary: View?, body: View, arrow: TextView) {
        val toggle = View.OnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            arrow.text = if (open) "▾" else "▸"
        }
        header.setOnClickListener(toggle)
        summary?.setOnClickListener(toggle)
    }

    /** Пометки «(рекомендуется)» в списках типа доступа и протокола — для «Интернета». */
    private fun updateAccessLabels() {
        val internet = netInternet.isChecked
        val accPos = if (::access.isInitialized) access.selectedItemPosition.coerceAtLeast(0) else 0
        val protoPos = if (::protocol.isInitialized) protocol.selectedItemPosition.coerceAtLeast(0) else 0
        val sshPos = if (::sshAuth.isInitialized) sshAuth.selectedItemPosition.coerceAtLeast(0) else 0
        val rsshPos = if (::rsshAuth.isInitialized) rsshAuth.selectedItemPosition.coerceAtLeast(0) else 0
        val prevLoading = loading
        loading = true
        access.adapter = AppTheme.spinnerAdapter(
            this,
            if (internet) listOf("FTP", "FTPS", "SFTP (рекомендуется)") else listOf("FTP", "FTPS", "SFTP")
        )
        protocol.adapter = AppTheme.spinnerAdapter(
            this,
            if (internet) listOf("Rsync (демон)", "Rsync (SSH) (рекомендуется)") else listOf("Rsync (демон)", "Rsync (SSH)")
        )
        val authItems = if (internet) listOf("Ключ (рекомендуется)", "Пароль") else listOf("Ключ", "Пароль")
        sshAuth.adapter = AppTheme.spinnerAdapter(this, authItems)
        rsshAuth.adapter = AppTheme.spinnerAdapter(this, authItems)
        access.setSelection(accPos)
        protocol.setSelection(protoPos)
        sshAuth.setSelection(sshPos)
        rsshAuth.setSelection(rsshPos)
        loading = prevLoading
        updateRsyncAuthUi()
        updateSshAuthUi()
        updateRsshAuthUi()
    }

    /** Строка-сводка спойлера «Парольная фраза ключа». */
    private fun passPhraseSummary(t: CharSequence?): String {
        val v = t?.toString() ?: ""
        return when {
            v.isEmpty() -> "не задана"
            v == PASS_MASK -> "сохранена — не меняй поле, чтобы оставить прежнюю"
            else -> "задана — сохранится вместе с профилем"
        }
    }

    private fun updatePassPhraseSummaries() {
        if (!::sshKeyPassSummary.isInitialized) return
        sshKeyPassSummary.text = Tr.t(passPhraseSummary(sshKeyPass.text))
        rsshKeyPassSummary.text = Tr.t(passPhraseSummary(rsshKeyPass.text))
    }

    /** SFTP-поля видны только для SFTP и только в сетевых направлениях; FTP-поля — для FTP/FTPS. */
    private fun updateAccessUi() {
        if (loading) return
        updateExtraUi()
    }

    /** Видимость полей в зависимости от направления, типа доступа, протокола и галочек SSH для rsync. */
    private fun updateExtraUi() {
        if (loading) return
        val serverVisible = selectedDir() != Direction.LOCAL
        val sftp = currentAccess == 2
        val sshRsync = protocol.selectedItemPosition == 1
        val useBrowseLogin = sftp && rsyncBrowseLogin.isChecked
        val useBrowseAuth = sftp && rsyncBrowseAuth.isChecked
        val sameConn = useBrowseLogin && useBrowseAuth

        blockFtpAuth.visibility = if (serverVisible && !sftp) View.VISIBLE else View.GONE
        // Спойлер сертификата — только для FTPS; предупреждение о незашифрованном FTP — для FTP.
        ftpCertSpoiler.visibility = if (serverVisible && !sftp && currentAccess == 1) View.VISIBLE else View.GONE
        accessFtpNote.visibility = if (serverVisible && !sftp && currentAccess == 0) View.VISIBLE else View.GONE
        updateFtpCertUi()
        blockSsh.visibility = if (serverVisible && sftp) View.VISIBLE else View.GONE
        blockProtocol.visibility = if (serverVisible) View.VISIBLE else View.GONE
        blockRsyncAuth.visibility = if (serverVisible && !sshRsync) View.VISIBLE else View.GONE
        blockRsyncSsh.visibility = if (serverVisible && sshRsync) View.VISIBLE else View.GONE

        // Галочки «взять из SFTP-обзора» имеют смысл, только когда обзор идёт по SFTP.
        rsyncBrowseLogin.visibility = if (sftp) View.VISIBLE else View.GONE
        rsyncBrowseAuth.visibility = if (sftp) View.VISIBLE else View.GONE

        blockRsshLogin.visibility = if (!useBrowseLogin) View.VISIBLE else View.GONE
        blockRsshAuth.visibility = if (!useBrowseAuth) View.VISIBLE else View.GONE
        rsshHostKeySpoiler.visibility = if (!useBrowseLogin) View.VISIBLE else View.GONE

        // Спойлер опытных настроек: корни путей и путь к rsync.
        val advancedVisible = serverVisible && (sftp || sshRsync)
        blockAdvanced.visibility = if (advancedVisible) View.VISIBLE else View.GONE

        val rootVisible = serverVisible && sftp
        labelSshRoot.visibility = if (rootVisible) View.VISIBLE else View.GONE
        sshRootEdit.visibility = if (rootVisible) View.VISIBLE else View.GONE
        sshRootNote.visibility = if (rootVisible) View.VISIBLE else View.GONE

        val rsshRootVisible = serverVisible && sshRsync && !sameConn
        labelRsshRoot.visibility = if (rsshRootVisible) View.VISIBLE else View.GONE
        rsshRootEdit.visibility = if (rsshRootVisible) View.VISIBLE else View.GONE
        rsshRootNote.visibility = if (rsshRootVisible) View.VISIBLE else View.GONE

        val remoteVisible = serverVisible && sshRsync
        labelRemoteRsync.visibility = if (remoteVisible) View.VISIBLE else View.GONE
        rsyncRemotePath.visibility = if (remoteVisible) View.VISIBLE else View.GONE
        rsyncPathPreview.visibility = if (remoteVisible) View.VISIBLE else View.GONE

        updateSshAuthUi()
        updateRsshAuthUi()
        updatePassNotes()
    }

    /** Блок «Синхронизация по расписанию»: выбор общего расписания или своего, строки своего. */
    private fun updateScheduleUi() {
        if (!::schedOwnBlock.isInitialized) return
        schedAfterLeader.visibility = if (isFollower()) View.VISIBLE else View.GONE
        val enabled = schedEnabledCheck.isChecked
        schedModeGroup.visibility = if (enabled) View.VISIBLE else View.GONE
        val own = schedModeOwn.isChecked
        schedOwnBlock.visibility = if (enabled && own) View.VISIBLE else View.GONE
        if (isFollower() && !enabled) {
            val after = schedAfterLeader.isChecked
            schedNote.text = Tr.t(if (after) {
                "Связанный профиль запускается сам после успешного выполнения ведущего. " +
                    "По своему расписанию он не запускается."
            } else {
                "Связанный профиль не запускается ни после ведущего, ни по расписанию — только вручную " +
                    "кнопкой ▶ на его карточке."
            })
            return
        }
        schedNote.text = Tr.t(when {
            !enabled -> "Профиль не запускается по расписанию — его можно запускать только вручную " +
                "или батчем. Отметить можно здесь или в общих настройках — тогда профиль " +
                "будет запускаться по общему времени."
            own -> "Своё расписание действует только для этого профиля, в том числе когда общее " +
                "расписание выключено. Запускаются активные и настроенные профили."
            !AppSettings.scheduleEnabled(this) ->
                "Расписание в общих настройках выключено — профиль по расписанию запускаться не будет. " +
                    "Включить его можно в «Настройках» приложения."
            else -> "Профиль запускается по общему расписанию: " +
                Schedule.describeRow(ScheduleAlarm.generalRow(this)) +
                ". Изменить его можно в «Настройках» приложения."
        })
        if (enabled && own) {
            ScheduleEditorUi.build(this, schedRowsBox, schedRows) { updateScheduleUi() }
        } else {
            schedRowsBox.removeAllViews()
        }
    }

    /** Напоминание под полем пароля SSH: в интернете ключ безопаснее. */
    private fun updatePassNotes() {
        val internet = netInternet.isChecked
        val sftp = currentAccess == 2
        sshPassNote.visibility = if (internet && sftp && sshAuth.selectedItemPosition == 1) View.VISIBLE else View.GONE
        val rsshPassUsed = rsshAuth.selectedItemPosition == 1 && !(sftp && rsyncBrowseAuth.isChecked)
        rsshPassNote.visibility = if (internet && rsshPassUsed) View.VISIBLE else View.GONE
    }

    private fun updateRsshAuthUi() {
        val byKey = rsshAuth.selectedItemPosition == 0
        blockRsshKey.visibility = if (byKey) View.VISIBLE else View.GONE
        blockRsshPass.visibility = if (byKey) View.GONE else View.VISIBLE
        updatePassNotes()
    }

    private fun updateRsshKeyLabel() {
        val key = if (selectedRsshKeyId.isEmpty()) null else SshKeys.get(this, selectedRsshKeyId)
        rsshKeyView.text = Tr.t(when {
            key != null -> key.name + " (" + key.type + ")"
            selectedRsshKeyId.isNotEmpty() -> "Ключ не найден — выбери другой"
            else -> "Ключ не выбран"
        })
    }

    private fun updateRsshHostKeyUi() {
        val h = host.text.toString().trim()
        if (h.isEmpty()) {
            rsshHostKeyState.text = Tr.t("Сначала укажи адрес сервера")
            rsshHostKeySummary.text = Tr.t("Сначала укажи адрес сервера")
            rsshHostKeyReset.visibility = View.GONE
            return
        }
        val port = rsshPort.text.toString().trim().toIntOrNull() ?: 22
        val known = SshKnownHosts.get(this, h, port)
        if (known == null) {
            rsshHostKeyState.text = Tr.t("ещё не проверялся — отпечаток спросят при первом подключении")
            rsshHostKeyReset.visibility = View.GONE
        } else {
            rsshHostKeyState.text = Tr.t("доверен: " + known.fingerprint + " (" + known.type + ")")
            rsshHostKeyReset.visibility = View.VISIBLE
        }
        rsshHostKeySummary.text = rsshHostKeyState.text
    }

    private fun confirmResetRsshHostKey() {
        val h = host.text.toString().trim()
        if (h.isEmpty()) return
        val port = rsshPort.text.toString().trim().toIntOrNull() ?: 22
        ThemedDialog.Builder(this)
            .setTitle("Сбросить доверие?")
            .setMessage("Забыть ключ сервера $h:$port? При следующем подключении отпечаток спросят заново.")
            .setPositiveButton("Сбросить") { _, _ ->
                SshKnownHosts.forget(this, h, port)
                updateRsshHostKeyUi()
                updateHostKeyUi()
                Toast.makeText(this, Tr.t("Доверие сброшено"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Вход в rsync-демон: анонимно — логин неактивен и не отправляется, пароль не нужен. */
    private fun updateRsyncAuthUi() {
        val anon = rsyncAuth.selectedItemPosition == 1
        rsyncUser.isEnabled = !anon
        rsyncUser.alpha = if (anon) 0.4f else 1f
        blockRsyncPass.visibility = if (anon) View.GONE else View.VISIBLE
        rsyncAnonNote.visibility = if (anon) View.VISIBLE else View.GONE
    }

    private fun updateSshAuthUi() {
        val byKey = sshAuth.selectedItemPosition == 0
        blockSshKey.visibility = if (byKey) View.VISIBLE else View.GONE
        blockSshPass.visibility = if (byKey) View.GONE else View.VISIBLE
        if (::sshPassNote.isInitialized) updatePassNotes()
    }

    private fun updateKeyLabel() {
        val key = if (selectedSshKeyId.isEmpty()) null else SshKeys.get(this, selectedSshKeyId)
        sshKeyView.text = Tr.t(when {
            key != null -> key.name + " (" + key.type + ")"
            selectedSshKeyId.isNotEmpty() -> "Ключ не найден — выбери другой"
            else -> "Ключ не выбран"
        })
    }

    private fun updateHostKeyUi() {
        val h = host.text.toString().trim()
        if (h.isEmpty()) {
            sshHostKeyState.text = Tr.t("Сначала укажи адрес сервера")
            sshHostKeySummary.text = Tr.t("Сначала укажи адрес сервера")
            sshHostKeyReset.visibility = View.GONE
            return
        }
        val port = sshPort.text.toString().trim().toIntOrNull() ?: 22
        val known = SshKnownHosts.get(this, h, port)
        if (known == null) {
            sshHostKeyState.text = Tr.t("ещё не проверялся — отпечаток спросят при первом подключении")
            sshHostKeyReset.visibility = View.GONE
        } else {
            sshHostKeyState.text = Tr.t("доверен: " + known.fingerprint + " (" + known.type + ")")
            sshHostKeyReset.visibility = View.VISIBLE
        }
        sshHostKeySummary.text = sshHostKeyState.text
    }

    /** Спойлер «Сертификат сервера (FTPS)»: состояние доверия и сброс. */
    private fun updateFtpCertUi() {
        if (!::ftpCertState.isInitialized) return
        val h = host.text.toString().trim()
        if (h.isEmpty()) {
            ftpCertState.text = Tr.t("Сначала укажи адрес сервера")
            ftpCertSummary.text = Tr.t("Сначала укажи адрес сервера")
            ftpCertReset.visibility = View.GONE
            return
        }
        if (currentFtpFingerprint.isEmpty()) {
            ftpCertState.text = Tr.t("ещё не проверялся — отпечаток спросят при первом подключении")
            ftpCertReset.visibility = View.GONE
        } else {
            ftpCertState.text = Tr.t("доверен: " + currentFtpFingerprint)
            ftpCertReset.visibility = View.VISIBLE
        }
        ftpCertSummary.text = ftpCertState.text
    }

    private fun confirmResetFtpCert() {
        val h = host.text.toString().trim()
        if (h.isEmpty()) return
        ThemedDialog.Builder(this)
            .setTitle("Сбросить доверие?")
            .setMessage("Забыть сертификат сервера $h? При следующем подключении отпечаток спросят заново.")
            .setPositiveButton("Сбросить") { _, _ ->
                currentFtpFingerprint = ""
                updateFtpCertUi()
                Toast.makeText(this, Tr.t("Доверие сброшено — сохрани профиль"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmResetHostKey() {
        val h = host.text.toString().trim()
        if (h.isEmpty()) return
        val port = sshPort.text.toString().trim().toIntOrNull() ?: 22
        ThemedDialog.Builder(this)
            .setTitle("Сбросить доверие?")
            .setMessage("Забыть ключ сервера $h:$port? При следующем подключении отпечаток спросят заново.")
            .setPositiveButton("Сбросить") { _, _ ->
                SshKnownHosts.forget(this, h, port)
                updateHostKeyUi()
                Toast.makeText(this, Tr.t("Доверие сброшено"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- ключи SSH ----------

    private fun showSshKeyDialog(rsync: Boolean) {
        val keys = SshKeys.all(this)
        val labels = ArrayList<String>()
        for (k in keys) labels.add(k.name + " (" + k.type + ", " + k.fingerprint.take(20) + "…)")
        val idxImport = labels.size
        labels.add("Импортировать ключ из файла…")
        val idxCreate = labels.size
        labels.add("Создать новый ключ (Ed25519)")
        val currentId = if (rsync) selectedRsshKeyId else selectedSshKeyId
        val selected = SshKeys.get(this, currentId)
        val idxDelete = labels.size
        if (selected != null) labels.add("Удалить ключ «" + selected.name + "»")
        ThemedDialog.Builder(this)
            .setTitle("Ключ SSH")
            .setItems(labels.toTypedArray()) { _, which ->
                when {
                    which < keys.size -> {
                        val id = keys[which].id
                        val passField = if (rsync) rsshKeyPass else sshKeyPass
                        if (rsync) {
                            selectedRsshKeyId = id
                            updateRsshKeyLabel()
                        } else {
                            selectedSshKeyId = id
                            updateKeyLabel()
                        }
                        if (Secrets.hasKeyPassphrase(this, id)) {
                            passField.setText(PASS_MASK)
                            passField.hint = Tr.t("Парольная фраза сохранена")
                        } else {
                            passField.setText("")
                            passField.hint = null
                        }
                    }
                    which == idxImport -> {
                        keyTargetRsync = rsync
                        startKeyImport()
                    }
                    which == idxCreate -> {
                        keyTargetRsync = rsync
                        showCreateKeyDialog()
                    }
                    which == idxDelete -> if (selected != null) confirmDeleteKey(selected)
                }
            }
            .show()
    }

    /** Ставит выбранный ключ в то подключение, для которого открывали список/импорт/создание. */
    private fun applyPickedKey(key: SshKey) {
        if (keyTargetRsync) {
            selectedRsshKeyId = key.id
            updateRsshKeyLabel()
            if (Secrets.hasKeyPassphrase(this, key.id)) {
                rsshKeyPass.setText(PASS_MASK)
                rsshKeyPass.hint = Tr.t("Парольная фраза сохранена")
            }
        } else {
            selectedSshKeyId = key.id
            updateKeyLabel()
            if (Secrets.hasKeyPassphrase(this, key.id)) {
                sshKeyPass.setText(PASS_MASK)
                sshKeyPass.hint = Tr.t("Парольная фраза сохранена")
            }
        }
    }

    private fun startKeyImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        try {
            startActivityForResult(intent, REQ_KEY_IMPORT)
        } catch (e: Exception) {
            Toast.makeText(this, Tr.t("Не удалось открыть выбор файла"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun showCreateKeyDialog() {
        val input = EditText(this)
        input.setSingleLine(true)
        input.hint = Tr.t("Название ключа")
        val n = SshKeys.all(this).size + 1
        input.setText(Tr.t("Ключ $n"))
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(input)
        ThemedDialog.Builder(this)
            .setTitle("Новый ключ Ed25519")
            .setView(box)
            .setPositiveButton("Создать") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { Tr.t("Ключ $n") }
                try {
                    val key = SshKeys.generate(this, name)
                    applyPickedKey(key)
                    showPublicKeyDialog(key)
                } catch (e: Exception) {
                    Toast.makeText(this, Tr.t("Не удалось создать ключ: " + (e.message ?: "")), Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showPublicKeyDialog(key: SshKey) {
        ThemedDialog.Builder(this)
            .setTitle("Ключ создан")
            .setMessage(Tr.t("Публичный ключ — добавь его на сервер (например, в ~/.ssh/authorized_keys):\n\n") + key.publicKey)
            .setPositiveButton("Копировать") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("SSH public key", key.publicKey))
                Toast.makeText(this, Tr.t("Публичный ключ скопирован"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Готово", null)
            .show()
    }

    private fun confirmDeleteKey(key: SshKey) {
        val usedBy = ProfileStore.all().filter { it.sshKeyId == key.id || it.rsyncSshKeyId == key.id }
        if (usedBy.isNotEmpty()) {
            val names = usedBy.joinToString(", ") { it.name.ifBlank { "(без имени)" } }
            ThemedDialog.Builder(this)
                .setTitle("Ключ используется")
                .setMessage("Ключ «${key.name}» используется профилями: $names. Сначала выбери в них другой ключ или отключи SSH — удалить ключ нельзя.")
                .setPositiveButton("Понятно", null)
                .show()
            return
        }
        ThemedDialog.Builder(this)
            .setTitle("Удалить ключ?")
            .setMessage("Ключ «${key.name}» и его парольная фраза будут удалены. Отменить это нельзя.")
            .setPositiveButton("Удалить") { _, _ ->
                SshKeys.remove(this, key.id)
                if (selectedSshKeyId == key.id) selectedSshKeyId = ""
                if (selectedRsshKeyId == key.id) selectedRsshKeyId = ""
                updateKeyLabel()
                updateRsshKeyLabel()
                Toast.makeText(this, Tr.t("Ключ удалён"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun importKeyFromUri(uri: Uri, passphrase: CharArray?) {
        Thread {
            var err: String? = null
            var needPass = false
            var key: SshKey? = null
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_KEY_FILE) throw SshKeyException("Файл ключа слишком большой")
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: throw SshKeyException("Не удалось открыть файл")
                val text = String(bytes, Charsets.UTF_8)
                val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Ключ"
                key = SshKeys.importKey(this, name, text, passphrase)
            } catch (e: SshKeyException) {
                err = e.message
                if (passphrase == null && e.message == "Ключ защищён парольной фразой") needPass = true
            } catch (e: Exception) {
                err = "Не удалось прочитать файл ключа"
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val k = key
                if (k != null) {
                    applyPickedKey(k)
                    Toast.makeText(this, Tr.t("Ключ добавлен: " + k.name), Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                if (needPass) askKeyPassphrase(uri) else showKeyError(err ?: "Не удалось импортировать ключ")
            }
        }.start()
    }

    private fun askKeyPassphrase(uri: Uri) {
        val input = EditText(this)
        input.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.setSingleLine(true)
        input.hint = Tr.t("Парольная фраза ключа")
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(input)
        ThemedDialog.Builder(this)
            .setTitle("Ключ защищён парольной фразой")
            .setMessage("Введи парольную фразу ключа. Она сохранится в зашифрованном виде на этом устройстве.")
            .setView(box)
            .setPositiveButton("Далее") { _, _ ->
                val chars = input.text.toString().toCharArray()
                importKeyFromUri(uri, chars)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showKeyError(msg: String) {
        ThemedDialog.Builder(this)
            .setTitle("Ключ не импортирован")
            .setMessage(msg)
            .setPositiveButton("Понятно", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_KEY_IMPORT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            importKeyFromUri(uri, null)
        }
    }

    override fun onBackPressed() {
        closeWithCheck()
    }

    /** Что в форме изменилось с последнего сохранения (для вопроса при закрытии). */
    private fun snapshot(): String = buildString {
        append(selectedDir()).append('|')
        append(netLan.isChecked).append('|')
        append(name.text).append('|')
        append(encryptCheck.isChecked).append('|')
        append(deletePlain.isChecked).append('|')
        append(encPass.text).append('|')
        append(host.text).append('|')
        append(currentAccess).append('|')
        append(plainPort).append('|').append(securePort).append('|')
        append(ftpPort.text).append('|')
        append(ftpUser.text).append('|')
        append(ftpPass.text).append('|')
        append(source.text).append('|')
        append(destination.text).append('|')
        append(protocol.selectedItemPosition).append('|')
        append(rsyncPort.text).append('|')
        append(rsyncAuth.selectedItemPosition).append('|')
        append(rsyncUser.text).append('|')
        append(rsyncPass.text).append('|')
        append(rsyncBrowseLogin.isChecked).append('|')
        append(rsyncBrowseAuth.isChecked).append('|')
        append(sshRootEdit.text).append('|')
        append(rsshRootEdit.text).append('|')
        append(rsyncRemotePath.text).append('|')
        append(rsshPort.text).append('|')
        append(rsshUser.text).append('|')
        append(rsshAuth.selectedItemPosition).append('|')
        append(selectedRsshKeyId).append('|')
        append(rsshKeyPass.text).append('|')
        append(rsshPass.text).append('|')
        append(currentAccess).append('|')
        append(currentFtpFingerprint).append('|')
        append(sshPort.text).append('|')
        append(sshUser.text).append('|')
        append(sshAuth.selectedItemPosition).append('|')
        append(selectedSshKeyId).append('|')
        append(sshKeyPass.text).append('|')
        append(sshPass.text).append('|')
        append(optionsView.text).append('|')
        append(schedEnabledCheck.isChecked).append('|')
        append(schedAfterLeader.isChecked).append('|')
        append(schedModeOwn.isChecked).append('|')
        append(Schedule.format(schedRows))
    }

    private fun hasChanges(): Boolean = initialized && snapshot() != savedSnapshot

    /** Крестик и «Назад»: если были правки — спросить, сохранить ли. */
    private fun closeWithCheck() {
        if (!initialized || !hasChanges()) {
            finish()
            return
        }
        ThemedDialog.Builder(this)
            .setMessage("В профиле есть изменения, сохранить?")
            .setPositiveButton("Сохранить") { _, _ -> save() }
            .setNegativeButton("Не сохранять") { _, _ -> finish() }
            .setNeutralButton("Отмена", null)
            .show()
    }

    private fun applyDirection(position: Int) {
        val dir = dirAt(position)
        val local = dir == Direction.LOCAL
        val fromServer = dir == Direction.FROM_SERVER
        val serverVisible = !local
        blockWhere.visibility = if (serverVisible) View.VISIBLE else View.GONE
        blockHost.visibility = if (serverVisible) View.VISIBLE else View.GONE
        blockAccess.visibility = if (serverVisible) View.VISIBLE else View.GONE
        // Для «С сервера на устройство» источник — на сервере; для остальных — на устройстве.
        labelDest.text = Tr.t(if (fromServer || local) "Назначение (папка на устройстве)" else "Назначение (папка на сервере)")
        labelSource.text = Tr.t(when {
            isFollower() -> "Источник — назначение связанной задачи (не изменяется)"
            fromServer -> "Источники (папки на сервере)"
            else -> "Источники (папки на устройстве)"
        })
        // У связанного профиля источник — назначение ведущего: показать и не давать менять.
        source.isEnabled = !isFollower()
        source.alpha = if (isFollower()) 0.55f else 1f
        findViewById<View>(R.id.browse_source).visibility = if (isFollower()) View.GONE else View.VISIBLE
        if (isFollower()) source.setText(leaderDestination())
        updateLinkedUi()
        updateAccessUi()
        updateSearchNet()
    }

    /** Кнопка поиска в сети видна только для локальной сети (LAN). */
    private fun updateSearchNet() {
        val local = selectedDir() == Direction.LOCAL
        searchNet.visibility = if (!local && netLan.isChecked) View.VISIBLE else View.GONE
    }

    /** Показ элементов связанного профиля: префикс названия, кнопка создания связанного. */
    private fun updateLinkedUi() {
        if (!::createLinked.isInitialized) return
        if (isFollower()) {
            val leader = Links.leaderOf(profile)
            val leaderName = leader?.name?.ifBlank { Tr.t("(без имени)") } ?: Tr.t("(связанный профиль удалён)")
            linkNamePrefix.visibility = View.VISIBLE
            linkNamePrefix.text = "🔗 $leaderName —"
            createLinked.visibility = View.GONE
        } else {
            linkNamePrefix.visibility = View.GONE
            val dir = selectedDir()
            val destOnDevice = dir == Direction.FROM_SERVER || dir == Direction.LOCAL
            createLinked.visibility =
                if (destOnDevice && Links.followerOf(profile.id) == null) View.VISIBLE else View.GONE
        }
        updateEncryptUi()
    }

    /** Доступно ли шифрование: у связанного и у одиночного профиля; не для «С сервера». */
    private fun encryptAllowed(): Boolean {
        if (isFollower()) return true
        if (Links.followerOf(profile.id) != null) return false
        return selectedDir() != Direction.FROM_SERVER
    }

    /** Показ блока шифрования: галка, пароль (только при включённой галке), удаление открытой копии. */
    private fun updateEncryptUi() {
        if (!::blockEncrypt.isInitialized) return
        val allowed = encryptAllowed()
        val leaderWithFollower = !isFollower() && Links.followerOf(profile.id) != null
        blockEncrypt.visibility = if (allowed) View.VISIBLE else View.GONE
        transitLeaderNote.visibility = if (leaderWithFollower) View.VISIBLE else View.GONE
        val on = encryptCheck.isChecked
        val showPass = on
        labelEncPass.visibility = if (showPass) View.VISIBLE else View.GONE
        encPass.visibility = if (showPass) View.VISIBLE else View.GONE
        deletePlain.visibility = if (on) View.VISIBLE else View.GONE
    }

    /**
     * Включение галки «Удалять незашифрованные транзитные данные на устройстве»:
     * сначала предупреждение, без согласия галка снимается.
     */
    private fun confirmDeletePlain() {
        ThemedDialog.Builder(this)
            .setTitle("Удалять незашифрованные данные?")
            .setMessage(
                "Незашифрованные данные на устройстве будут удаляться после успешной " +
                    "зашифрованной отправки.\n\n" +
                    "Из-за этого синхронизация ведущего профиля перестанет быть инкрементной: " +
                    "при каждом запуске он будет заново забирать всё из источника на устройство — " +
                    "сверять ему будет не с чем. Связанный профиль шифрует и отправляет только " +
                    "новые и изменившиеся файлы (сверка по индексу архива на назначении), но если " +
                    "индекс потерян или не подошёл пароль, архив придётся закачать полностью.\n\n" +
                    "Удаление файлов на Android не гарантирует их физического затирания: данные " +
                    "могут остаться в кэшах, корзине и на флеш-памяти."
            )
            .setNegativeButton("Отмена") { _, _ ->
                deletePlain.isChecked = false
            }
            .setPositiveButton("Понятно") { _, _ ->
                updateEncryptUi()
            }
            .setOnCancelListener {
                deletePlain.isChecked = false
            }
            .show()
    }

    /** «Создать связанный профиль для транзитной синхронизации»: сохранить текущий и открыть новый. */
    private fun createLinkedProfile() {
        persist()
        var n = 1
        val names = ProfileStore.all().map { it.name }.toHashSet()
        while (names.contains("Транзит $n")) n++
        val follower = Profile(
            id = ProfileStore.newId(),
            name = "Транзит $n",
            linkLeaderId = profile.id,
            runAfterLeader = true,
            direction = Direction.TO_SERVER,
            network = Network.LAN,
            active = profile.active
        )
        follower.options = Profile.DEFAULT_OPTIONS
        follower.optionsSet = false
        ProfileStore.insertAfterLeader(profile.id, follower)
        ScheduleAlarm.reload(this)
        Toast.makeText(this, Tr.t("Связанный профиль создан"), Toast.LENGTH_SHORT).show()
        startActivity(
            Intent(this, EditProfileActivity::class.java)
                .putExtra(EditProfileActivity.EXTRA_ID, follower.id)
        )
        finish()
    }

    private fun showMenu() {
        val items = ArrayList<String>()
        // Архив мог остаться и при выключенном шифровании — пункт зависит только от путей профиля.
        if (RestoreRunner.candidates(profile).isNotEmpty()) items.add("Восстановить из архива…")
        items.add(if (profile.active) "Деактивировать профиль" else "Активировать профиль")
        items.add("Сбросить все неактивные настройки (сохраняет настройки только на текущем экране)")
        items.add("Удалить профиль")
        ThemedDialog.Builder(this)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Восстановить из архива…" -> openRestore()
                    "Деактивировать профиль", "Активировать профиль" -> toggleActive()
                    "Сбросить все неактивные настройки (сохраняет настройки только на текущем экране)" -> confirmResetInactive()
                    "Удалить профиль" -> confirmDeleteProfile()
                }
            }
            .show()
    }

    /** Восстановление шифрованного архива профиля из меню редактора. */
    private fun openRestore() {
        startActivity(
            Intent(this, RestoreActivity::class.java).putExtra(RestoreActivity.EXTRA_PROFILE_ID, profile.id)
        )
    }

    /** Удаление из редактора: у ведущего спрашиваем, отвязать связанный или удалить оба. */
    private fun confirmDeleteProfile() {
        val follower = Links.followerOf(profile.id)
        if (follower != null) {
            ThemedDialog.Builder(this)
                .setTitle("Удалить профиль?")
                .setMessage("У профиля «${Links.title(profile)}» есть связанный профиль. Можно удалить только основной — связанный останется и станет обычным, — или удалить оба.")
                .setNegativeButton("Отмена", null)
                .setNeutralButton("Отвязать связанный") { _, _ -> doDeleteProfile(follower, false) }
                .setPositiveButton("Удалить оба") { _, _ -> doDeleteProfile(follower, true) }
                .show()
            return
        }
        ThemedDialog.Builder(this)
            .setMessage("Удалить профиль «${profile.name}»? Пароли тоже будут удалены.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ -> doDeleteProfile(null, false) }
            .show()
    }

    private fun doDeleteProfile(follower: Profile?, deleteFollower: Boolean) {
        if (follower != null) {
            if (deleteFollower) {
                RsyncRunner.stop(follower.id)
                ProfileStore.remove(follower.id)
                Secrets.remove(this, follower.id)
                ProfileData.purge(this, follower.id)
            } else {
                ProfileStore.unlink(profile.id)
            }
        }
        RsyncRunner.stop(profile.id)
        ProfileStore.remove(profile.id)
        Secrets.remove(this, profile.id)
        ProfileData.purge(this, profile.id)
        ScheduleAlarm.reload(this)
        finish()
    }

    /** Понятное название слота для пояснений в диалогах. */
    private fun slotLabel(key: String): String {
        if (key == Profile.SLOT_LOCAL) return "Только на устройстве"
        val dir = when (key.substringBefore('/')) {
            Direction.FROM_SERVER -> "С сервера на устройство"
            else -> "С устройства на сервер"
        }
        val net = when (key.substringAfter('/', "")) {
            Network.INTERNET -> "Интернет"
            else -> "Локальная сеть (LAN)"
        }
        return "$dir · $net"
    }

    /** Какие ещё экраны (направления/сети) имеют сохранённые или изменённые настройки. */
    private fun inactiveKeys(): List<String> {
        val keys = LinkedHashSet<String>()
        keys.addAll(profile.slots.keys)
        keys.addAll(sessionSlots.keys)
        keys.addAll(touchedSlots)
        keys.remove(curKey)
        return keys.sorted()
    }

    private fun confirmResetInactive() {
        val others = inactiveKeys()
        if (others.isEmpty()) {
            Toast.makeText(this, Tr.t("Неактивных настроек нет"), Toast.LENGTH_SHORT).show()
            return
        }
        val list = others.joinToString("\n• ", prefix = "• ") { slotLabel(it) }
        ThemedDialog.Builder(this)
            .setTitle("Сбросить неактивные настройки?")
            .setMessage(
                "Будут удалены настройки для других экранов профиля:\n$list\n\n" +
                    "У них удаляются: адрес сервера, тип доступа (FTP/FTPS/SFTP), протокол синхронизации, " +
                    "SSH-параметры (порты, логины, выбранные ключи, корни путей), параметры rsync-демона, " +
                    "источники, назначение и сохранённый отпечаток FTP-сервера.\n\n" +
                    "Останутся только настройки текущего экрана — ${slotLabel(curKey)}. " +
                    "Название профиля, опции rsync, пароли и SSH-ключи не удаляются: они общие для профиля."
            )
            .setPositiveButton("Сбросить") { _, _ -> performResetInactive() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Оставляет в профиле настройки только текущего экрана и сразу сохраняет профиль. */
    private fun performResetInactive() {
        sessionSlots.clear()
        touchedSlots.clear()
        existingKeys.clear()
        existingKeys.add(curKey)
        sessionSlots[curKey] = captureSlot()
        persist()
        Toast.makeText(this, Tr.t("Неактивные настройки сброшены"), Toast.LENGTH_SHORT).show()
    }

    private fun editOptions() {
        val current = optionsView.text.toString().split(" ").filter { it.isNotBlank() }
        RsyncOptionsDialog.show(this, current) { result ->
            optionsView.setText(result.joinToString(" "))
            profile.options = result
            if (result.contains("--delete") && !profile.deleteWarned) {
                profile.deleteWarned = true
                ThemedDialog.Builder(this)
                    .setTitle("Внимание")
                    .setMessage("На приёмнике будут удалены лишние файлы, которых нет в источнике. Удаление идёт только внутри папки-приёмника, соответствующей папке источника; папки, убранные из списка источников, не трогаются.")
                    .setPositiveButton("Понятно", null)
                    .show()
            }
        }
    }

    /**
     * Профиль ещё в хранилище и это тот же экземпляр. Пока редактор открыт, профиль могли
     * удалить или заменить (импорт с заменой) — тогда сохранять его поля нельзя.
     */
    private fun stillStored(): Boolean = ProfileStore.get(profile.id) === profile

    private fun warnGone() {
        ThemedDialog.Builder(this)
            .setTitle("Профиль удалён")
            .setMessage(
                "Пока профиль был открыт в редакторе, его удалили или заменили " +
                    "(например, восстановлением резервной копии с заменой). Изменения не сохранены."
            )
            .setPositiveButton("Понятно") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun save() {
        if (!stillStored()) {
            warnGone()
            return
        }
        if (name.text.toString().trim().isEmpty()) {
            Toast.makeText(this, Tr.t("Введите название профиля"), Toast.LENGTH_SHORT).show()
            return
        }
        if (encryptAllowed() && encryptCheck.isChecked) {
            val shown = encPass.text.toString()
            val kept = shown == PASS_MASK && Secrets.hasEncPassword(this, profile.id)
            if (!kept && shown.length < 8) {
                Toast.makeText(this, Tr.t("Пароль шифрования — не короче 8 знаков"), Toast.LENGTH_SHORT).show()
                return
            }
        }
        if (netInternet.isChecked && usesSshPassword() && !profile.sshPassWarned) {
            profile.sshPassWarned = true
            Toast.makeText(
                this,
                Tr.t("Вход по паролю SSH из интернета менее безопасен, чем по ключу — лучше использовать ключ"),
                Toast.LENGTH_LONG
            ).show()
        }
        persist()
        Toast.makeText(this, Tr.t("Сохранено"), Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Используется ли где-либо в профиле вход по паролю SSH. */
    private fun usesSshPassword(): Boolean {
        val sftp = currentAccess == 2
        val browsePass = sftp && sshAuth.selectedItemPosition == 1
        val protoSsh = protocol.selectedItemPosition == 1
        val useBrowseAuth = sftp && rsyncBrowseAuth.isChecked
        val rsyncPass = protoSsh && !useBrowseAuth && rsshAuth.selectedItemPosition == 1
        return browsePass || rsyncPass
    }

    /** Меню ⋮: деактивация/активация профиля и удаление. */
    private fun toggleActive() {
        ProfileStore.setActiveWithFollower(profile, !profile.active)
        Toast.makeText(
            this,
            Tr.t(if (profile.active) "Профиль активирован" else "Профиль деактивирован"),
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Собирает значения формы в слот текущего экрана. */
    private fun captureSlot(): ProfileSlot {
        val acc = when (currentAccess) {
            0 -> Access.FTP
            2 -> Access.SFTP
            else -> Access.FTPS
        }
        val typedFtp = ftpPort.text.toString().trim().toIntOrNull() ?: 21
        val plain = if (currentAccess == 0) typedFtp else plainPort
        val secure = if (currentAccess == 1) typedFtp else securePort
        val anon = rsyncAuth.selectedItemPosition == 1
        return ProfileSlot(
            host = host.text.toString().trim(),
            port = rsyncPort.text.toString().trim().toIntOrNull() ?: 873,
            rsyncUser = if (anon) "" else rsyncUser.text.toString().trim(),
            rsyncAuth = if (anon) RsyncAuth.ANONYMOUS else RsyncAuth.LOGIN,
            protocol = if (protocol.selectedItemPosition == 1) Protocol.SSH else Protocol.DAEMON,
            ftpUser = ftpUser.text.toString().trim(),
            ftpPort = plain,
            ftpsPort = secure,
            ftpSecure = acc == Access.FTPS,
            access = acc,
            sshPort = sshPort.text.toString().trim().toIntOrNull() ?: 22,
            sshUser = sshUser.text.toString().trim(),
            sshAuth = if (sshAuth.selectedItemPosition == 1) SshAuth.PASSWORD else SshAuth.KEY,
            sshKeyId = selectedSshKeyId,
            sshRsyncPath = rsyncRemotePath.text.toString().trim().ifEmpty { "rsync" },
            sshRoot = SshPaths.normalize(sshRootEdit.text.toString()),
            rsyncSshUseBrowseLogin = rsyncBrowseLogin.isChecked,
            rsyncSshUseBrowseAuth = rsyncBrowseAuth.isChecked,
            rsyncSshPort = rsshPort.text.toString().trim().toIntOrNull() ?: 22,
            rsyncSshUser = rsshUser.text.toString().trim(),
            rsyncSshAuth = if (rsshAuth.selectedItemPosition == 1) SshAuth.PASSWORD else SshAuth.KEY,
            rsyncSshKeyId = selectedRsshKeyId,
            rsyncSshRoot = SshPaths.normalize(rsshRootEdit.text.toString()),
            ftpFingerprint = currentFtpFingerprint,
            sources = if (isFollower()) emptyList() else
                source.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() },
            destination = destination.text.toString().trim()
        )
    }

    /** Показывает в полях сохранённый слот (или умолчания нового экрана). */
    private fun applySlot(slot: ProfileSlot) {
        host.setText(slot.host)
        plainPort = slot.ftpPort
        securePort = slot.ftpsPort
        currentAccess = when (slot.access) {
            Access.FTP -> 0
            Access.SFTP -> 2
            else -> 1
        }
        access.setSelection(currentAccess)
        ftpPort.setText((if (currentAccess == 1) securePort else plainPort).toString())
        ftpUser.setText(slot.ftpUser)
        sshPort.setText(slot.sshPort.toString())
        sshUser.setText(slot.sshUser)
        sshAuth.setSelection(if (slot.sshAuth == SshAuth.PASSWORD) 1 else 0)
        selectedSshKeyId = slot.sshKeyId
        updateKeyLabel()
        setSecretMasks()
        rsyncPort.setText(slot.port.toString())
        rsyncUser.setText(if (slot.rsyncAuth == RsyncAuth.ANONYMOUS) "" else slot.rsyncUser)
        rsyncAuth.setSelection(if (slot.rsyncAuth == RsyncAuth.ANONYMOUS) 1 else 0)
        protocol.setSelection(if (slot.protocol == Protocol.SSH) 1 else 0)
        sshRootEdit.setText(slot.sshRoot.ifEmpty { "/" })
        rsshRootEdit.setText(slot.rsyncSshRoot.ifEmpty { "/" })
        rsyncRemotePath.setText(slot.sshRsyncPath.ifEmpty { "rsync" })
        rsyncBrowseLogin.isChecked = slot.rsyncSshUseBrowseLogin
        rsyncBrowseAuth.isChecked = slot.rsyncSshUseBrowseAuth
        rsshPort.setText(slot.rsyncSshPort.toString())
        rsshUser.setText(slot.rsyncSshUser)
        selectedRsshKeyId = slot.rsyncSshKeyId
        rsshAuth.setSelection(if (slot.rsyncSshAuth == SshAuth.PASSWORD) 1 else 0)
        updateRsshKeyLabel()
        source.setText(if (isFollower()) leaderDestination() else slot.sources.joinToString("\n"))
        destination.setText(slot.destination)
        currentFtpFingerprint = slot.ftpFingerprint
        updateRsyncAuthUi()
    }

    /** Пароли и парольные фразы общие для профиля: показываем звёздочки, если они сохранены. */
    private fun setSecretMasks() {
        if (selectedSshKeyId.isNotEmpty() && Secrets.hasKeyPassphrase(this, selectedSshKeyId)) {
            sshKeyPass.setText(PASS_MASK)
            sshKeyPass.hint = Tr.t("Парольная фраза сохранена")
        } else {
            sshKeyPass.setText("")
            sshKeyPass.hint = null
        }
        if (selectedRsshKeyId.isNotEmpty() && Secrets.hasKeyPassphrase(this, selectedRsshKeyId)) {
            rsshKeyPass.setText(PASS_MASK)
            rsshKeyPass.hint = Tr.t("Парольная фраза сохранена")
        } else {
            rsshKeyPass.setText("")
            rsshKeyPass.hint = null
        }
        if (Secrets.hasSshPassword(this, profile.id)) {
            sshPass.setText(PASS_MASK)
            sshPass.hint = Tr.t("Пароль сохранён")
        } else {
            sshPass.setText("")
            sshPass.hint = null
        }
        if (Secrets.hasRsyncSshPassword(this, profile.id)) {
            rsshPass.setText(PASS_MASK)
            rsshPass.hint = Tr.t("Пароль сохранён")
        } else {
            rsshPass.setText("")
            rsshPass.hint = null
        }
        if (Secrets.hasFtpPassword(this, profile.id)) {
            ftpPass.setText(PASS_MASK)
            ftpPass.hint = Tr.t("Пароль сохранён")
        } else {
            ftpPass.setText("")
            ftpPass.hint = null
        }
        if (Secrets.hasRsyncPassword(this, profile.id)) {
            rsyncPass.setText(PASS_MASK)
            rsyncPass.hint = Tr.t("Пароль сохранён")
        } else {
            rsyncPass.setText("")
            rsyncPass.hint = null
        }
    }

    /** Ключ слота, который сейчас выбран в полях направления и сети. */
    private fun slotKeyNow(): String {
        val dir = selectedDir()
        val net = if (netInternet.isChecked) Network.INTERNET else Network.LAN
        return Profile.slotKey(dir, net)
    }

    /**
     * Переключение направления или сети: запоминаем введённое в старый слот и показываем
     * настройки нового экрана — сохранённые ранее, изменённые в этой сессии или умолчания.
     */
    private fun switchSlot() {
        if (loading) return
        val newKey = slotKeyNow()
        if (newKey == curKey) {
            updateAccessUi()
            return
        }
        val old = captureSlot()
        sessionSlots[curKey] = old
        if (old != baseSlot) touchedSlots.add(curKey)

        val saved = sessionSlots[newKey] ?: profile.slots[newKey]
        val target: ProfileSlot = when {
            saved != null -> saved
            newKey == Profile.SLOT_LOCAL -> ProfileSlot()
            else -> {
                val sameNet = oldKeyNetwork(curKey) == oldKeyNetwork(newKey) && curKey != Profile.SLOT_LOCAL
                if (sameNet) {
                    // Смена только направления при той же сети: подключение то же, пути — пустые.
                    old.copy(sources = emptyList(), destination = "")
                } else {
                    val dir = newKey.substringBefore('/')
                    val net = newKey.substringAfter('/', Network.LAN)
                    Profile.defaultSlot(dir, net)
                }
            }
        }
        curKey = newKey
        sessionSlots[newKey] = target
        baseSlot = target
        loading = true
        applySlot(target)
        loading = false
        applyDirection(direction.selectedItemPosition)
        updateAccessLabels()
        updateSearchNet()
        updatePassNotes()
        updateHostKeyUi()
        updateRsshHostKeyUi()
        updatePassPhraseSummaries()
    }

    private fun oldKeyNetwork(key: String): String =
        if (key == Profile.SLOT_LOCAL) Profile.SLOT_LOCAL else key.substringAfter('/', Network.LAN)

    /** Поля формы → текущий слот + сохранение всех затронутых слотов в профиль. */
    private fun persist() {
        if (!stillStored()) return
        val cur = captureSlot()
        // Пароли и парольные фразы (общие для профиля), открытый текст сразу затирается.
        if (selectedSshKeyId.isNotEmpty()) {
            val keyShown = sshKeyPass.text.toString()
            if (keyShown.isNotEmpty() && !(keyShown == PASS_MASK && Secrets.hasKeyPassphrase(this, selectedSshKeyId))) {
                val c = keyShown.toCharArray()
                Secrets.setKeyPassphrase(this, selectedSshKeyId, c)
                KeystoreSecret.wipe(c)
            }
            sshKeyPass.setText(if (Secrets.hasKeyPassphrase(this, selectedSshKeyId)) PASS_MASK else "")
        }
        val sshShown = sshPass.text.toString()
        if (sshShown.isNotEmpty() && !(sshShown == PASS_MASK && Secrets.hasSshPassword(this, profile.id))) {
            val c = sshShown.toCharArray()
            Secrets.setSshPassword(this, profile.id, c)
            KeystoreSecret.wipe(c)
        }
        sshPass.setText(if (Secrets.hasSshPassword(this, profile.id)) PASS_MASK else "")
        if (selectedRsshKeyId.isNotEmpty()) {
            val rKeyShown = rsshKeyPass.text.toString()
            if (rKeyShown.isNotEmpty() && !(rKeyShown == PASS_MASK && Secrets.hasKeyPassphrase(this, selectedRsshKeyId))) {
                val c = rKeyShown.toCharArray()
                Secrets.setKeyPassphrase(this, selectedRsshKeyId, c)
                KeystoreSecret.wipe(c)
            }
            rsshKeyPass.setText(if (Secrets.hasKeyPassphrase(this, selectedRsshKeyId)) PASS_MASK else "")
        }
        val rsshShown = rsshPass.text.toString()
        if (rsshShown.isNotEmpty() && !(rsshShown == PASS_MASK && Secrets.hasRsyncSshPassword(this, profile.id))) {
            val c = rsshShown.toCharArray()
            Secrets.setRsyncSshPassword(this, profile.id, c)
            KeystoreSecret.wipe(c)
        }
        rsshPass.setText(if (Secrets.hasRsyncSshPassword(this, profile.id)) PASS_MASK else "")
        val rsyncShown = rsyncPass.text.toString()
        if (rsyncShown.isNotEmpty() && !(rsyncShown == PASS_MASK && Secrets.hasRsyncPassword(this, profile.id))) {
            val newRsyncPass = rsyncShown.toCharArray()
            Secrets.setRsyncPassword(this, profile.id, newRsyncPass)
            KeystoreSecret.wipe(newRsyncPass)
        }
        rsyncPass.setText(if (Secrets.hasRsyncPassword(this, profile.id)) PASS_MASK else "")
        val ftpShown = ftpPass.text.toString()
        if (ftpShown.isNotEmpty() && !(ftpShown == PASS_MASK && Secrets.hasFtpPassword(this, profile.id))) {
            val newFtpPass = ftpShown.toCharArray()
            Secrets.setFtpPassword(this, profile.id, newFtpPass)
            KeystoreSecret.wipe(newFtpPass)
        }
        ftpPass.setText(if (Secrets.hasFtpPassword(this, profile.id)) PASS_MASK else "")

        // Другой адрес или порт — другой сервер: сохранённый отпечаток FTP больше не подходит.
        val fp = if (cur.host != baseSlot.host || cur.port != baseSlot.port ||
            cur.ftpPort != baseSlot.ftpPort || cur.ftpsPort != baseSlot.ftpsPort
        ) "" else currentFtpFingerprint
        cur.ftpFingerprint = fp
        currentFtpFingerprint = fp

        sessionSlots[curKey] = cur
        if (cur != baseSlot) touchedSlots.add(curKey)
        val savedSlots = LinkedHashMap<String, ProfileSlot>()
        for ((k, v) in sessionSlots) {
            if (k == curKey || k in existingKeys || k in touchedSlots) savedSlots[k] = v
        }
        savedSlots[curKey] = cur
        baseSlot = cur
        profile.slots = savedSlots

        profile.name = name.text.toString().trim()
        profile.direction = selectedDir()
        if (isFollower()) profile.sources = emptyList()
        profile.network = if (netInternet.isChecked) Network.INTERNET else Network.LAN
        cur.applyTo(profile)
        profile.sshRsyncPath = cur.sshRsyncPath.ifEmpty { "rsync" }
        profile.options = optionsView.text.toString().split(" ").filter { it.isNotBlank() }
        profile.optionsSet = true
        // Шифрование архива: галка, пароль (звёздочки — оставить прежний) и ключ данных.
        val encOn = encryptAllowed() && encryptCheck.isChecked
        profile.encrypt = encOn
        profile.deletePlain = encOn && deletePlain.isChecked
        if (encOn) {
            val encShown = encPass.text.toString()
            if (encShown.isNotEmpty() && !(encShown == PASS_MASK && Secrets.hasEncPassword(this, profile.id))) {
                val c = encShown.toCharArray()
                Secrets.setEncPassword(this, profile.id, c)
                KeystoreSecret.wipe(c)
            }
            if (Secrets.hasEncPassword(this, profile.id)) encPass.setText(PASS_MASK)
            if (!Secrets.hasEncKey(this, profile.id)) {
                val key = TransitCrypto.newDataKey()
                Secrets.setEncKey(this, profile.id, key)
                TransitCrypto.wipe(key)
            }
        } else {
            encPass.setText(if (Secrets.hasEncPassword(this, profile.id)) PASS_MASK else "")
        }
        profile.schedEnabled = schedEnabledCheck.isChecked
        profile.runAfterLeader = schedAfterLeader.isChecked
        profile.schedOwn = schedModeOwn.isChecked
        profile.schedRows = Schedule.format(schedRows)
        ProfileStore.save(profile)
        ScheduleAlarm.reload(this)
        savedSnapshot = snapshot()
    }

    /** Куда ведёт путь для этой стороны: на устройство или на сервер. */
    private fun sideLocal(isSource: Boolean): Boolean = when (selectedDir()) {
        Direction.LOCAL -> true
        Direction.FROM_SERVER -> !isSource
        else -> isSource
    }

    private fun localStart(): String =
        Environment.getExternalStorageDirectory()?.absolutePath ?: "/"

    /** Кнопка-папка: диалог выбора локальной папки или папки на FTP/FTPS. */
    private fun openBrowser(isSource: Boolean) {
        persist()
        val local = sideLocal(isSource)
        if (local && !hasStorage()) {
            pendingBrowseSource = isSource
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_STORAGE
            )
            return
        }
        val remoteDefault = if (profile.access == Access.SFTP) "" else "/"
        val start = if (isSource) {
            source.firstOrNullLine() ?: (if (local) localStart() else remoteDefault)
        } else {
            destination.text.toString().trim().ifEmpty { if (local) localStart() else remoteDefault }
        }
        showBrowser(isSource, start)
    }

    private fun showBrowser(isSource: Boolean, start: String) {
        val local = sideLocal(isSource)
        val localMode = selectedDir() == Direction.LOCAL
        val otherLocal = sideLocal(!isSource)
        val switchLabel = when {
            localMode -> if (isSource) "Папка назначения" else "Папка источника"
            otherLocal -> "Устройство"
            else -> "Сервер"
        }
        val otherPath = if (isSource) {
            destination.text.toString().trim().ifEmpty { null }
        } else {
            source.firstOrNullLine()
        }
        val missing = if (isSource) {
            "Сначала выберите папку назначения в настройках профиля"
        } else {
            "Сначала выберите папку источника в настройках профиля"
        }
        val title = when {
            local || localMode -> "Выбор папки"
            profile.access == Access.SFTP -> "Папка на сервере (SFTP)"
            profile.ftpSecure -> "Папка на сервере (FTPS)"
            else -> "Папка на сервере (FTP)"
        }
        BrowserDialog.show(
            activity = this,
            profile = profile,
            local = local,
            title = title,
            startPath = start,
            switchLabel = switchLabel,
            otherPath = otherPath,
            otherMissingMessage = missing,
            onPick = { path -> applyPick(isSource, path) },
            onSwitch = { path -> showBrowser(!isSource, path) },
            serverRoot = SshPaths.normalize(profile.sshRoot),
            onClosed = { refreshTrustUi() },
            onFingerprint = { fp ->
                // Доверие подтверждено в обзоре: запоминаем и в форме, иначе следующее
                // сохранение профиля затёрло бы отпечаток (доверие спрашивалось бы заново).
                currentFtpFingerprint = fp
                updateFtpCertUi()
            }
        )
    }

    private fun applyPick(isSource: Boolean, path: String) {
        if (isSource) {
            val lines = source.text.toString().lines().map { it.trim() }
                .filter { it.isNotEmpty() }.toMutableList()
            if (!lines.contains(path)) lines.add(path)
            source.setText(lines.joinToString("\n"))
        } else {
            destination.setText(path)
        }
    }

    private fun hasStorage(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        val want = pendingBrowseSource
        pendingBrowseSource = null
        if (want == null) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            openBrowser(want)
        } else {
            Toast.makeText(this, Tr.t("Без разрешения на память папки не показать"), Toast.LENGTH_LONG).show()
        }
    }

    private fun EditText.firstOrNullLine(): String? =
        text.toString().lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }

    companion object {
        const val EXTRA_ID = "profile_id"
        /** Звёздочки-метка в поле пароля: пароль сохранён, поле не менять. */
        private const val PASS_MASK = "********"
        private const val REQ_STORAGE = 2
        private const val REQ_KEY_IMPORT = 3
        private const val MAX_KEY_FILE = 64 * 1024
    }
}
