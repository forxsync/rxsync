package org.rxsync.ui

import android.view.View
import android.widget.EditText
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.data.Direction
import org.rxsync.data.HostSpec
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.SshKeys

    // ---------- Вид формы: что показано при текущих значениях ----------

    /** Пометки «(рекомендуется)» в списках типа доступа и протокола — для «Интернета». */
    internal fun EditProfileActivity.updateAccessLabels() {
        val internet = netInternet.isChecked
        val accPos = if (hasAccessField()) access.selectedItemPosition.coerceAtLeast(0) else 0
        val protoPos = if (hasProtocolField()) protocol.selectedItemPosition.coerceAtLeast(0) else 0
        val sshPos = blocks.sshAuthPos()
        val rsshPos = blocks.rsshAuthPos()
        val prevLoading = loading
        loading = true
        access.adapter = AppTheme.spinnerAdapter(this, accessItems())
        protocol.adapter = AppTheme.spinnerAdapter(
            this,
            if (internet) listOf(getString(R.string.edit_proto_daemon), getString(R.string.edit_rssh_rec)) else listOf(getString(R.string.edit_proto_daemon), "Rsync (SSH)")
        )
        blocks.setAuthPositions(sshPos, rsshPos)
        access.setSelection(accPos)
        protocol.setSelection(protoPos)
        selAccess = accPos
        selProtocol = protoPos
        loading = prevLoading
        blocks.updateRsyncAuthUi()
        blocks.updateSshAuthUi()
        blocks.updateRsshAuthUi()
    }

    /** Пункты списка входа SSH: в интернете ключ помечен «(рекомендуется)». */
    internal fun EditProfileActivity.sshAuthItems(): List<String> {
        val internet = netInternet.isChecked
        return listOf(
            getString(if (internet) R.string.edit_key_rec else R.string.key_default_name),
            getString(R.string.common_password)
        )
    }

    /** SFTP-поля видны только для SFTP и только в сетевых направлениях; FTP-поля — для FTP/FTPS. */
    internal fun EditProfileActivity.updateAccessUi() {
        if (loading) return
        updateExtraUi()
    }

    /** Видимость полей в зависимости от направления, типа доступа, протокола и галочек SSH для rsync. */
    internal fun EditProfileActivity.updateExtraUi() {
        if (loading) return
        val serverVisible = selectedDir() != Direction.LOCAL
        val plan = ProfileVisibility.plan(
            serverVisible = serverVisible,
            access = state.currentAccess,
            protocolPos = protocol.selectedItemPosition,
            rsshLoginChecked = blocks.rsshLoginChecked(),
            rsshAuthChecked = blocks.rsshAuthChecked()
        )

        blocks.applyPlan(plan)
        InfoTipUi.setVisible(ftpCompat, plan.ftpCompatTip)
        accessFtpNote.visibility = if (plan.ftpPlainNote) View.VISIBLE else View.GONE
        updateFtpCertUi()
        updateFtpsTlsNote(HostSpec.bare(host.text.toString()))
        blockProtocol.visibility = if (plan.protocolBlock) View.VISIBLE else View.GONE

        blocks.updateSshAuthUi()
        blocks.updateRsshAuthUi()
        blocks.updatePassNotes()
    }

    /** Спойлер: нажатие на заголовок (и на строку-сводку) раскрывает или прячет содержимое. */
    internal fun EditProfileActivity.setupSpoiler(header: View, summary: View?, body: View, arrow: TextView) {
        val toggle = View.OnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            arrow.text = if (open) "▾" else "▸"
        }
        header.setOnClickListener(toggle)
        summary?.setOnClickListener(toggle)
    }

    /** Раскрывает спойлер, если он свёрнут (нажатием по заголовку, как это делает пользователь). */
    internal fun EditProfileActivity.expandSpoiler(header: View, body: View) {
        if (body.visibility != View.VISIBLE) header.performClick()
    }


