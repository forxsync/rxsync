package org.rxsync.ui

import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityEditProfileBinding
import org.rxsync.data.Direction
import org.rxsync.data.HostSpec
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.SshKeys
import org.rxsync.data.SshKnownHosts

class EditProfileActivity : ThemedActivity(), BrowserHost {

    internal lateinit var binding: ActivityEditProfileBinding
    internal lateinit var profile: Profile
    internal lateinit var direction: Spinner
    internal lateinit var netLan: RadioButton
    internal lateinit var netInternet: RadioButton
    internal lateinit var name: EditText
    internal lateinit var host: EditText
    internal lateinit var access: Spinner
    internal lateinit var source: EditText
    internal lateinit var destination: EditText
    internal lateinit var optionsView: EditText
    internal lateinit var labelSource: TextView
    internal lateinit var labelDest: TextView

    internal lateinit var blockWhere: View
    internal lateinit var blockHost: View
    internal lateinit var blockAccess: View

    // Протокол синхронизации, SSH для rsync и спойлер настроек для опытных.
    internal lateinit var protocol: Spinner
    internal lateinit var blockProtocol: View
    internal lateinit var ftpTlsNote: TextView
    internal lateinit var ftpCompat: CheckBox
    internal lateinit var accessFtpNote: View

    // Синхронизация по расписанию: участие вообще, общее расписание или своё.
    /** Секция «Расписание»: участие, общее время или своё, строки расписания. */
    internal lateinit var schedule: ScheduleSection
    internal lateinit var linkNamePrefix: TextView
    internal lateinit var createLinked: View
    internal lateinit var blockEncrypt: View
    internal lateinit var encryptCheck: CheckBox
    internal lateinit var encPass: EditText
    internal lateinit var labelEncPass: View
    internal lateinit var deletePlain: CheckBox
    internal lateinit var transitLeaderNote: View
    /** Секция «Ключ SSH»: список, импорт, создание, удаление. */
    internal lateinit var keySection: SshKeySection
    /** Выбор папки для источника и назначения, запрос доступа к памяти. */
    internal lateinit var browser: ProfileBrowser
    /** Доверие серверу: ключи серверов, сертификат FTPS, версия TLS, обмен ключами. */
    internal lateinit var trust: ProfileTrustUi
    /** Меню «⋮» редактора и действия из него. */
    internal lateinit var menu: ProfileMenuUi

    internal lateinit var searchNet: View

    /** Блоки формы, раздуваемые по требованию: входы FTP, SSH, rsync и «Дополнительно». */
    internal lateinit var blocks: EditProfileBlocks
    /** Верхние поля формы, слоты и сохранение профиля. */
    internal lateinit var form: ProfileFormUi

    /**
     * Пункты спиннеров, выставленные самой формой. Спиннер присылает onItemSelected
     * ещё и после программного выбора — такой приход правкой не считается.
     */
    internal var selAccess = 0
    internal var selProtocol = 0

    /** Экран загружен: слушатели полей считают изменения правкой. */
    internal var initialized = false

    /** Состояние экрана, переживающее пересоздание (смена темы, языка). */
    internal lateinit var state: EditProfileState

    /** Идёт загрузка полей из слота — слушатели переключателей в это время молчат. */
    internal var loading = false

    /** Профиль связан с ведущим (транзитная синхронизация). */
    internal fun isFollower(): Boolean = profile.linkLeaderId.isNotEmpty()

    /** Позиция направления в спиннере: у связанного только «на сервер» и «только на устройстве». */
    internal fun dirPos(dir: String): Int = ProfileForm.dirPos(isFollower(), dir)

    internal fun dirAt(pos: Int): String = ProfileForm.dirAt(isFollower(), pos)

    /** Выбранное направление с учётом того, что у связанного профиля пунктов меньше. */
    internal fun selectedDir(): String = dirAt(direction.selectedItemPosition)

    /** Текущее назначение ведущего — источник связанного профиля. */
    internal fun leaderDestination(): String = Links.leaderOf(profile)?.destination?.trim().orEmpty()

    /** Экран с полями ввода: при открытой клавиатуре содержимое поднимается над ней. */
    override fun imeInsetEnabled(): Boolean = true

    /** Кнопка создания связанного профиля уже создана. */
    internal fun hasCreateLinked(): Boolean = ::createLinked.isInitialized

    /** Блок шифрования уже создан. */
    internal fun hasBlockEncrypt(): Boolean = ::blockEncrypt.isInitialized

