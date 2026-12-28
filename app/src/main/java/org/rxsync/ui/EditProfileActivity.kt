package org.rxsync.ui

import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.os.Bundle
import android.view.View
import android.view.ViewStub
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityEditProfileBinding
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Access
import org.rxsync.data.AppSettings
import org.rxsync.data.Direction
import org.rxsync.data.HostSpec
import org.rxsync.data.Links
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileSlot
import org.rxsync.data.ProfileSlots
import org.rxsync.data.ProfileStore
import org.rxsync.data.Protocol
import org.rxsync.data.RsyncAuth
import org.rxsync.data.Secrets
import org.rxsync.data.SshAuth
import org.rxsync.data.SshKey
import org.rxsync.data.SshKeys
import org.rxsync.data.SshPaths
import org.rxsync.data.Schedule
import org.rxsync.data.SshConfig
import org.rxsync.data.SshKnownHosts
import org.rxsync.net.FtpTls
import org.rxsync.net.SshKex
import org.rxsync.sync.ProfileData
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RsyncRunner
import org.rxsync.sync.ScheduleAlarm

class EditProfileActivity : ThemedActivity() {

    private lateinit var binding: ActivityEditProfileBinding
    private lateinit var profile: Profile
    private lateinit var direction: Spinner
    private lateinit var netLan: RadioButton
    private lateinit var netInternet: RadioButton
    private lateinit var name: EditText
    private lateinit var host: EditText
    private lateinit var access: Spinner
    private lateinit var source: EditText
    private lateinit var destination: EditText
    private lateinit var optionsView: EditText
    private lateinit var labelSource: TextView
    private lateinit var labelDest: TextView

    private lateinit var blockWhere: View
    private lateinit var blockHost: View
    private lateinit var blockAccess: View


    // Протокол синхронизации, SSH для rsync и спойлер настроек для опытных.
    private lateinit var protocol: Spinner
    private lateinit var blockProtocol: View
    private lateinit var ftpTlsNote: TextView
    private lateinit var ftpCompat: CheckBox
    private lateinit var accessFtpNote: View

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
    /** Секция «Ключ SSH»: список, импорт, создание, удаление. */
    private lateinit var keySection: SshKeySection
    /** Выбор папки для источника и назначения, запрос доступа к памяти. */
    private lateinit var browser: ProfileBrowser

    private lateinit var searchNet: View

    // ---------- Блоки формы, раздуваемые по требованию (ViewStub) ----------
    //
    // На экране одновременно нужен один блок типа доступа (FTP, SSH, rsync-демон,
    // rsync через SSH) и спойлер «Дополнительно» — это примерно 130 представлений из 190.
    // Поэтому каждый из них лежит в отдельном макете и раздувается при первом показе,
    // а значения ещё не раздутого блока хранятся в slotModel и переносятся в поля
    // при раздувании (см. fill…).
    private var vFtpAuth: View? = null
    private var vSsh: View? = null
    private var vRsyncAuth: View? = null
    private var vRssh: View? = null
    private var vAdvanced: View? = null

    /** Слот, показанный в форме сейчас: источник значений для нераздутых блоков. */
    private var slotModel: ProfileSlot = ProfileSlot()

    private val ftpAuthBlock: View
        get() = vFtpAuth ?: bindBlock(binding.stubFtpAuth) {
            vFtpAuth = it
            bindFtpAuth(it)
        }

    private val sshBlock: View
        get() = vSsh ?: bindBlock(binding.stubSsh) {
            vSsh = it
            bindSsh(it)
        }

    private val rsyncAuthBlock: View
        get() = vRsyncAuth ?: bindBlock(binding.stubRsyncAuth) {
            vRsyncAuth = it
            bindRsyncAuth(it)
        }

    private val rsshBlock: View
        get() = vRssh ?: bindBlock(binding.stubRsyncSsh) {
            vRssh = it
            bindRssh(it)
        }

    private val advancedBlock: View
        get() = vAdvanced ?: bindBlock(binding.stubAdvanced) {
            vAdvanced = it
            bindAdvanced(it)
        }

    private val blockFtpAuth: View get() = ftpAuthBlock.findViewById(R.id.block_ftp_auth)
    private val ftpPort: EditText get() = ftpAuthBlock.findViewById(R.id.edit_ftp_port)
    private val ftpUser: EditText get() = ftpAuthBlock.findViewById(R.id.edit_ftp_user)
    private val ftpPass: EditText get() = ftpAuthBlock.findViewById(R.id.edit_ftp_pass)
    private val ftpCertSpoiler: View get() = ftpAuthBlock.findViewById(R.id.ftp_cert_spoiler)
    private val ftpCertHeader: View get() = ftpAuthBlock.findViewById(R.id.ftp_cert_header)
    private val ftpCertSummary: TextView get() = ftpAuthBlock.findViewById(R.id.ftp_cert_summary)
    private val ftpCertArrow: TextView get() = ftpAuthBlock.findViewById(R.id.ftp_cert_arrow)
    private val ftpCertBody: View get() = ftpAuthBlock.findViewById(R.id.ftp_cert_body)
    private val ftpCertState: TextView get() = ftpAuthBlock.findViewById(R.id.ftp_cert_state)
    private val ftpCertReset: View get() = ftpAuthBlock.findViewById(R.id.ftp_cert_reset)

    private val blockSsh: View get() = sshBlock.findViewById(R.id.block_ssh)
    private val blockSshKey: View get() = sshBlock.findViewById(R.id.block_ssh_key)
    private val blockSshPass: View get() = sshBlock.findViewById(R.id.block_ssh_pass)
    private val sshPort: EditText get() = sshBlock.findViewById(R.id.edit_ssh_port)
    private val sshUser: EditText get() = sshBlock.findViewById(R.id.edit_ssh_user)
    private val sshAuth: Spinner get() = sshBlock.findViewById(R.id.edit_ssh_auth)
    private val sshKeyView: TextView get() = sshBlock.findViewById(R.id.ssh_key_view)
    private val sshKeyPass: EditText get() = sshBlock.findViewById(R.id.edit_ssh_keypass)
    private val sshKeyPassHeader: View get() = sshBlock.findViewById(R.id.ssh_keypass_header)
    private val sshKeyPassSummary: TextView get() = sshBlock.findViewById(R.id.ssh_keypass_summary)
    private val sshKeyPassArrow: TextView get() = sshBlock.findViewById(R.id.ssh_keypass_arrow)
    private val sshKeyPassBody: View get() = sshBlock.findViewById(R.id.ssh_keypass_body)
    private val sshPass: EditText get() = sshBlock.findViewById(R.id.edit_ssh_pass)
    private val sshHostKeyState: TextView get() = sshBlock.findViewById(R.id.ssh_hostkey_state)
    private val sshHostKeyReset: View get() = sshBlock.findViewById(R.id.ssh_hostkey_reset)
    private val sshHostKeyHeader: View get() = sshBlock.findViewById(R.id.ssh_hostkey_header)
    private val sshHostKeySummary: TextView get() = sshBlock.findViewById(R.id.ssh_hostkey_summary)
    private val sshHostKeyArrow: TextView get() = sshBlock.findViewById(R.id.ssh_hostkey_arrow)
    private val sshHostKeyBody: View get() = sshBlock.findViewById(R.id.ssh_hostkey_body)
    private val sshPassNote: View get() = sshBlock.findViewById(R.id.ssh_pass_note)
    private val sshKexNote: TextView get() = sshBlock.findViewById(R.id.ssh_kex_note)

    private val blockRsyncAuth: View get() = rsyncAuthBlock.findViewById(R.id.block_rsync_auth)
    private val blockRsyncPass: View get() = rsyncAuthBlock.findViewById(R.id.block_rsync_pass)
    private val rsyncPort: EditText get() = rsyncAuthBlock.findViewById(R.id.edit_port)
    private val rsyncUser: EditText get() = rsyncAuthBlock.findViewById(R.id.edit_rsync_user)
    private val rsyncPass: EditText get() = rsyncAuthBlock.findViewById(R.id.edit_rsync_pass)
    private val rsyncAuth: Spinner get() = rsyncAuthBlock.findViewById(R.id.edit_rsync_auth)
    private val rsyncAnonNote: View get() = rsyncAuthBlock.findViewById(R.id.rsync_anon_note)

