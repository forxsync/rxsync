package org.rxsync.ui

import android.app.Activity
import android.view.View
import android.widget.Toast
import androidx.core.content.edit
import org.rxsync.app.R
import org.rxsync.app.databinding.DialogBrowserBinding
import org.rxsync.data.Access
import org.rxsync.data.Network
import org.rxsync.net.FtpLs
import org.rxsync.net.SmbPaths
import org.rxsync.net.SftpLs
import org.rxsync.sync.RsyncList
import java.io.File

/** Окно обзора папок: заполнение окна по состоянию [BrowserWindow] и слушатели его элементов. */
internal fun BrowserFragment.fillDialog(act: androidx.fragment.app.FragmentActivity, b: DialogBrowserBinding, w: BrowserWindow) {
        b.browserTitle.text = w.title
        b.browserShowFiles.isChecked = prefs?.getBoolean(BrowserFragment.PREF_SHOW_FILES, true) ?: true
        b.browserHideHidden.isChecked = prefs?.getBoolean(BrowserFragment.PREF_HIDE_HIDDEN, true) ?: true
        if (w.switchLabel == null) {
            b.browserSwitch.visibility = View.GONE
        } else {
            b.browserSwitch.text = w.switchLabel
        }

        adapter = BrowserAdapter(act, !w.local, w.profile.network == Network.INTERNET, rows) { win?.picking == true }
        b.browserList.adapter = adapter

        // По rsync-демону обзор только для просмотра: отметок, операций и меню действий нет.
        val rsync = !w.local && w.profile.access == Access.RSYNC
        b.browserOpsMenu.visibility = if (rsync) View.GONE else View.VISIBLE
        // Меню действий («⋮»): над отмеченными объектами и на пустом месте (вставить, обновить).
        b.browserOpsMenu.setOnClickListener { BrowserOpsUi.menu(this) }
        b.browserPickAll.setOnClickListener { BrowserPickUi.all(this) }
        b.browserPickNone.setOnClickListener { BrowserPickUi.none(this) }

        // Долгое нажатие на папке или файле включает отметки и отмечает этот объект.
        b.browserList.setOnItemLongClickListener { _, _, position, _ ->
            val row = rows.getOrNull(position) ?: return@setOnItemLongClickListener false
            if (rsync) return@setOnItemLongClickListener false
            if (row.kind != BrowserDialog.KIND_DIR && row.kind != BrowserDialog.KIND_FILE) {
                return@setOnItemLongClickListener false
            }
            BrowserPickUi.longPress(this, row)
            true
        }

        b.browserList.setOnItemClickListener { _, _, position, _ ->
            val row = rows.getOrNull(position) ?: return@setOnItemClickListener
            val cur = win ?: return@setOnItemClickListener
            // Пока идёт загрузка списка, нажатия папку не меняют: список на экране ещё старый.
            if (cur.busy) return@setOnItemClickListener
            // При отметках короткое нажатие на папке или файле отмечает или снимает отметку.
            if (cur.picking && (row.kind == BrowserDialog.KIND_DIR || row.kind == BrowserDialog.KIND_FILE)) {
                BrowserPickUi.toggle(this, row)
                return@setOnItemClickListener
            }
            when (row.kind) {
                BrowserDialog.KIND_PARENT -> {
                    if (cur.local) {
                        val p = cur.currentDir?.parentFile?.absolutePath ?: cur.pathText
                        BrowserLoader.load(this, p)
                    } else if (cur.profile.access == Access.SFTP) {
                        BrowserLoader.load(this, SftpLs.parentOf(cur.pathText))
                    } else if (cur.profile.access == Access.RSYNC) {
                        BrowserLoader.load(this, RsyncList.parentOf(cur.pathText))
                    } else if (cur.profile.access == Access.SMB) {
                        BrowserLoader.load(this, SmbPaths.parentOf(cur.pathText))
                    } else {
                        BrowserLoader.load(this, FtpLs.parentOf(cur.pathText))
                    }
                }
                BrowserDialog.KIND_NEW_DIR -> BrowserFolderOps.createFolder(this)
                BrowserDialog.KIND_DIR -> {
                    val path = when {
                        cur.local -> File(cur.currentDir, row.name).absolutePath
                        cur.profile.access == Access.RSYNC -> RsyncList.join(cur.pathText, row.name)
                        cur.profile.access == Access.SMB -> SmbPaths.join(cur.pathText, row.name)
                        else -> FtpLs.join(cur.pathText, row.name)
                    }
                    // Папка зашифрованного архива в обзоре с главного экрана открывается окном просмотра.
                    if (cur.archiveView && row.name.endsWith(org.rxsync.sync.RestoreRunner.ARCHIVE_SUFFIX)) {
                        dismiss()
                        ArchiveViewActivity.open(
                            act, cur.profile.id, cur.local,
                            BrowserLoader.toServer(cur.profile, cur.local, path)
                        )
                    } else {
                        BrowserLoader.load(this, path)
                    }
                }
                BrowserDialog.KIND_FILE -> {
                    val size = if (row.size >= 0) " · " + BrowserFragment.formatSize(act, row.size) else ""
                    Toast.makeText(act, row.name + size, Toast.LENGTH_SHORT).show()
                }
            }
        }

        b.browserShowFiles.setOnCheckedChangeListener { _, checked ->
            prefs?.edit { putBoolean(BrowserFragment.PREF_SHOW_FILES, checked) }
            renderRows()
            refreshCounts()
        }
        b.browserHideHidden.setOnCheckedChangeListener { _, checked ->
            prefs?.edit { putBoolean(BrowserFragment.PREF_HIDE_HIDDEN, checked) }
            renderRows()
            refreshCounts()
        }

        b.browserCancel.setOnClickListener { dismiss() }
        b.browserChoose.setOnClickListener {
            val cur = win ?: return@setOnClickListener
            // В корне rsync-демона показаны модули: выбрать можно только папку внутри модуля.
            if (!cur.local && cur.profile.access == Access.RSYNC && cur.pathText == RsyncList.ROOT) {
                Toast.makeText(act, act.getString(R.string.browser_rsync_pick_module), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            // В корне SMB показан список общих папок: выбирать можно только папку внутри шары.
            if (!cur.local && cur.profile.access == Access.SMB && SmbPaths.isRoot(cur.pathText)) {
                Toast.makeText(act, act.getString(R.string.browser_smb_pick_share), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val path = BrowserLoader.toServer(cur.profile, cur.local, cur.pathText)
            dismiss()
            host.onBrowserPick(windowId, path)
        }
        b.browserSwitch.setOnClickListener {
            val cur = win ?: return@setOnClickListener
            if (cur.otherPath.isNullOrBlank()) {
                ConfirmDialog.show(
                    act,
                    BrowserFragment.CONFIRM_NO_FOLDER,
                    title = getString(R.string.browser_no_folder),
                    message = cur.otherMissingMessage,
                    positive = getString(R.string.browser_got_it),
                    resultKey = BrowserFragment.BROWSER_RESULT
                )
            } else {
                val path = cur.otherPath
                dismiss()
                host.onBrowserSwitch(windowId, path)
            }
        }
}