    /** Галка «режим совместимости FTPS» уже создана. */
    internal fun hasFtpCompat(): Boolean = ::ftpCompat.isInitialized

    /** Поле спиннера типа доступа уже создано (при первом показе формы может быть ещё нет). */
    internal fun hasAccessField(): Boolean = ::access.isInitialized

    /** Поле спиннера протокола уже создано. */
    internal fun hasProtocolField(): Boolean = ::protocol.isInitialized

    /** Тень текста для перекраски раздутых блоков: у этого экрана она всегда разрешена. */
    internal fun shadowsAllowed(): Boolean = textShadowAllowed()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        state = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory())
            .get(EditProfileState::class.java)
        ConfirmDialog.listen(this) { confirmId, action, extra -> onConfirm(confirmId, action, extra) }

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
        linkNamePrefix = binding.linkNamePrefix
        createLinked = binding.createLinked
        blockEncrypt = binding.blockEncrypt
        encryptCheck = binding.encryptCheck
        encPass = binding.editEncPass
        labelEncPass = binding.labelEncPass
        deletePlain = binding.deletePlain
        transitLeaderNote = binding.transitLeaderNote
        initSections()

        setupForm()

        loading = false
        applyDirection(direction.selectedItemPosition)
        updateAccessLabels()
        updateExtraUi()
        updateHostKeyUi()
        updateRsshHostKeyUi()
        updateFtpCertUi()
        blocks.updatePassPhraseSummaries()
        schedule.update()
        state.dirty = false
        initialized = true
        for (field in form.fields.textFields()) field.addTextChangedListener(simpleWatcher { markDirty() })
    }

    internal fun simpleWatcher(onChange: () -> Unit) = object : TextWatcher {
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
        if (initialized) form.captureDraft()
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

    // Доверие серверу и пометки об обмене ключами — в ProfileTrustUi.
    internal fun refreshTrustUi() = trust.refresh()
    internal fun updateHostKeyUi() = trust.updateHostKeyUi()
    internal fun updateRsshHostKeyUi() = trust.updateRsshHostKeyUi()
    internal fun updateFtpCertUi() = trust.updateFtpCertUi()
    internal fun updateFtpsTlsNote(hostValue: String) = trust.updateFtpsTlsNote(hostValue)
    internal fun updateSshKexNotes() = trust.updateSshKexNotes()
    internal fun confirmResetHostKey() = trust.confirmResetHostKey()
    internal fun confirmResetRsshHostKey() = trust.confirmResetRsshHostKey()
    internal fun confirmResetFtpCert() = trust.confirmResetFtpCert()
    // Меню «⋮» и действия из него — в ProfileMenuUi.
    internal fun confirmDeletePlain() = menu.confirmDeletePlain()
    internal fun createLinkedProfile() = menu.createLinkedProfile()
    internal fun showMenu() = menu.showMenu()
    internal fun onMenu(which: Int) = menu.onMenu(which)
    internal fun doDeleteProfile(follower: Profile?, deleteFollower: Boolean) = menu.doDeleteProfile(follower, deleteFollower)
    internal fun performResetInactive() = menu.performResetInactive()
    internal fun toggleActive() = menu.toggleActive()

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SshKeySection.REQ_KEY_IMPORT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            keySection.onFileChosen(uri)
        }
    }

    /** Правка формы: поля, переключатели и расписание помечают форму изменённой. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        browser.onRequestPermissionsResult(requestCode, grantResults)
    }

    // ---------- ответы окна обзора папок ----------

    override fun onBrowserPick(id: String, path: String) {
        browser.onPick(id, path)
    }

    override fun onBrowserSwitch(id: String, path: String) {
        browser.onSwitch(id, path)
    }

    override fun onBrowserClosed(id: String) {
        browser.onClosed(id)
    }

    override fun onBrowserFingerprint(id: String, fingerprint: String) {
        browser.onFingerprint(id, fingerprint)
    }

    // ---------- ответы окон сообщений и подтверждений ----------

    companion object {
        const val EXTRA_ID = "profile_id"
        /** Звёздочки-метка в поле пароля: пароль сохранён, поле не менять. */
        internal const val PASS_MASK = SecretFieldUi.MASK

        internal const val CONFIRM_CHANGES = "edit:changes"
        internal const val CONFIRM_DELETE_WARN = "edit:delete_warn"
        internal const val CONFIRM_GONE = "edit:gone"
        internal const val CONFIRM_OPTIONS = "edit:options"
        internal const val CONFIRM_NET_SEARCH = "edit:net_search"
    }
}
