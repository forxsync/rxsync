package org.rxsync.ui

import android.view.View
import android.widget.AdapterView
import androidx.activity.OnBackPressedCallback
import org.rxsync.app.R

/** Редактор профиля: списки типа доступа и протокола, слушатели полей и кнопки шапки. */
internal fun EditProfileActivity.setupForm() {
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
        access.adapter = AppTheme.spinnerAdapter(this, accessItems())
        // Спиннеры внутри блоков настраиваются при раздувании блока (bind…).
        protocol.adapter = AppTheme.spinnerAdapter(this, listOf(getString(R.string.edit_proto_daemon), "Rsync (SSH)"))

        // Поля: при пересоздании экрана (сменилась тема, язык) — черновик из состояния,
        // иначе — из профиля.
        loading = true
        if (state.hasDraft) form.applyDraft() else form.loadFromProfile()

        InfoTipUi.attach(this, ProfileTips.FORM)

        access.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != state.currentAccess) {
                    // Сохраняем введённый порт за тем протоколом, который был выбран, и подставляем порт нового.
                    val typed = blocks.ftpPortTyped()
                    if (state.currentAccess == 0) state.plainPort = typed
                    if (state.currentAccess == 1) state.securePort = typed
                    if (state.currentAccess == 4) state.smbPort = typed
                    state.currentAccess = position
                    if (position == 0) blocks.showFtpPort(state.plainPort)
                    if (position == 1) blocks.showFtpPort(state.securePort)
                    if (position == 4) blocks.showFtpPort(state.smbPort)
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
        direction.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (loading) return
                if (initialized) form.switchSlot()
                applyDirection(position)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        binding.editNetworkGroup.setOnCheckedChangeListener { _, _ ->
            if (!initialized || loading) return@setOnCheckedChangeListener
            form.switchSlot()
            updateSearchNet()
            updateAccessLabels()
            blocks.updatePassNotes()
        }
        host.addTextChangedListener(simpleWatcher { updateRsshHostKeyUi() })
        applyDirection(direction.selectedItemPosition)
        blocks.updateRsyncAuthUi()

        binding.headerSave.setOnClickListener { form.save() }
        binding.headerClose.setOnClickListener { closeWithCheck() }
        // «Назад» — то же, что крестик: при несохранённых правках спрашиваем, сохранить ли.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                closeWithCheck()
            }
        })
        binding.headerMenu.setOnClickListener { showMenu() }
        binding.searchNet.setOnClickListener {
            NetSearchDialog.show(this, EditProfileActivity.CONFIRM_NET_SEARCH)
        }
        binding.browseSource.setOnClickListener { browser.open(isSource = true) }
        binding.browseDest.setOnClickListener { browser.open(isSource = false) }
        binding.browseOptions.setOnClickListener { editOptions() }
        optionsView.setOnClickListener { editOptions() }
        // Обработчики и слушатели полей блоков подключаются при раздувании (bind…).
        host.addTextChangedListener(simpleWatcher { updateHostKeyUi() })
        host.addTextChangedListener(simpleWatcher { updateFtpCertUi() })
}

/** Пункты списка типа доступа: FTP, FTPS, SFTP, Rsync (демон), в локальной сети ещё SMB; в интернете
 * SFTP помечен «(рекомендуется)», SMB там не предлагается. */
internal fun EditProfileActivity.accessItems(): List<String> {
    val internet = netInternet.isChecked
    val sftp = if (internet) getString(R.string.edit_sftp_rec) else "SFTP"
    val items = arrayListOf("FTP", "FTPS", sftp, getString(R.string.edit_proto_daemon))
    if (!internet) items.add("SMB")
    return items
}