    private val blockRsyncSsh: View get() = rsshBlock.findViewById(R.id.block_rsync_ssh)
    private val blockRsshLogin: View get() = rsshBlock.findViewById(R.id.block_rssh_login)
    private val blockRsshAuth: View get() = rsshBlock.findViewById(R.id.block_rssh_auth)
    private val blockRsshKey: View get() = rsshBlock.findViewById(R.id.block_rssh_key)
    private val blockRsshPass: View get() = rsshBlock.findViewById(R.id.block_rssh_pass)
    private val rsyncBrowseLogin: CheckBox get() = rsshBlock.findViewById(R.id.rsync_browse_login)
    private val rsyncBrowseAuth: CheckBox get() = rsshBlock.findViewById(R.id.rsync_browse_auth)
    private val rsshPassNote: View get() = rsshBlock.findViewById(R.id.rssh_pass_note)
    private val rsshKexNote: TextView get() = rsshBlock.findViewById(R.id.rssh_kex_note)
    private val rsshPort: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_port)
    private val rsshUser: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_user)
    private val rsshAuth: Spinner get() = rsshBlock.findViewById(R.id.edit_rssh_auth)
    private val rsshKeyView: TextView get() = rsshBlock.findViewById(R.id.rssh_key_view)
    private val rsshKeyPass: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_keypass)
    private val rsshKeyPassHeader: View get() = rsshBlock.findViewById(R.id.rssh_keypass_header)
    private val rsshKeyPassSummary: TextView get() = rsshBlock.findViewById(R.id.rssh_keypass_summary)
    private val rsshKeyPassArrow: TextView get() = rsshBlock.findViewById(R.id.rssh_keypass_arrow)
    private val rsshKeyPassBody: View get() = rsshBlock.findViewById(R.id.rssh_keypass_body)
    private val rsshPass: EditText get() = rsshBlock.findViewById(R.id.edit_rssh_pass)
    private val rsshHostKeyState: TextView get() = rsshBlock.findViewById(R.id.rssh_hostkey_state)
    private val rsshHostKeyReset: View get() = rsshBlock.findViewById(R.id.rssh_hostkey_reset)
    private val rsshHostKeySpoiler: View get() = rsshBlock.findViewById(R.id.rssh_hostkey_spoiler)
    private val rsshHostKeyHeader: View get() = rsshBlock.findViewById(R.id.rssh_hostkey_header)
    private val rsshHostKeySummary: TextView get() = rsshBlock.findViewById(R.id.rssh_hostkey_summary)
    private val rsshHostKeyArrow: TextView get() = rsshBlock.findViewById(R.id.rssh_hostkey_arrow)
    private val rsshHostKeyBody: View get() = rsshBlock.findViewById(R.id.rssh_hostkey_body)

    private val blockAdvanced: View get() = advancedBlock.findViewById(R.id.block_advanced)
    private val advancedHeader: View get() = advancedBlock.findViewById(R.id.advanced_header)
    private val advancedArrow: TextView get() = advancedBlock.findViewById(R.id.advanced_arrow)
    private val advancedBody: View get() = advancedBlock.findViewById(R.id.advanced_body)
    private val sshRootEdit: EditText get() = advancedBlock.findViewById(R.id.edit_ssh_root)
    private val rsshRootEdit: EditText get() = advancedBlock.findViewById(R.id.edit_rssh_root)
    private val labelSshRoot: View get() = advancedBlock.findViewById(R.id.label_ssh_root)
    private val sshRootNote: View get() = advancedBlock.findViewById(R.id.ssh_root_note)
    private val labelRsshRoot: View get() = advancedBlock.findViewById(R.id.label_rssh_root)
    private val rsshRootNote: View get() = advancedBlock.findViewById(R.id.rssh_root_note)
    private val labelRemoteRsync: View get() = advancedBlock.findViewById(R.id.label_remote_rsync)
    private val rsyncRemotePath: EditText get() = advancedBlock.findViewById(R.id.edit_rsync_remote_path)
    private val rsyncPathPreview: View get() = advancedBlock.findViewById(R.id.rsync_path_preview)

    /**
     * Пункты спиннеров, выставленные самой формой. Спиннер присылает onItemSelected
     * ещё и после программного выбора — такой приход правкой не считается.
     */
    private var selAccess = 0
    private var selSshAuth = 0
    private var selRsyncAuth = 0
    private var selRsshAuth = 0
    private var selProtocol = 0
    private var initialized = false

    /** Состояние экрана, переживающее пересоздание (смена темы, языка). */
    private lateinit var state: EditProfileState

    /** Идёт загрузка полей из слота — слушатели переключателей в это время молчат. */
    private var loading = false

    /** Профиль связан с ведущим (транзитная синхронизация). */
    private fun isFollower(): Boolean = profile.linkLeaderId.isNotEmpty()

    /** Позиция направления в спиннере: у связанного только «на сервер» и «только на устройстве». */
    private fun dirPos(dir: String): Int = ProfileForm.dirPos(isFollower(), dir)

    private fun dirAt(pos: Int): String = ProfileForm.dirAt(isFollower(), pos)

    /** Выбранное направление с учётом того, что у связанного профиля пунктов меньше. */
    private fun selectedDir(): String = dirAt(direction.selectedItemPosition)

    /** Текущее назначение ведущего — источник связанного профиля. */
    private fun leaderDestination(): String = Links.leaderOf(profile)?.destination?.trim().orEmpty()

    /** Экран с полями ввода: при открытой клавиатуре содержимое поднимается над ней. */
    override fun imeInsetEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory())
            .get(EditProfileState::class.java)

        val id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        profile = ProfileStore.get(id) ?: run { finish(); return }
        if (!profile.optionsSet) profile.options = Profile.DEFAULT_OPTIONS

        direction = binding.editDirection
        netLan = binding.netLan
        netInternet = binding.netInternet
        name = binding.editName
        host = binding.editHost
        searchNet = binding.searchNet
        access = binding.editAccess
        source = binding.editSource
        destination = binding.editDestination
        optionsView = binding.editOptions
        labelSource = binding.labelSource
        labelDest = binding.labelDest

        blockWhere = binding.blockWhere
        blockHost = binding.blockHost
        blockAccess = binding.blockAccess
        blockProtocol = binding.blockProtocol
        ftpTlsNote = binding.ftpTlsNote
        ftpCompat = binding.ftpCompat
        accessFtpNote = binding.accessFtpNote

        protocol = binding.editProtocol
        schedEnabledCheck = binding.schedEnabled
        schedModeGroup = binding.schedModeGroup
        schedModeGlobal = binding.schedModeGlobal
        schedModeOwn = binding.schedModeOwn
        schedNote = binding.schedNote
        schedOwnBlock = binding.schedOwnBlock
        schedRowsBox = binding.schedRows
        schedAfterLeader = binding.schedAfterLeader
        linkNamePrefix = binding.linkNamePrefix
        createLinked = binding.createLinked
        blockEncrypt = binding.blockEncrypt
        encryptCheck = binding.encryptCheck
        encPass = binding.editEncPass
        labelEncPass = binding.labelEncPass
        deletePlain = binding.deletePlain
        transitLeaderNote = binding.transitLeaderNote
        SshKeys.init(this)
        keySection = SshKeySection(
            activity = this,
            selectedId = { rsync -> if (rsync) state.selectedRsshKeyId else state.selectedSshKeyId },
            onPicked = { rsync, key -> applyPickedKey(rsync, key) },
            onDeleted = { key -> onKeyDeleted(key) }
        )
        browser = ProfileBrowser(
            activity = this,
            profile = { profile },
            direction = { selectedDir() },
            source = source,
            destination = destination,
            beforeOpen = { persist() },
            onFingerprint = { fp ->
                // Доверие подтверждено в обзоре: запоминаем и в форме, иначе следующее
                // сохранение профиля затёрло бы отпечаток (доверие спрашивалось бы заново).
                state.currentFtpFingerprint = fp
                updateFtpCertUi()
                markDirty()
            },
            onClosed = { refreshTrustUi() }
        )

        direction.adapter = AppTheme.spinnerAdapter(
            this,
            if (isFollower()) listOf(
                getString(R.string.edit_dir_to_server), getString(R.string.edit_dir_local)
            )
            else listOf(
                getString(R.string.edit_dir_to_server),
                getString(R.string.edit_dir_from_server),
                getString(R.string.edit_dir_local)
            )
        )
        access.adapter = AppTheme.spinnerAdapter(this, listOf("FTP", "FTPS", "SFTP"))
        // Спиннеры внутри блоков настраиваются при раздувании блока (bind…).
        protocol.adapter = AppTheme.spinnerAdapter(this, listOf(getString(R.string.edit_proto_daemon), "Rsync (SSH)"))

        // Поля: при пересоздании экрана (сменилась тема, язык) — черновик из состояния,
        // иначе — из профиля.
        loading = true
        if (state.hasDraft) applyDraft() else loadFromProfile()

        InfoTipUi.attach(this, ProfileTips.FORM)

        access.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != state.currentAccess) {
                    // Сохраняем введённый порт за тем протоколом, который был выбран, и подставляем порт нового.
                    val typed = ftpPort.text.toString().trim().toIntOrNull() ?: 21
                    if (state.currentAccess == 0) state.plainPort = typed
                    if (state.currentAccess == 1) state.securePort = typed
                    state.currentAccess = position
                    if (position == 0) ftpPort.setText(num(state.plainPort))
                    if (position == 1) ftpPort.setText(num(state.securePort))
                }
                updateAccessUi()
                if (position != selAccess) {
                    selAccess = position
                    markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        protocol.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (initialized && !loading) updateExtraUi()
                if (position != selProtocol) {
                    selProtocol = position
                    markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        ftpCompat.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) {
                updateFtpCertUi()
                markDirty()
            }
        }
        schedEnabledCheck.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) {
                updateScheduleUi()
                markDirty()
            }
        }
        schedAfterLeader.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) {
                updateScheduleUi()
                markDirty()
            }
        }
        createLinked.setOnClickListener { createLinkedProfile() }
        encryptCheck.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) {
                updateEncryptUi()
                markDirty()
            }
        }
        deletePlain.setOnCheckedChangeListener { _, checked ->
            if (!initialized || loading) return@setOnCheckedChangeListener
            if (checked) confirmDeletePlain() else updateEncryptUi()
        }
        binding.schedModeGroup.setOnCheckedChangeListener { _, _ ->
            if (initialized && !loading) {
                updateScheduleUi()
                markDirty()
            }
        }
        binding.schedAdd.setOnClickListener {
            state.schedRows.add(Schedule.Row())
            updateScheduleUi()
            markDirty()
        }

        direction.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (loading) return
                if (initialized) switchSlot()
                applyDirection(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        binding.editNetworkGroup.setOnCheckedChangeListener { _, _ ->
            if (!initialized || loading) return@setOnCheckedChangeListener
            switchSlot()
            updateSearchNet()
            updateAccessLabels()
            updatePassNotes()
        }
        host.addTextChangedListener(simpleWatcher { updateRsshHostKeyUi() })
        applyDirection(direction.selectedItemPosition)
        updateRsyncAuthUi()

        binding.headerSave.setOnClickListener { save() }
        binding.headerClose.setOnClickListener { closeWithCheck() }
        // «Назад» — то же, что крестик: при несохранённых правках спрашиваем, сохранить ли.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                closeWithCheck()
            }
        })
        binding.headerMenu.setOnClickListener { showMenu() }
        binding.searchNet.setOnClickListener {
            NetSearchDialog.show(this) { foundHost ->
                host.setText(foundHost)
            }
        }
        binding.browseSource.setOnClickListener { browser.open(isSource = true) }
        binding.browseDest.setOnClickListener { browser.open(isSource = false) }
        binding.browseOptions.setOnClickListener { editOptions() }
        optionsView.setOnClickListener { editOptions() }
        // Обработчики и слушатели полей блоков подключаются при раздувании (bind…).
        host.addTextChangedListener(simpleWatcher { updateHostKeyUi() })
        host.addTextChangedListener(simpleWatcher { updateFtpCertUi() })

        loading = false
        applyDirection(direction.selectedItemPosition)
        updateAccessLabels()
        updateExtraUi()
        updateHostKeyUi()
        updateRsshHostKeyUi()
        updateFtpCertUi()
        updatePassPhraseSummaries()
        updateScheduleUi()
        state.dirty = false
        initialized = true
        for (field in formFields()) field.addTextChangedListener(simpleWatcher { markDirty() })
    }

    /** Поля формы из профиля: слоты, тексты, расписание, галки. */
    private fun loadFromProfile() {
        state.curKey = Profile.slotKey(profile.direction, profile.network)
        val startSlot = ProfileSlot.fromProfile(profile)
        state.sessionSlots[state.curKey] = startSlot
        for ((k, v) in profile.slots) if (k != state.curKey) state.sessionSlots[k] = v
        state.existingKeys.clear()
        state.existingKeys.addAll(profile.slots.keys)
        state.existingKeys.add(state.curKey)
        state.touchedSlots.clear()
        state.baseSlot = startSlot
        state.currentFtpFingerprint = startSlot.ftpFingerprint

        name.setText(profile.name)
        direction.setSelection(dirPos(profile.direction))
        if (profile.network == Network.INTERNET) netInternet.isChecked = true else netLan.isChecked = true
        applySlot(startSlot)
        optionsView.setText(profile.options.joinToString(" "))
        // Своё расписание — из профиля; «Как в общих настройках» — начинаем с общего времени,
        // чтобы при переключении на «Своё расписание» время не пришлось вводить заново.
        state.schedRows = Schedule.parse(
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
    }

    /** Поля формы из черновика (экран пересоздан, правки не сохранены). */
    private fun applyDraft() {
        name.setText(state.name)
        direction.setSelection(dirPos(state.direction))
        if (state.internet) netInternet.isChecked = true else netLan.isChecked = true
        applySlot(state.slot)
        optionsView.setText(state.options)
        if (state.schedOwnMode) schedModeOwn.isChecked = true else schedModeGlobal.isChecked = true
        schedEnabledCheck.isChecked = state.schedEnabled
        schedAfterLeader.isChecked = state.schedAfter
        schedAfterLeader.visibility = if (isFollower()) View.VISIBLE else View.GONE
        encryptCheck.isChecked = state.encrypt
        deletePlain.isChecked = state.deletePlain
        encPass.setText(if (Secrets.hasEncPassword(this, profile.id)) PASS_MASK else "")
    }

    /**
     * Черновик верхних полей при уходе экрана в фон (onPause): переживает пересоздание
     * экрана. Пароли не сохраняются — поле восстановится маской, если пароль уже сохранён.
     */
    private fun captureDraft() {
        if (!initialized) return
        state.hasDraft = true
        state.name = name.text.toString()
        state.direction = selectedDir()
        state.internet = netInternet.isChecked
        state.options = optionsView.text.toString()
        state.slot = captureSlot()
        state.schedEnabled = schedEnabledCheck.isChecked
        state.schedAfter = schedAfterLeader.isChecked
        state.schedOwnMode = schedModeOwn.isChecked
        state.encrypt = encryptCheck.isChecked
        state.deletePlain = deletePlain.isChecked
    }

    /** Поля, которые есть на экране всегда: изменение — правка. Поля блоков (ViewStub) подключаются в bind…. */
    private fun formFields(): List<EditText> = listOf(
        name, host, source, destination, optionsView, encPass
    )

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
        browser.resume()
    }

    override fun onPause() {
        // Правки в полях переживут пересоздание экрана (смена темы «как в системе» и т.п.).
        captureDraft()
        super.onPause()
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
        if (vSsh != null) {
            updateHostKeyUi()
            updateRsshHostKeyUi()
            updateSshKexNotes()
        }
        if (vFtpAuth != null) updateFtpCertUi()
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

    /** Раскрывает спойлер, если он свёрнут (нажатием по заголовку, как это делает пользователь). */
    private fun expandSpoiler(header: View, body: View) {
        if (body.visibility != View.VISIBLE) header.performClick()
    }

    // ---------- Вид формы: что показано при текущих значениях ----------

    /** Пометки «(рекомендуется)» в списках типа доступа и протокола — для «Интернета». */
    private fun updateAccessLabels() {
        val internet = netInternet.isChecked
        val accPos = if (::access.isInitialized) access.selectedItemPosition.coerceAtLeast(0) else 0
        val protoPos = if (::protocol.isInitialized) protocol.selectedItemPosition.coerceAtLeast(0) else 0
        val sshPos = sshAuthPos()
        val rsshPos = rsshAuthPos()
        val prevLoading = loading
        loading = true
        access.adapter = AppTheme.spinnerAdapter(
            this,
            if (internet) listOf("FTP", "FTPS", getString(R.string.edit_sftp_rec)) else listOf("FTP", "FTPS", "SFTP")
        )
        protocol.adapter = AppTheme.spinnerAdapter(
            this,
            if (internet) listOf(getString(R.string.edit_proto_daemon), getString(R.string.edit_rssh_rec)) else listOf(getString(R.string.edit_proto_daemon), "Rsync (SSH)")
        )
        // Спиннеры входов SSH — только в раздутых блоках; остальные возьмут список при раздувании.
        vSsh?.let { v ->
            val a = v.findViewById<Spinner>(R.id.edit_ssh_auth)
            a.adapter = AppTheme.spinnerAdapter(this, sshAuthItems())
            a.setSelection(sshPos)
            selSshAuth = a.selectedItemPosition
        }
        vRssh?.let { v ->
            val a = v.findViewById<Spinner>(R.id.edit_rssh_auth)
            a.adapter = AppTheme.spinnerAdapter(this, sshAuthItems())
            a.setSelection(rsshPos)
            selRsshAuth = a.selectedItemPosition
        }
        access.setSelection(accPos)
        protocol.setSelection(protoPos)
        selAccess = accPos
        selProtocol = protoPos
        if (vSsh == null) selSshAuth = sshPos
        if (vRssh == null) selRsshAuth = rsshPos
        loading = prevLoading
        updateRsyncAuthUi()
        updateSshAuthUi()
        updateRsshAuthUi()
    }

    /** Пункты списка входа SSH: в интернете ключ помечен «(рекомендуется)». */
    private fun sshAuthItems(): List<String> {
        val internet = netInternet.isChecked
        return listOf(
            getString(if (internet) R.string.edit_key_rec else R.string.key_default_name),
            getString(R.string.common_password)
        )
    }

    /** Положение спиннера входа SSH-обзора: из поля, если блок раздут, иначе из модели. */
    private fun sshAuthPos(): Int = if (vSsh != null) sshAuth.selectedItemPosition.coerceAtLeast(0)
        else if (slotModel.sshAuth == SshAuth.PASSWORD) 1 else 0

    /** Положение спиннера входа rsync через SSH. */
    private fun rsshAuthPos(): Int = if (vRssh != null) rsshAuth.selectedItemPosition.coerceAtLeast(0)
        else if (slotModel.rsyncSshAuth == SshAuth.PASSWORD) 1 else 0

    /** Положение спиннера входа rsync-демона (0 — логин, 1 — анонимно). */
    private fun rsyncAuthPos(): Int = if (vRsyncAuth != null) rsyncAuth.selectedItemPosition.coerceAtLeast(0)
        else if (slotModel.rsyncAuth == RsyncAuth.ANONYMOUS) 1 else 0

    /** Галочка «взять логин и порт из SFTP-обзора»: из поля, если блок раздут, иначе из модели. */
    private fun rsshLoginChecked(): Boolean = if (vRssh != null) rsyncBrowseLogin.isChecked
        else slotModel.rsyncSshUseBrowseLogin

    /** Галочка «взять ключ/пароль из SFTP-обзора». */
    private fun rsshAuthChecked(): Boolean = if (vRssh != null) rsyncBrowseAuth.isChecked
        else slotModel.rsyncSshUseBrowseAuth

    /** Введённый порт FTP, если блок раздут; иначе — порт из состояния. */
    private fun typedFtpPort(): Int = if (vFtpAuth != null) ftpPort.text.toString().trim().toIntOrNull() ?: 21
        else if (state.currentAccess == 0) state.plainPort else state.securePort

    /** Строка-сводка спойлера «Парольная фраза ключа». */
    private fun passPhraseSummary(t: CharSequence?): String {
        val v = t?.toString()
        return getString(
            when (ProfileVisibility.passPhrase(v, PASS_MASK)) {
                ProfileVisibility.Phrase.NONE -> R.string.edit_pass_none
                ProfileVisibility.Phrase.KEPT -> R.string.edit_pass_kept
                ProfileVisibility.Phrase.SET -> R.string.edit_pass_set
            }
        )
    }

    private fun updatePassPhraseSummaries() {
        if (vSsh != null) sshKeyPassSummary.text = passPhraseSummary(sshKeyPass.text)
        if (vRssh != null) rsshKeyPassSummary.text = passPhraseSummary(rsshKeyPass.text)
    }

    /** SFTP-поля видны только для SFTP и только в сетевых направлениях; FTP-поля — для FTP/FTPS. */
    private fun updateAccessUi() {
        if (loading) return
        updateExtraUi()
    }

    /**
     * Пометка об обмене ключами SSH: что доступно на устройстве и что выбрал сервер
     * при последнем подключении. Итог пробы приходит из фонового потока.
     */
    private fun updateSshKexNotes() {
        if (vSsh == null) return
        val browse = SshConfig.browse(profile)
        val rsync = SshConfig.rsync(profile)
        sshKexNote.text = kexNote(browse.host, browse.port)
        rsshKexNote.text = kexNote(rsync.host, rsync.port)
    }

    private fun kexNote(host: String, port: Int): CharSequence {
        // Пока идёт проба, известен только итог проб и подсказка о будущем выборе;
        // после пробы и первого подключения показывается выбранный сервером обмен.
        val last = SshKex.last(this, profile.id, host, port)
        if (last == null) {
            if (SshKex.available() == null) {
                SshKex.probe {
                    if (!isFinishing && !isDestroyed) updateSshKexNotes()
                }
            }
            return getString(R.string.ssh_kex_unknown)
        }
        return when (last) {
            SshKex.HYBRID -> getString(R.string.ssh_kex_hybrid)
            SshKex.SNTRUP, SshKex.SNTRUP_OPENSSH -> getString(R.string.ssh_kex_sntrup, last)
            else -> getString(R.string.ssh_kex_classic)
        }
    }

    /** Видимость полей в зависимости от направления, типа доступа, протокола и галочек SSH для rsync. */
    private fun updateExtraUi() {
        if (loading) return
        val serverVisible = selectedDir() != Direction.LOCAL
        val plan = ProfileVisibility.plan(
            serverVisible = serverVisible,
            access = state.currentAccess,
            protocolPos = protocol.selectedItemPosition,
            rsshLoginChecked = rsshLoginChecked(),
            rsshAuthChecked = rsshAuthChecked()
        )
        val sftp = plan.sshBlock

        showBlock(binding.stubFtpAuth, vFtpAuth, plan.ftpAuth) { ftpAuthBlock }
        // Спойлер сертификата — только для FTPS; предупреждение о незашифрованном FTP — для FTP.
        vFtpAuth?.let { v ->
            v.findViewById<View>(R.id.ftp_cert_spoiler).visibility =
                if (plan.ftpCert) View.VISIBLE else View.GONE
        }
        InfoTipUi.setVisible(ftpCompat, plan.ftpCompatTip)
        accessFtpNote.visibility = if (plan.ftpPlainNote) View.VISIBLE else View.GONE
        updateFtpCertUi()
        updateFtpsTlsNote(HostSpec.bare(host.text.toString()))
        showBlock(binding.stubSsh, vSsh, plan.sshBlock) { sshBlock }
        blockProtocol.visibility = if (plan.protocolBlock) View.VISIBLE else View.GONE
        showBlock(binding.stubRsyncAuth, vRsyncAuth, plan.rsyncAuthBlock) { rsyncAuthBlock }
        showBlock(binding.stubRsyncSsh, vRssh, plan.rsshBlock) { rsshBlock }

        vRssh?.let { v ->
            // Галочки «взять из SFTP-обзора» имеют смысл, только когда обзор идёт по SFTP.
            InfoTipUi.setVisible(v.findViewById(R.id.rsync_browse_login), plan.browseChecks)
            InfoTipUi.setVisible(v.findViewById(R.id.rsync_browse_auth), plan.browseChecks)
            v.findViewById<View>(R.id.block_rssh_login).visibility = if (plan.rsshLogin) View.VISIBLE else View.GONE
            v.findViewById<View>(R.id.block_rssh_auth).visibility = if (plan.rsshAuth) View.VISIBLE else View.GONE
            v.findViewById<View>(R.id.rssh_hostkey_spoiler).visibility = if (plan.rsshHostKey) View.VISIBLE else View.GONE
        }

        // Спойлер опытных настроек: корни путей и путь к rsync.
        showBlock(binding.stubAdvanced, vAdvanced, plan.advanced) { advancedBlock }
        vAdvanced?.let { v ->
            setVisible3(v, R.id.label_ssh_root, R.id.edit_ssh_root, R.id.ssh_root_note, plan.sshRoot)
            setVisible3(v, R.id.label_rssh_root, R.id.edit_rssh_root, R.id.rssh_root_note, plan.rsshRoot)
            setVisible3(v, R.id.label_remote_rsync, R.id.edit_rsync_remote_path, R.id.rsync_path_preview, plan.remoteRsync)
        }

        updateSshAuthUi()
        updateRsshAuthUi()
        updatePassNotes()
    }

    /** Видимость трёх полей блока разом: подпись, поле, примечание. */
    private fun setVisible3(root: View, idLabel: Int, idField: Int, idNote: Int, visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        root.findViewById<View>(idLabel).visibility = v
        root.findViewById<View>(idField).visibility = v
        root.findViewById<View>(idNote).visibility = v
    }

    /**
     * Показывает или прячет блок формы. Нераздутый блок — это его ViewStub: прячем сам
     * ViewStub, а видимый блок раздувается (ensure).
     */
    private inline fun showBlock(stub: ViewStub, inflated: View?, visible: Boolean, ensure: () -> View) {
        if (visible) {
            ensure().visibility = View.VISIBLE
        } else {
            (inflated ?: stub).visibility = View.GONE
        }
    }

    /** Блок «Синхронизация по расписанию»: выбор общего расписания или своего, строки своего. */
    private fun updateScheduleUi() {
        if (!::schedOwnBlock.isInitialized) return
        val enabled = schedEnabledCheck.isChecked
        val own = schedModeOwn.isChecked
        val ui = ProfileVisibility.scheduleUi(isFollower(), enabled, own)
        schedAfterLeader.visibility = if (ui.afterLeader) View.VISIBLE else View.GONE
        schedModeGroup.visibility = if (ui.modeGroup) View.VISIBLE else View.GONE
        schedOwnBlock.visibility = if (ui.ownBlock) View.VISIBLE else View.GONE
        when (ProfileVisibility.scheduleNote(
            follower = isFollower(),
            enabled = enabled,
            own = own,
            afterLeader = schedAfterLeader.isChecked,
            generalEnabled = AppSettings.scheduleEnabled(this)
        )) {
            ProfileVisibility.SchedNote.LINKED_AFTER -> schedNote.text = getString(R.string.edit_sched_after)
            ProfileVisibility.SchedNote.LINKED_OFF -> schedNote.text = getString(R.string.edit_sched_linked_off)
            ProfileVisibility.SchedNote.OFF -> schedNote.text = getString(R.string.edit_sched_off)
            ProfileVisibility.SchedNote.OWN -> schedNote.text = getString(R.string.edit_sched_own)
            ProfileVisibility.SchedNote.GENERAL_OFF -> schedNote.text = getString(R.string.edit_sched_general_off)
            ProfileVisibility.SchedNote.GENERAL -> schedNote.text = getString(
                R.string.edit_sched_general,
                Schedule.describeRow(this, ScheduleAlarm.generalRow(this))
            )
        }
        if (enabled && own) {
            ScheduleEditorUi.build(this, schedRowsBox, state.schedRows) {
                markDirty()
                updateScheduleUi()
            }
        } else {
            schedRowsBox.removeAllViews()
        }
    }

    /** Напоминание под полем пароля SSH: в интернете ключ безопаснее. */
    private fun updatePassNotes() {
        val internet = netInternet.isChecked
        val access = state.currentAccess
        if (vSsh != null) {
            sshPassNote.visibility =
                if (ProfileVisibility.sshPassNote(internet, access, sshAuthPos())) View.VISIBLE else View.GONE
        }
        if (vRssh != null) {
            val passNote = ProfileVisibility.rsshPassNote(internet, access, rsshAuthPos(), rsshAuthChecked())
            rsshPassNote.visibility = if (passNote) View.VISIBLE else View.GONE
        }
    }

    private fun updateRsshAuthUi() {
        if (vRssh == null) return
        val byKey = ProfileVisibility.byKey(rsshAuthPos())
        blockRsshKey.visibility = if (byKey) View.VISIBLE else View.GONE
        blockRsshPass.visibility = if (byKey) View.GONE else View.VISIBLE
        updatePassNotes()
    }

    private fun updateRsshKeyLabel() {
        if (vRssh == null) return
        val key = if (state.selectedRsshKeyId.isEmpty()) null else SshKeys.get(this, state.selectedRsshKeyId)
        rsshKeyView.text = if (key != null) key.name + " (" + key.type + ")"
        else getString(if (state.selectedRsshKeyId.isNotEmpty()) R.string.edit_key_not_found else R.string.profile_ssh_key_none)
    }

    private fun updateRsshHostKeyUi() {
        if (vRssh == null) return
        val h = HostSpec.bare(host.text.toString())
        if (h.isEmpty()) {
            rsshHostKeyState.text = getString(R.string.edit_host_empty)
            rsshHostKeySummary.text = getString(R.string.edit_host_empty)
            rsshHostKeyReset.visibility = View.GONE
            return
        }
        val port = rsshPort.text.toString().trim().toIntOrNull() ?: 22
        val known = SshKnownHosts.get(this, h, port)
        if (known == null) {
            rsshHostKeyState.text = getString(R.string.edit_host_unchecked)
            rsshHostKeyReset.visibility = View.GONE
        } else {
            rsshHostKeyState.text = getString(R.string.edit_host_trusted, known.fingerprint, known.type)
            rsshHostKeyReset.visibility = View.VISIBLE
        }
        rsshHostKeySummary.text = rsshHostKeyState.text
    }

    /** Вход в rsync-демон: анонимно — логин неактивен и не отправляется, пароль не нужен. */
    private fun updateRsyncAuthUi() {
        if (vRsyncAuth == null) return
        val anon = ProfileVisibility.rsyncAnonymous(rsyncAuthPos())
        rsyncUser.isEnabled = !anon
        rsyncUser.alpha = if (anon) 0.4f else 1f
        blockRsyncPass.visibility = if (anon) View.GONE else View.VISIBLE
        rsyncAnonNote.visibility = if (anon) View.VISIBLE else View.GONE
    }

    private fun updateSshAuthUi() {
        if (vSsh == null) return
        val byKey = ProfileVisibility.byKey(sshAuthPos())
        blockSshKey.visibility = if (byKey) View.VISIBLE else View.GONE
        blockSshPass.visibility = if (byKey) View.GONE else View.VISIBLE
        updatePassNotes()
        updateSshKexNotes()
    }

    private fun updateKeyLabel() {
        if (vSsh == null) return
        val key = if (state.selectedSshKeyId.isEmpty()) null else SshKeys.get(this, state.selectedSshKeyId)
        sshKeyView.text = if (key != null) key.name + " (" + key.type + ")"
        else getString(if (state.selectedSshKeyId.isNotEmpty()) R.string.edit_key_not_found else R.string.profile_ssh_key_none)
    }

    private fun updateHostKeyUi() {
        if (vSsh == null) return
        val h = HostSpec.bare(host.text.toString())
        if (h.isEmpty()) {
            sshHostKeyState.text = getString(R.string.edit_host_empty)
            sshHostKeySummary.text = getString(R.string.edit_host_empty)
            sshHostKeyReset.visibility = View.GONE
            return
        }
        val port = sshPort.text.toString().trim().toIntOrNull() ?: 22
        val known = SshKnownHosts.get(this, h, port)
        if (known == null) {
            sshHostKeyState.text = getString(R.string.edit_host_unchecked)
            sshHostKeyReset.visibility = View.GONE
        } else {
            sshHostKeyState.text = getString(R.string.edit_host_trusted, known.fingerprint, known.type)
            sshHostKeyReset.visibility = View.VISIBLE
        }
        sshHostKeySummary.text = sshHostKeyState.text
    }

    /** Спойлер «Сертификат сервера (FTPS)»: состояние доверия и сброс. */
    private fun updateFtpCertUi() {
        if (vFtpAuth == null) return
        val h = HostSpec.bare(host.text.toString())
        if (h.isEmpty()) {
            ftpCertState.text = getString(R.string.edit_host_empty)
            ftpCertSummary.text = getString(R.string.edit_host_empty)
            ftpCertReset.visibility = View.GONE
            return
        }
        if (state.currentFtpFingerprint.isEmpty()) {
            ftpCertState.text = getString(R.string.edit_host_unchecked)
            ftpCertReset.visibility = View.GONE
        } else {
            ftpCertState.text = getString(R.string.edit_cert_trusted, state.currentFtpFingerprint)
            ftpCertReset.visibility = View.VISIBLE
        }
        ftpCertSummary.text = ftpCertState.text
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
    private fun updateFtpsTlsNote(hostValue: String) {
        if (!::ftpTlsNote.isInitialized) return
        if (state.currentAccess != 1 || hostValue.isEmpty()) {
            ftpTlsNote.visibility = View.GONE
            return
        }
        val typed = typedFtpPort()
        val port = if (state.currentAccess == 1) typed else state.securePort
        val protocol = if (hostValue.isEmpty() || port <= 0) null
            else FtpTls.last(this, profile.id, hostValue, port)
        if (protocol.isNullOrEmpty()) {
            ftpTlsNote.visibility = View.GONE
            return
        }
        val legacy = FtpTls.isLegacy(protocol)
        val compat = ::ftpCompat.isInitialized && ftpCompat.isChecked
        if (legacy != compat) {
            ftpTlsNote.visibility = View.GONE
            return
        }
        val pal = AppTheme.palette()
        val version = FtpTls.shortVersion(protocol)
        ftpTlsNote.text = when {
            legacy -> getString(R.string.ftp_tls_legacy, version)
            version == "1.3" -> getString(R.string.ftp_tls_note13)
            else -> getString(R.string.ftp_tls_note, version)
        }
        // Устаревшие версии — предупреждение цветом, современные — зелёным.
        ftpTlsNote.setTextColor(if (legacy) pal.warn else pal.ok)
        ftpTlsNote.visibility = View.VISIBLE
    }

    // ---------- Доверие серверу: сброс подтверждения ----------

    /** Сброс доверия к ключу сервера обзора SFTP. */
    private fun confirmResetHostKey() {
        val h = HostSpec.bare(host.text.toString())
        if (h.isEmpty()) return
        val port = if (vSsh != null) sshPort.text.toString().trim().toIntOrNull() ?: 22 else slotModel.sshPort
        ThemedDialog.Builder(this)
            .setTitle(R.string.edit_reset_trust_title)
            .setMessage(getString(R.string.edit_reset_host_msg, h, port))
            .setPositiveButton(R.string.common_reset) { _, _ ->
                SshKnownHosts.forget(this, h, port)
                updateHostKeyUi()
                Toast.makeText(this, getString(R.string.edit_trust_reset), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /** Сброс доверия к ключу сервера rsync через SSH. */
    private fun confirmResetRsshHostKey() {
        val h = HostSpec.bare(host.text.toString())
        if (h.isEmpty()) return
        val port = if (vRssh != null) rsshPort.text.toString().trim().toIntOrNull() ?: 22 else slotModel.rsyncSshPort
        ThemedDialog.Builder(this)
            .setTitle(R.string.edit_reset_trust_title)
            .setMessage(getString(R.string.edit_reset_host_msg, h, port))
            .setPositiveButton(R.string.common_reset) { _, _ ->
                SshKnownHosts.forget(this, h, port)
                updateRsshHostKeyUi()
                updateHostKeyUi()
                Toast.makeText(this, getString(R.string.edit_trust_reset), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /** Сброс доверия к сертификату сервера FTPS. */
    private fun confirmResetFtpCert() {
        val h = HostSpec.bare(host.text.toString())
        if (h.isEmpty()) return
        ThemedDialog.Builder(this)
            .setTitle(R.string.edit_reset_trust_title)
            .setMessage(getString(R.string.edit_reset_cert_msg, h))
            .setPositiveButton(R.string.common_reset) { _, _ ->
                state.currentFtpFingerprint = ""
                updateFtpCertUi()
                markDirty()
                Toast.makeText(this, getString(R.string.edit_trust_reset_ftp), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /** Ставит выбранный ключ в то подключение, для которого открывали список/импорт/создание. */
    private fun applyPickedKey(rsync: Boolean, key: SshKey) {
        markDirty()
        if (rsync) {
            state.selectedRsshKeyId = key.id
            updateRsshKeyLabel()
            if (vRssh != null && Secrets.hasKeyPassphrase(this, key.id)) {
                rsshKeyPass.setText(PASS_MASK)
                rsshKeyPass.hint = getString(R.string.edit_passphrase_saved)
                expandSpoiler(rsshKeyPassHeader, rsshKeyPassBody)
            }
        } else {
            state.selectedSshKeyId = key.id
            updateKeyLabel()
            if (vSsh != null && Secrets.hasKeyPassphrase(this, key.id)) {
                sshKeyPass.setText(PASS_MASK)
                sshKeyPass.hint = getString(R.string.edit_passphrase_saved)
                expandSpoiler(sshKeyPassHeader, sshKeyPassBody)
            }
        }
    }

    /** Ключ удалён: убираем его из выбранных и обновляем подписи. */
    private fun onKeyDeleted(key: SshKey) {
        if (state.selectedSshKeyId == key.id) state.selectedSshKeyId = ""
        if (state.selectedRsshKeyId == key.id) state.selectedRsshKeyId = ""
        updateKeyLabel()
        updateRsshKeyLabel()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SshKeySection.REQ_KEY_IMPORT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            keySection.onFileChosen(uri)
        }
    }

    /** Правка формы: поля, переключатели и расписание помечают форму изменённой. */
    private fun markDirty() {
        if (initialized && !loading) state.dirty = true
    }

    /**
     * Пишет текст в поле самой формой (не пользователем): на время записи слушатели
     * не считают это правкой. Одинаковый текст не переписывается.
     */
    private fun setTextQuiet(field: EditText, text: CharSequence) {
        if (field.text.toString() == text.toString()) return
        val prev = loading
        loading = true
        field.setText(text)
        loading = prev
    }

    private fun hasChanges(): Boolean = initialized && state.dirty

    /** Крестик и «Назад»: если были правки — спросить, сохранить ли. */
    private fun closeWithCheck() {
        if (!initialized || !hasChanges()) {
            finish()
            return
        }
        ThemedDialog.Builder(this)
            .setMessage(R.string.edit_changes_msg)
            .setPositiveButton(R.string.common_save) { _, _ -> save() }
            .setNegativeButton(R.string.edit_dont_save) { _, _ -> finish() }
            .setNeutralButton(R.string.common_cancel, null)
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
        labelDest.text = getString(if (fromServer || local) R.string.edit_dest_device else R.string.edit_dest_server)
        labelSource.text = getString(when {
            isFollower() -> R.string.edit_source_follower
            fromServer -> R.string.edit_source_server
            else -> R.string.edit_source_device
        })
        // У связанного профиля источник — назначение ведущего: показать и не давать менять.
        source.isEnabled = !isFollower()
        source.alpha = if (isFollower()) 0.55f else 1f
        binding.browseSource.visibility = if (isFollower()) View.GONE else View.VISIBLE
        if (isFollower()) setTextQuiet(source, leaderDestination())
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
            val leaderName = leader?.name?.ifBlank { getString(R.string.ssh_no_name) } ?: getString(R.string.link_deleted)
            linkNamePrefix.visibility = View.VISIBLE
            linkNamePrefix.text = getString(R.string.edit_link_prefix, leaderName)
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
    private fun encryptAllowed(): Boolean =
        ProfileForm.encryptAllowed(isFollower(), Links.followerOf(profile.id) != null, selectedDir())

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
            .setTitle(R.string.edit_delete_plain_title)
            .setMessage(R.string.edit_delete_plain_msg)
            .setNegativeButton(R.string.common_cancel) { _, _ ->
                deletePlain.isChecked = false
            }
            .setPositiveButton(R.string.browser_got_it) { _, _ ->
                updateEncryptUi()
                markDirty()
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
        val transitBase = getString(R.string.main_transit_base)
        val names = ProfileStore.all().map { it.name }.toHashSet()
        while (names.contains("$transitBase $n")) n++
        val follower = Profile(
            id = ProfileStore.newId(),
            name = "$transitBase $n",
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
        Toast.makeText(this, getString(R.string.edit_linked_created), Toast.LENGTH_SHORT).show()
        startActivity(
            Intent(this, EditProfileActivity::class.java)
                .putExtra(EditProfileActivity.EXTRA_ID, follower.id)
        )
        finish()
    }

    private fun showMenu() {
        val items = ArrayList<String>()
        // Архив мог остаться и при выключенном шифровании — пункт зависит только от путей профиля.
        if (RestoreRunner.candidates(profile).isNotEmpty()) items.add(getString(R.string.menu_restore))
        val itemToggle = getString(if (profile.active) R.string.menu_deactivate else R.string.menu_activate)
        items.add(itemToggle)
        val itemResetInactive = getString(R.string.edit_menu_reset_inactive)
        items.add(itemResetInactive)
        val itemDelete = getString(R.string.menu_delete)
        items.add(itemDelete)
        ThemedDialog.Builder(this)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    getString(R.string.menu_restore) -> openRestore()
                    itemToggle -> toggleActive()
                    itemResetInactive -> confirmResetInactive()
                    itemDelete -> confirmDeleteProfile()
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
                .setTitle(R.string.main_delete_title)
                .setMessage(getString(R.string.edit_delete_msg_linked, Links.title(profile)))
                .setNegativeButton(R.string.common_cancel, null)
                .setNeutralButton(R.string.main_delete_unlink) { _, _ -> doDeleteProfile(follower, false) }
                .setPositiveButton(R.string.main_delete_both) { _, _ -> doDeleteProfile(follower, true) }
                .show()
            return
        }
        ThemedDialog.Builder(this)
            .setMessage(getString(R.string.edit_delete_msg, profile.name))
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.main_delete) { _, _ -> doDeleteProfile(null, false) }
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
        if (key == Profile.SLOT_LOCAL) return getString(R.string.edit_dir_local)
        val dir = when (key.substringBefore('/')) {
            Direction.FROM_SERVER -> getString(R.string.edit_dir_from_server)
            else -> getString(R.string.edit_dir_to_server)
        }
        val net = when (key.substringAfter('/', "")) {
            Network.INTERNET -> getString(R.string.profile_net_internet)
            else -> getString(R.string.profile_net_lan)
        }
        return "$dir · $net"
    }

    private fun confirmResetInactive() {
        val others = ProfileSlots.inactiveKeys(
            state.curKey, profile.slots.keys, state.sessionSlots.keys, state.touchedSlots
        )
        if (others.isEmpty()) {
            Toast.makeText(this, getString(R.string.edit_no_inactive), Toast.LENGTH_SHORT).show()
            return
        }
        val list = others.joinToString("\n• ", prefix = "• ") { slotLabel(it) }
        ThemedDialog.Builder(this)
            .setTitle(R.string.edit_reset_inactive_title)
            .setMessage(getString(R.string.edit_reset_inactive_msg, list, slotLabel(state.curKey)))
            .setPositiveButton(R.string.common_reset) { _, _ -> performResetInactive() }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /** Оставляет в профиле настройки только текущего экрана и сразу сохраняет профиль. */
    private fun performResetInactive() {
        state.sessionSlots.clear()
        state.touchedSlots.clear()
        state.existingKeys.clear()
        state.existingKeys.add(state.curKey)
        state.sessionSlots[state.curKey] = captureSlot()
        persist()
        Toast.makeText(this, getString(R.string.edit_inactive_reset), Toast.LENGTH_SHORT).show()
    }

    private fun editOptions() {
        val current = ProfileForm.options(optionsView.text.toString())
        RsyncOptionsDialog.show(this, current) { result ->
            optionsView.setText(result.joinToString(" "))
            profile.options = result
            if (result.contains("--delete") && !profile.deleteWarned) {
                profile.deleteWarned = true
                ThemedDialog.Builder(this)
                    .setTitle(R.string.edit_warn_title)
                    .setMessage(R.string.edit_delete_warn)
                    .setPositiveButton(R.string.browser_got_it, null)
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
            .setTitle(R.string.edit_gone_title)
            .setMessage(R.string.edit_gone_msg)
            .setPositiveButton(R.string.browser_got_it) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun save() {
        if (!stillStored()) {
            warnGone()
            return
        }
        val encOn = encryptAllowed() && encryptCheck.isChecked
        val shown = encPass.text.toString()
        val kept = shown == PASS_MASK && Secrets.hasEncPassword(this, profile.id)
        val errs = ProfileValidator.errors(name.text.toString(), encOn, shown, kept)
        if (ProfileValidator.Error.NAME_EMPTY in errs) {
            Toast.makeText(this, getString(R.string.edit_name_empty), Toast.LENGTH_SHORT).show()
            return
        }
        if (ProfileValidator.Error.ENC_PASS_SHORT in errs) {
            Toast.makeText(this, getString(R.string.edit_enc_pass_short), Toast.LENGTH_SHORT).show()
            return
        }
        if (ProfileValidator.sshPassWarn(netInternet.isChecked, usesSshPassword(), profile.sshPassWarned)) {
            profile.sshPassWarned = true
            Toast.makeText(
                this,
                getString(R.string.edit_ssh_pass_warn),
                Toast.LENGTH_LONG
            ).show()
        }
        persist()
        Toast.makeText(this, getString(R.string.edit_saved), Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Используется ли где-либо в профиле вход по паролю SSH. */
    private fun usesSshPassword(): Boolean = ProfileForm.usesSshPassword(
        sftpAccess = state.currentAccess == 2,
        sshPassword = sshAuthPos() == 1,
        protocolSsh = protocol.selectedItemPosition == 1,
        useBrowseAuth = rsshAuthChecked(),
        rsyncAuthPassword = rsshAuthPos() == 1
    )

    /** Меню ⋮: деактивация/активация профиля и удаление. */
    private fun toggleActive() {
        ProfileStore.setActiveWithFollower(profile, !profile.active)
        Toast.makeText(
            this,
            getString(if (profile.active) R.string.main_profile_on else R.string.main_profile_off),
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Собирает значения формы в слот текущего экрана. */
    /** Переносит значения раздутых блоков в slotModel; нераздутые уже в нём. */
    private fun captureBlocks() {
        if (vFtpAuth != null) {
            val typed = typedFtpPort()
            slotModel.ftpUser = ftpUser.text.toString().trim()
            slotModel.ftpPort = if (state.currentAccess == 0) typed else state.plainPort
            slotModel.ftpsPort = if (state.currentAccess == 1) typed else state.securePort
            slotModel.ftpCompatTls = ftpCompat.isChecked
        }
        if (vSsh != null) {
            slotModel.sshPort = sshPort.text.toString().trim().toIntOrNull() ?: 22
            slotModel.sshUser = sshUser.text.toString().trim()
            slotModel.sshAuth = if (sshAuthPos() == 1) SshAuth.PASSWORD else SshAuth.KEY
            slotModel.sshKeyId = state.selectedSshKeyId
        }
        if (vRsyncAuth != null) {
            val anon = ProfileVisibility.rsyncAnonymous(rsyncAuthPos())
            slotModel.port = rsyncPort.text.toString().trim().toIntOrNull() ?: 873
            slotModel.rsyncUser = if (anon) "" else rsyncUser.text.toString().trim()
            slotModel.rsyncAuth = if (anon) RsyncAuth.ANONYMOUS else RsyncAuth.LOGIN
        }
        if (vRssh != null) {
            slotModel.rsyncSshUseBrowseLogin = rsyncBrowseLogin.isChecked
            slotModel.rsyncSshUseBrowseAuth = rsyncBrowseAuth.isChecked
            slotModel.rsyncSshPort = rsshPort.text.toString().trim().toIntOrNull() ?: 22
            slotModel.rsyncSshUser = rsshUser.text.toString().trim()
            slotModel.rsyncSshAuth = if (rsshAuthPos() == 1) SshAuth.PASSWORD else SshAuth.KEY
            slotModel.rsyncSshKeyId = state.selectedRsshKeyId
        }
        if (vAdvanced != null) {
            slotModel.sshRoot = SshPaths.normalize(sshRootEdit.text.toString())
            slotModel.rsyncSshRoot = SshPaths.normalize(rsshRootEdit.text.toString())
            slotModel.sshRsyncPath = ProfileForm.sshRsyncPath(rsyncRemotePath.text.toString().trim())
        }
    }

    /** Значения формы: поля экрана, раздутые блоки и slotModel (для нераздутых). */
    private fun captureSlot(): ProfileSlot {
        captureBlocks()
        val m = slotModel
        val acc = when (state.currentAccess) {
            0 -> Access.FTP
            2 -> Access.SFTP
            else -> Access.FTPS
        }
        val typedFtp = typedFtpPort()
        m.host = HostSpec.bare(host.text.toString())
        m.ftpPort = if (state.currentAccess == 0) typedFtp else state.plainPort
        m.ftpsPort = if (state.currentAccess == 1) typedFtp else state.securePort
        m.ftpSecure = acc == Access.FTPS
        m.ftpCompatTls = ftpCompat.isChecked
        m.access = acc
        m.protocol = if (protocol.selectedItemPosition == 1) Protocol.SSH else Protocol.DAEMON
        m.sshKeyId = state.selectedSshKeyId
        m.rsyncSshKeyId = state.selectedRsshKeyId
        m.ftpFingerprint = state.currentFtpFingerprint
        m.sources = if (isFollower()) emptyList() else ProfileForm.sources(source.text.toString())
        m.destination = destination.text.toString().trim()
        return m.copy()
    }

    /** Показывает в полях сохранённый слот (или умолчания нового экрана). */
    private fun applySlot(slot: ProfileSlot) {
        slotModel = slot.copy()
        host.setText(slot.host)
        state.plainPort = slot.ftpPort
        state.securePort = slot.ftpsPort
        state.currentAccess = when (slot.access) {
            Access.FTP -> 0
            Access.SFTP -> 2
            else -> 1
        }
        access.setSelection(state.currentAccess)
        selAccess = state.currentAccess
        state.selectedSshKeyId = slot.sshKeyId
        state.selectedRsshKeyId = slot.rsyncSshKeyId
        state.currentFtpFingerprint = slot.ftpFingerprint
        protocol.setSelection(if (slot.protocol == Protocol.SSH) 1 else 0)
        selProtocol = protocol.selectedItemPosition
        ftpCompat.isChecked = slot.ftpCompatTls
        source.setText(if (isFollower()) leaderDestination() else slot.sources.joinToString("\n"))
        destination.setText(slot.destination)
        // Раздутые блоки получают значения сразу; нераздутые возьмут их из slotModel
        // при раздувании (bind… → fill…).
        fillFtpAuth()
        fillSsh()
        fillRsyncAuth()
        fillRssh()
        fillAdvanced()
        updateRsyncAuthUi()
    }

    /**
     * Пароли и парольные фразы общие для профиля: показываем звёздочки, если они сохранены.
     * Введённое значение (не пустое и не маска) не затираем — его сохранит [persist]:
     * иначе раздувание другого блока или переключение вкладки теряло бы набранный пароль.
     */
    private fun setSecretMasks() {
        if (vSsh != null) {
            showSecret(
                sshKeyPass,
                state.selectedSshKeyId.isNotEmpty() && Secrets.hasKeyPassphrase(this, state.selectedSshKeyId),
                R.string.edit_passphrase_saved
            )
            showSecret(sshPass, Secrets.hasSshPassword(this, profile.id), R.string.edit_pass_saved)
        }
        if (vRssh != null) {
            showSecret(
                rsshKeyPass,
                state.selectedRsshKeyId.isNotEmpty() && Secrets.hasKeyPassphrase(this, state.selectedRsshKeyId),
                R.string.edit_passphrase_saved
            )
            showSecret(rsshPass, Secrets.hasRsyncSshPassword(this, profile.id), R.string.edit_pass_saved)
        }
        if (vFtpAuth != null) {
            showSecret(ftpPass, Secrets.hasFtpPassword(this, profile.id), R.string.edit_pass_saved)
        }
        if (vRsyncAuth != null) {
            showSecret(rsyncPass, Secrets.hasRsyncPassword(this, profile.id), R.string.edit_pass_saved)
        }
    }

    /**
     * Маска в поле пароля, если пароль сохранён ([saved]), иначе пусто и подсказка снята.
     * Поле с введённым пользователем значением (не пустое и не маска) не меняется.
     */
    private fun showSecret(field: EditText, saved: Boolean, savedHint: Int) {
        val cur = field.text.toString()
        if (cur.isNotEmpty() && cur != PASS_MASK) return
        if (saved) {
            field.setText(PASS_MASK)
            field.hint = getString(savedHint)
        } else {
            field.setText("")
            field.hint = null
        }
    }

    // ---------- Заполнение блоков из slotModel ----------

    private fun fillFtpAuth() {
        if (vFtpAuth == null) return
        ftpPort.setText(num(if (state.currentAccess == 1) state.securePort else state.plainPort))
        ftpUser.setText(slotModel.ftpUser)
        setSecretMasks()
        updateFtpCertUi()
    }

    private fun fillSsh() {
        if (vSsh == null) return
        sshPort.setText(num(slotModel.sshPort))
        sshUser.setText(slotModel.sshUser)
        sshAuth.setSelection(if (slotModel.sshAuth == SshAuth.PASSWORD) 1 else 0)
        selSshAuth = sshAuth.selectedItemPosition
        setSecretMasks()
        updateKeyLabel()
        updateSshAuthUi()
        updateHostKeyUi()
    }

    private fun fillRsyncAuth() {
        if (vRsyncAuth == null) return
        rsyncPort.setText(num(slotModel.port))
        rsyncUser.setText(if (slotModel.rsyncAuth == RsyncAuth.ANONYMOUS) "" else slotModel.rsyncUser)
        rsyncAuth.setSelection(if (slotModel.rsyncAuth == RsyncAuth.ANONYMOUS) 1 else 0)
        selRsyncAuth = rsyncAuth.selectedItemPosition
        setSecretMasks()
        updateRsyncAuthUi()
    }

    private fun fillRssh() {
        if (vRssh == null) return
        rsyncBrowseLogin.isChecked = slotModel.rsyncSshUseBrowseLogin
        rsyncBrowseAuth.isChecked = slotModel.rsyncSshUseBrowseAuth
        rsshPort.setText(num(slotModel.rsyncSshPort))
        rsshUser.setText(slotModel.rsyncSshUser)
        rsshAuth.setSelection(if (slotModel.rsyncSshAuth == SshAuth.PASSWORD) 1 else 0)
        selRsshAuth = rsshAuth.selectedItemPosition
        setSecretMasks()
        updateRsshKeyLabel()
        updateRsshAuthUi()
        updateRsshHostKeyUi()
    }

    private fun fillAdvanced() {
        if (vAdvanced == null) return
        sshRootEdit.setText(slotModel.sshRoot.ifEmpty { "/" })
        rsshRootEdit.setText(slotModel.rsyncSshRoot.ifEmpty { "/" })
        rsyncRemotePath.setText(ProfileForm.sshRsyncPath(slotModel.sshRsyncPath))
    }

    // ---------- Раздувание блоков (ViewStub) ----------

    /** На время привязки блока слушатели не считают изменения полей правкой. */
    private fun bindBlock(stub: ViewStub, bind: (View) -> Unit): View {
        val root = stub.inflate()
        LargeFont.stackTaggedRows(this, root)
        val prev = loading
        loading = true
        try {
            bind(root)
        } finally {
            loading = prev
        }
        // Общий проход по теме: блок раздут после onContentChanged, поэтому цвета разметки
        // (в том числе кнопки «Порт по умолчанию» — красный акцент из стиля) надо перекрасить.
        ThemePaint.applyShadows(root, resources.displayMetrics.density, textShadowAllowed())
        return root
    }

    private fun bindFtpAuth(root: View) {
        setupSpoiler(
            root.findViewById(R.id.ftp_cert_header), root.findViewById(R.id.ftp_cert_summary),
            root.findViewById(R.id.ftp_cert_body), root.findViewById(R.id.ftp_cert_arrow)
        )
        root.findViewById<View>(R.id.ftp_port_default).setOnClickListener {
            val def = 21
            if (state.currentAccess == 0) state.plainPort = def else state.securePort = def
            ftpPort.setText(num(def))
        }
        root.findViewById<View>(R.id.ftp_cert_reset).setOnClickListener { confirmResetFtpCert() }
        val port = root.findViewById<EditText>(R.id.edit_ftp_port)
        port.addTextChangedListener(simpleWatcher { updateFtpCertUi() })
        InfoTipUi.attach(this, ProfileTips.FTP)
        fillFtpAuth()
        for (f in listOf(
            port, root.findViewById<EditText>(R.id.edit_ftp_user),
            root.findViewById<EditText>(R.id.edit_ftp_pass)
        )) f.addTextChangedListener(simpleWatcher { markDirty() })
    }

    private fun bindSsh(root: View) {
        setupSpoiler(
            root.findViewById(R.id.ssh_hostkey_header), root.findViewById(R.id.ssh_hostkey_summary),
            root.findViewById(R.id.ssh_hostkey_body), root.findViewById(R.id.ssh_hostkey_arrow)
        )
        setupSpoiler(
            root.findViewById(R.id.ssh_keypass_header), root.findViewById(R.id.ssh_keypass_summary),
            root.findViewById(R.id.ssh_keypass_body), root.findViewById(R.id.ssh_keypass_arrow)
        )
        val auth = root.findViewById<Spinner>(R.id.edit_ssh_auth)
        auth.adapter = AppTheme.spinnerAdapter(this, sshAuthItems())
        auth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateSshAuthUi()
                if (position != selSshAuth) {
                    selSshAuth = position
                    markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.findViewById<View>(R.id.ssh_port_default).setOnClickListener {
            sshPort.setText(getString(R.string.port_ssh_default))
        }
        root.findViewById<View>(R.id.ssh_key_pick).setOnClickListener { keySection.show(false) }
        root.findViewById<View>(R.id.ssh_hostkey_reset).setOnClickListener { confirmResetHostKey() }
        val port = root.findViewById<EditText>(R.id.edit_ssh_port)
        port.addTextChangedListener(simpleWatcher { updateHostKeyUi() })
        val kp = root.findViewById<EditText>(R.id.edit_ssh_keypass)
        kp.addTextChangedListener(simpleWatcher { updatePassPhraseSummaries() })
        InfoTipUi.attach(this, ProfileTips.SSH)
        fillSsh()
        for (f in listOf(
            port, root.findViewById<EditText>(R.id.edit_ssh_user), kp,
            root.findViewById<EditText>(R.id.edit_ssh_pass)
        )) f.addTextChangedListener(simpleWatcher { markDirty() })
    }

    private fun bindRsyncAuth(root: View) {
        val auth = root.findViewById<Spinner>(R.id.edit_rsync_auth)
        auth.adapter = AppTheme.spinnerAdapter(
            this, listOf(getString(R.string.common_login), getString(R.string.edit_auth_anon))
        )
        auth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateRsyncAuthUi()
                if (position != selRsyncAuth) {
                    selRsyncAuth = position
                    markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.findViewById<View>(R.id.rsync_port_default).setOnClickListener {
            rsyncPort.setText(getString(R.string.port_rsync_default))
        }
        InfoTipUi.attach(this, ProfileTips.RSYNC)
        fillRsyncAuth()
        for (f in listOf(
            root.findViewById<EditText>(R.id.edit_port), root.findViewById<EditText>(R.id.edit_rsync_user),
            root.findViewById<EditText>(R.id.edit_rsync_pass)
        )) f.addTextChangedListener(simpleWatcher { markDirty() })
    }

    private fun bindRssh(root: View) {
        val login = root.findViewById<CheckBox>(R.id.rsync_browse_login)
        val browseAuth = root.findViewById<CheckBox>(R.id.rsync_browse_auth)
        login.setOnCheckedChangeListener { _, checked ->
            slotModel.rsyncSshUseBrowseLogin = checked
            if (initialized && !loading) {
                updateExtraUi()
                markDirty()
            }
        }
        browseAuth.setOnCheckedChangeListener { _, checked ->
            slotModel.rsyncSshUseBrowseAuth = checked
            if (initialized && !loading) {
                updateExtraUi()
                markDirty()
            }
        }
        setupSpoiler(
            root.findViewById(R.id.rssh_hostkey_header), root.findViewById(R.id.rssh_hostkey_summary),
            root.findViewById(R.id.rssh_hostkey_body), root.findViewById(R.id.rssh_hostkey_arrow)
        )
        setupSpoiler(
            root.findViewById(R.id.rssh_keypass_header), root.findViewById(R.id.rssh_keypass_summary),
            root.findViewById(R.id.rssh_keypass_body), root.findViewById(R.id.rssh_keypass_arrow)
        )
        val auth = root.findViewById<Spinner>(R.id.edit_rssh_auth)
        auth.adapter = AppTheme.spinnerAdapter(this, sshAuthItems())
        auth.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateRsshAuthUi()
                if (position != selRsshAuth) {
                    selRsshAuth = position
                    markDirty()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        root.findViewById<View>(R.id.rssh_port_default).setOnClickListener {
            rsshPort.setText(getString(R.string.port_ssh_default))
        }
        root.findViewById<View>(R.id.rssh_key_pick).setOnClickListener { keySection.show(true) }
        root.findViewById<View>(R.id.rssh_hostkey_reset).setOnClickListener { confirmResetRsshHostKey() }
        val port = root.findViewById<EditText>(R.id.edit_rssh_port)
        port.addTextChangedListener(simpleWatcher { updateRsshHostKeyUi() })
        val kp = root.findViewById<EditText>(R.id.edit_rssh_keypass)
        kp.addTextChangedListener(simpleWatcher { updatePassPhraseSummaries() })
        InfoTipUi.attach(this, ProfileTips.RSSH)
        fillRssh()
        for (f in listOf(
            port, root.findViewById<EditText>(R.id.edit_rssh_user), kp,
            root.findViewById<EditText>(R.id.edit_rssh_pass)
        )) f.addTextChangedListener(simpleWatcher { markDirty() })
    }

    private fun bindAdvanced(root: View) {
        setupSpoiler(
            root.findViewById(R.id.advanced_header), null,
            root.findViewById(R.id.advanced_body), root.findViewById(R.id.advanced_arrow)
        )
        fillAdvanced()
        for (f in listOf(
            root.findViewById<EditText>(R.id.edit_ssh_root), root.findViewById<EditText>(R.id.edit_rssh_root),
            root.findViewById<EditText>(R.id.edit_rsync_remote_path)
        )) f.addTextChangedListener(simpleWatcher { markDirty() })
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
        if (newKey == state.curKey) {
            updateAccessUi()
            return
        }
        val old = captureSlot()
        state.sessionSlots[state.curKey] = old
        if (old != state.baseSlot) state.touchedSlots.add(state.curKey)

        val saved = state.sessionSlots[newKey] ?: profile.slots[newKey]
        val target: ProfileSlot = ProfileSlots.targetFor(newKey, state.curKey, old, saved)
        state.curKey = newKey
        state.sessionSlots[newKey] = target
        state.baseSlot = target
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
        markDirty()
    }


    /** Поля формы → текущий слот + сохранение всех затронутых слотов в профиль. */
    private fun persist() {
        if (!stillStored()) return
        val cur = captureSlot()
        // Пароли и парольные фразы (общие для профиля): маска остаётся, новое значение сохраняется.
        // Поля нераздутых блоков не читаем: геттер раздул бы блок, а раздувание заново
        // расставляет маски и затёрло бы введённое в полях других блоков.
        if (vSsh != null) {
            if (state.selectedSshKeyId.isNotEmpty()) {
                SecretFieldUi.sync(
                    sshKeyPass,
                    has = { Secrets.hasKeyPassphrase(this, state.selectedSshKeyId) },
                    set = { Secrets.setKeyPassphrase(this, state.selectedSshKeyId, it) }
                )
            }
            SecretFieldUi.sync(
                sshPass,
                has = { Secrets.hasSshPassword(this, profile.id) },
                set = { Secrets.setSshPassword(this, profile.id, it) }
            )
        }
        if (vRssh != null) {
            if (state.selectedRsshKeyId.isNotEmpty()) {
                SecretFieldUi.sync(
                    rsshKeyPass,
                    has = { Secrets.hasKeyPassphrase(this, state.selectedRsshKeyId) },
                    set = { Secrets.setKeyPassphrase(this, state.selectedRsshKeyId, it) }
                )
            }
            SecretFieldUi.sync(
                rsshPass,
                has = { Secrets.hasRsyncSshPassword(this, profile.id) },
                set = { Secrets.setRsyncSshPassword(this, profile.id, it) }
            )
        }
        if (vRsyncAuth != null) {
            SecretFieldUi.sync(
                rsyncPass,
                has = { Secrets.hasRsyncPassword(this, profile.id) },
                set = { Secrets.setRsyncPassword(this, profile.id, it) }
            )
        }
        if (vFtpAuth != null) {
            SecretFieldUi.sync(
                ftpPass,
                has = { Secrets.hasFtpPassword(this, profile.id) },
                set = { Secrets.setFtpPassword(this, profile.id, it) }
            )
        }

        // Другой адрес или порт — другой сервер: сохранённый отпечаток FTP больше не подходит.
        val fp = ProfileForm.ftpFingerprint(state.baseSlot, cur, state.currentFtpFingerprint)
        cur.ftpFingerprint = fp
        state.currentFtpFingerprint = fp

        state.sessionSlots[state.curKey] = cur
        if (cur != state.baseSlot) state.touchedSlots.add(state.curKey)
        val savedSlots = ProfileCommit.savedSlots(
            state.sessionSlots, state.curKey, cur, state.existingKeys, state.touchedSlots
        )
        state.baseSlot = cur

        // Шифрование архива: галка, пароль (звёздочки — оставить прежний) и ключ данных.
        val encOn = encryptAllowed() && encryptCheck.isChecked
        if (encOn) {
            SecretFieldUi.sync(
                encPass,
                has = { Secrets.hasEncPassword(this, profile.id) },
                set = { Secrets.setEncPassword(this, profile.id, it) }
            )
            if (!Secrets.hasEncKey(this, profile.id)) {
                val key = TransitCrypto.newDataKey()
                Secrets.setEncKey(this, profile.id, key)
                TransitCrypto.wipe(key)
            }
        } else {
            encPass.setText(if (Secrets.hasEncPassword(this, profile.id)) PASS_MASK else "")
        }
        ProfileCommit.apply(
            profile,
            ProfileCommit.Form(
                slots = savedSlots,
                cur = cur,
                name = name.text.toString().trim(),
                direction = selectedDir(),
                network = if (netInternet.isChecked) Network.INTERNET else Network.LAN,
                follower = isFollower(),
                options = ProfileForm.options(optionsView.text.toString()),
                encrypt = encOn,
                deletePlain = encOn && deletePlain.isChecked,
                schedEnabled = schedEnabledCheck.isChecked,
                runAfterLeader = schedAfterLeader.isChecked,
                schedOwn = schedModeOwn.isChecked,
                schedRows = Schedule.format(state.schedRows)
            )
        )
        ProfileStore.save(profile)
        ScheduleAlarm.reload(this)
        state.dirty = false
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        browser.onRequestPermissionsResult(requestCode, grantResults)
    }

    /** Число для поля ввода: только цифры, без разделителей группы и местных цифр. */
    private fun num(v: Int): String = String.format(java.util.Locale.ROOT, "%d", v)

    companion object {
        const val EXTRA_ID = "profile_id"
        /** Звёздочки-метка в поле пароля: пароль сохранён, поле не менять. */
        private const val PASS_MASK = SecretFieldUi.MASK
    }
}