/** Секции формы: ключи SSH, обзор папок, блоки, доверие серверу, меню, расписание и верхние поля. */
internal fun EditProfileActivity.initSections() {
        SshKeys.init(this)
        keySection = SshKeySection(
            activity = this,
            selectedId = { rsync -> if (rsync) state.selectedRsshKeyId else state.selectedSshKeyId },
            onPicked = { rsync, key -> blocks.applyPickedKey(rsync, key) },
            onDeleted = { key -> blocks.onKeyDeleted(key) },
            onPassphraseNeeded = { uri -> state.pendingKeyUri = uri }
        )
        browser = ProfileBrowser(
            activity = this,
            profile = { profile },
            direction = { selectedDir() },
            source = source,
            destination = destination,
            beforeOpen = { form.persist() },
            onFingerprint = { fp ->
                // Доверие подтверждено в обзоре: запоминаем и в форме, иначе следующее
                // сохранение профиля затёрло бы отпечаток (доверие спрашивалось бы заново).
                state.currentFtpFingerprint = fp
                updateFtpCertUi()
                markDirty()
            },
            onClosed = { refreshTrustUi() }
        )
        blocks = EditProfileBlocks(
            activity = this,
            binding = binding,
            state = state,
            keySection = keySection,
            ftpCompatChecked = { hasFtpCompat() && ftpCompat.isChecked },
            internet = { netInternet.isChecked },
            profile = { profile }
        )
        trust = ProfileTrustUi(
            activity = this,
            state = state,
            profile = { profile },
            hostText = { host.text.toString() },
            vSsh = { blocks.sshView },
            vRssh = { blocks.rsshView },
            vFtpAuth = { blocks.ftpAuthView },
            sshPort = { blocks.sshPortNow() },
            rsshPort = { blocks.rsshPortNow() },
            ftpPort = { blocks.typedFtpPort() },
            ftpCompatChecked = { hasFtpCompat() && ftpCompat.isChecked },
            tlsNote = { ftpTlsNote }
        )
        menu = ProfileMenuUi(
            activity = this,
            profile = { profile },
            state = state,
            persist = { form.persist() },
            captureSlot = { form.captureSlot() }
        )
        schedule = ScheduleSection(
            activity = this,
            binding = binding,
            isFollower = { isFollower() },
            rows = { state.schedRows },
            active = { initialized && !loading },
            onChanged = { markDirty() }
        )
        form = ProfileFormUi(
            activity = this,
            state = state,
            blocks = blocks,
            schedule = schedule,
            profile = { profile },
            fields = ProfileFormUi.Fields(
                name, direction, netLan, netInternet, host, access, source, destination,
                optionsView, protocol, ftpCompat, encryptCheck, deletePlain, encPass
            ),
            isFollower = { isFollower() },
            selectedDir = { selectedDir() },
            dirPos = { dirPos(it) },
            leaderDestination = { leaderDestination() },
            setSelAccess = { selAccess = it },
            setSelProtocol = { selProtocol = it },
            updateAccessUi = { updateAccessUi() },
            onSlotSwitched = {
                applyDirection(direction.selectedItemPosition)
                updateAccessLabels()
                updateSearchNet()
                blocks.updatePassNotes()
                updateHostKeyUi()
                updateRsshHostKeyUi()
                blocks.updatePassPhraseSummaries()
                markDirty()
            }
        )

}

    internal fun EditProfileActivity.markDirty() {
        if (initialized && !loading) state.dirty = true
    }

    /**
     * Пишет текст в поле самой формой (не пользователем): на время записи слушатели
     * не считают это правкой. Одинаковый текст не переписывается.
     */
    internal fun EditProfileActivity.setTextQuiet(field: EditText, text: CharSequence) {
        if (field.text.toString() == text.toString()) return
        val prev = loading
        loading = true
        field.setText(text)
        loading = prev
    }

    internal fun EditProfileActivity.hasChanges(): Boolean = initialized && state.dirty

    /** Крестик и «Назад»: если были правки — спросить, сохранить ли. */
    internal fun EditProfileActivity.closeWithCheck() {
        if (!initialized || !hasChanges()) {
            finish()
            return
        }
        ConfirmDialog.show(
            this,
            EditProfileActivity.CONFIRM_CHANGES,
            message = getString(R.string.edit_changes_msg),
            positive = getString(R.string.common_save),
            negative = getString(R.string.edit_dont_save),
            neutral = getString(R.string.common_cancel)
        )
    }

    internal fun EditProfileActivity.applyDirection(position: Int) {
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
    internal fun EditProfileActivity.updateSearchNet() {
        val local = selectedDir() == Direction.LOCAL
        searchNet.visibility = if (!local && netLan.isChecked) View.VISIBLE else View.GONE
    }

    /** Показ элементов связанного профиля: префикс названия, кнопка создания связанного. */
    internal fun EditProfileActivity.updateLinkedUi() {
        if (!hasCreateLinked()) return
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
    internal fun EditProfileActivity.encryptAllowed(): Boolean = form.encryptAllowed()

    /** Показ блока шифрования: галка, пароль (только при включённой галке), удаление открытой копии. */
    internal fun EditProfileActivity.updateEncryptUi() {
        if (!hasBlockEncrypt()) return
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

    internal fun EditProfileActivity.editOptions() {
        val current = ProfileForm.options(optionsView.text.toString())
        RsyncOptionsDialog.show(this, EditProfileActivity.CONFIRM_OPTIONS, current)
    }
