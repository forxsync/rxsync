package org.rxsync.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Environment
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Access
import org.rxsync.data.Network
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore
import org.rxsync.data.Secrets
import org.rxsync.data.SshPaths
import org.rxsync.net.FtpLs
import org.rxsync.net.SftpLs
import java.io.File

/**
 * Диалог выбора папки: на устройстве или на сервере по FTP/FTPS.
 *
 * Заголовок, путь, галки фильтра, «↑ ..», «+ Новая папка», список папок и файлов,
 * внизу — переключение на другую сторону профиля, «Отмена» и «Выбрать».
 * Галки фильтра запоминаются на приложение.
 */
object BrowserDialog {

    private const val PREFS = "rxsync_browser"
    private const val PREF_SHOW_FILES = "show_files"
    private const val PREF_HIDE_HIDDEN = "hide_hidden"

    private const val KIND_PARENT = 0
    private const val KIND_NEW_DIR = 1
    private const val KIND_DIR = 2
    private const val KIND_FILE = 3

    private class Row(val kind: Int, val name: String, val size: Long, var text: CharSequence = "")

    fun show(
        activity: Activity,
        profile: Profile,
        local: Boolean,
        title: String,
        startPath: String,
        switchLabel: String?,
        otherPath: String?,
        otherMissingMessage: String,
        onPick: (String) -> Unit,
        onSwitch: (String) -> Unit,
        serverRoot: String = "/",
        onClosed: (() -> Unit)? = null,
        onFingerprint: ((String) -> Unit)? = null
    ) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val view = View.inflate(activity, R.layout.dialog_browser, null)
        val titleView = view.findViewById<TextView>(R.id.browser_title)
        val pathView = view.findViewById<TextView>(R.id.browser_path)
        val statusView = view.findViewById<TextView>(R.id.browser_status)
        // Строка «Папок: N, файлов: M» — на любом языке приложения (по ней узнаём, что показан список).
        fun isCountText(t: CharSequence): Boolean =
            t.startsWith("Папок:") || t.startsWith("Folders:") || t.startsWith("文件夹")
        val showFilesBox = view.findViewById<CheckBox>(R.id.browser_show_files)
        val hideHiddenBox = view.findViewById<CheckBox>(R.id.browser_hide_hidden)
        val listView = view.findViewById<ListView>(R.id.browser_list)
        val switchButton = view.findViewById<Button>(R.id.browser_switch)
        val cancelButton = view.findViewById<Button>(R.id.browser_cancel)
        val chooseButton = view.findViewById<Button>(R.id.browser_choose)

        titleView.text = title
        showFilesBox.isChecked = prefs.getBoolean(PREF_SHOW_FILES, true)
        hideHiddenBox.isChecked = prefs.getBoolean(PREF_HIDE_HIDDEN, true)

        if (switchLabel == null) {
            switchButton.visibility = View.GONE
        } else {
            switchButton.text = switchLabel
        }

        val ftpPrompt = FtpPromptUi.create(activity)
        val rows = ArrayList<Row>()
        val remote = !local
        val internet = profile.network == Network.INTERNET
        val adapter = BrowserAdapter(activity, remote, internet, rows)
        listView.adapter = adapter

        // SFTP: обзор показывает путь в пространстве имён подключения, а в профиле
        // пути хранятся каноническими (реальный путь сервера) — переводим туда и обратно.
        val sftpRemote = !local && profile.access == Access.SFTP
        fun toNamespace(p: String): String = when {
            !sftpRemote -> p
            p.isBlank() -> ""
            else -> SshPaths.canonicalToBrowse(serverRoot, p)
        }
        fun toCanonical(p: String): String = if (sftpRemote) SshPaths.browseToCanonical(serverRoot, p) else p

        // Текущее состояние списка.
        var currentPath = toNamespace(startPath)
        var currentDir: File? = null
        var hasParent = false
        val dirs = ArrayList<String>()
        val files = ArrayList<Pair<String, Long>>()
        var seq = 0

        fun render() {
            rows.clear()
            val showFiles = showFilesBox.isChecked
            val hideHidden = hideHiddenBox.isChecked
            if (hasParent) {
                rows.add(Row(KIND_PARENT, "..", -1, "⬆ .."))
            }
            rows.add(Row(KIND_NEW_DIR, "", -1, "＋ Новая папка"))
            for (d in dirs) {
                if (hideHidden && d.startsWith(".")) continue
                rows.add(Row(KIND_DIR, d, -1, if (local) "📁 $d" else d))
            }
            if (showFiles) {
                for ((name, size) in files) {
                    if (hideHidden && name.startsWith(".")) continue
                    val suffix = if (size >= 0) " · " + formatSize(size) else ""
                    rows.add(Row(KIND_FILE, name, size, "📄 $name$suffix"))
                }
            }
            adapter.notifyDataSetChanged()
        }

        fun setBusy(busy: Boolean) {
            statusView.text = if (busy) Tr.t("Загрузка…") else ""
            chooseButton.isEnabled = !busy
        }

        fun showError(message: String) {
            statusView.text = Tr.t("Ошибка: $message")
            Toast.makeText(activity, Tr.t(message), Toast.LENGTH_LONG).show()
        }

        fun load(path: String) {
            val mySeq = ++seq
            setBusy(true)
            pathView.text = path
            if (local) {
                val dir = File(path)
                // Папки может уже не быть (например, незашифрованные данные удалили после
                // шифрованной отправки) — открываем ближайшую существующую родительскую,
                // а не корень устройства: назначение обычно остаётся, а в нём лежат подпапки.
                var up: File? = dir
                while (up != null && !(up.isDirectory && up.canRead())) up = up.parentFile
                val target = up ?: Environment.getExternalStorageDirectory()
                    ?.takeIf { it.isDirectory }
                if (target == null) {
                    setBusy(false)
                    showError("Папка недоступна: $path")
                    return
                }
                val list = target.listFiles()
                if (list == null) {
                    setBusy(false)
                    showError("Нет доступа к папке ${target.absolutePath}")
                    return
                }
                if (mySeq != seq) return
                currentDir = target
                currentPath = target.absolutePath
                hasParent = target.parentFile != null && target.absolutePath != "/"
                dirs.clear()
                files.clear()
                for (f in list) {
                    if (f.isDirectory) dirs.add(f.name)
                    else files.add(f.name to f.length())
                }
                dirs.sortBy { it.lowercase() }
                files.sortBy { it.first.lowercase() }
                pathView.text = currentPath
                val shownDirs = dirs.count { !(hideHiddenBox.isChecked && it.startsWith(".")) }
                val shownFiles = if (showFilesBox.isChecked) files.count { !(hideHiddenBox.isChecked && it.first.startsWith(".")) } else 0
                setBusy(false)
                statusView.text = Tr.t("Папок: $shownDirs, файлов: $shownFiles")
                render()
            } else if (profile.access == Access.SFTP) {
                val prompt = HostKeyPromptUi.create(activity)
                Thread {
                    val res = SftpLs.list(activity, profile, path, prompt)
                    activity.runOnUiThread {
                        if (activity.isFinishing || mySeq != seq) return@runOnUiThread
                        if (res.error != null) {
                            setBusy(false)
                            showError(res.error ?: "ошибка SFTP")
                            return@runOnUiThread
                        }
                        currentPath = res.path.ifEmpty { path }
                        hasParent = currentPath != "/"
                        dirs.clear()
                        dirs.addAll(res.dirs.sortedBy { it.lowercase() })
                        files.clear()
                        for (f in res.files.sortedBy { it.name.lowercase() }) {
                            files.add(f.name to f.size)
                        }
                        pathView.text = currentPath
                        val shownDirs = dirs.count { !(hideHiddenBox.isChecked && it.startsWith(".")) }
                        val shownFiles = if (showFilesBox.isChecked) files.count { !(hideHiddenBox.isChecked && it.first.startsWith(".")) } else 0
                        setBusy(false)
                        statusView.text = Tr.t("Папок: $shownDirs, файлов: $shownFiles")
                        render()
                    }
                }.start()
            } else {
                val host = profile.host
                val port = if (profile.ftpSecure) profile.ftpsPort else profile.ftpPort
                val user = profile.ftpUser
                val secure = profile.ftpSecure
                val knownFp = profile.ftpFingerprint
                val profileId = profile.id
                Thread {
                    val pass = Secrets.ftpPassword(activity, profileId)
                    val res = try {
                        FtpLs.list(host, port, user, pass, path, secure, knownFp, ftpPrompt)
                    } finally {
                        KeystoreSecret.wipe(pass)
                    }
                    activity.runOnUiThread {
                        if (activity.isFinishing || mySeq != seq) return@runOnUiThread
                        if (res.error != null) {
                            setBusy(false)
                            showError(res.error ?: "ошибка FTP")
                            return@runOnUiThread
                        }
                        // FTPS: при первом подключении запоминаем отпечаток сертификата (TOFU).
                        val fp = res.fingerprint
                        if (secure && !fp.isNullOrEmpty() && profile.ftpFingerprint.isEmpty()) {
                            profile.ftpFingerprint = fp
                            ProfileStore.save(profile)
                            // Редактор профиля держит отпечаток ещё и у себя: без этого
                            // следующее сохранение формы затёрло бы подтверждённое доверие.
                            onFingerprint?.invoke(fp)
                        }
                        currentPath = path
                        hasParent = path != "/"
                        dirs.clear()
                        dirs.addAll(res.dirs.sortedBy { it.lowercase() })
                        files.clear()
                        for (f in res.files.sortedBy { it.name.lowercase() }) {
                            files.add(f.name to f.size)
                        }
                        pathView.text = path
                        val shownDirs = dirs.count { !(hideHiddenBox.isChecked && it.startsWith(".")) }
                        val shownFiles = if (showFilesBox.isChecked) files.count { !(hideHiddenBox.isChecked && it.first.startsWith(".")) } else 0
                        setBusy(false)
                        statusView.text = Tr.t("Папок: $shownDirs, файлов: $shownFiles")
                        render()
                    }
                }.start()
            }
        }

        fun createFolder() {
            val input = EditText(activity)
            input.inputType = InputType.TYPE_CLASS_TEXT
            input.setSingleLine(true)
            input.hint = Tr.t("Имя папки")
            val pad = (16 * activity.resources.displayMetrics.density).toInt()
            val box = android.widget.FrameLayout(activity)
            box.setPadding(pad, pad / 2, pad, 0)
            box.addView(input)
            val dlg = ThemedDialog.Builder(activity)
                .setTitle("Новая папка")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Создать", null)
                .create()
            dlg.setOnShowListener {
                ThemedDialog.applyTo(dlg)
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val name = input.text.toString().trim()
                    if (name.isEmpty() || name.contains("/")) {
                        Toast.makeText(activity, Tr.t("Недопустимое имя папки"), Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    dlg.dismiss()
                    if (local) {
                        val dir = currentDir
                        if (dir == null) {
                            showError("Папка недоступна")
                            return@setOnClickListener
                        }
                        val target = File(dir, name)
                        if (target.exists()) {
                            Toast.makeText(activity, Tr.t("Такая папка уже есть"), Toast.LENGTH_SHORT).show()
                        } else if (!target.mkdir()) {
                            Toast.makeText(activity, Tr.t("Не удалось создать папку"), Toast.LENGTH_LONG).show()
                        }
                        load(currentPath)
                    } else if (profile.access == Access.SFTP) {
                        val parent = currentPath
                        val full = if (parent.endsWith("/")) parent + name else "$parent/$name"
                        val prompt = HostKeyPromptUi.create(activity)
                        setBusy(true)
                        Thread {
                            val err = SftpLs.createDir(activity, profile, full, prompt)
                            activity.runOnUiThread {
                                if (activity.isFinishing) return@runOnUiThread
                                if (err != null) {
                                    setBusy(false)
                                    showError(err)
                                } else {
                                    Toast.makeText(activity, Tr.t("Папка создана"), Toast.LENGTH_SHORT).show()
                                    load(parent)
                                }
                            }
                        }.start()
                    } else {
                        val parent = currentPath
                        val full = if (parent.endsWith("/")) parent + name else "$parent/$name"
                        val host = profile.host
                        val port = if (profile.ftpSecure) profile.ftpsPort else profile.ftpPort
                        val user = profile.ftpUser
                        val secure = profile.ftpSecure
                        val knownFp = profile.ftpFingerprint
                        val profileId = profile.id
                        setBusy(true)
                        Thread {
                            val pass = Secrets.ftpPassword(activity, profileId)
                            val err = try {
                                FtpLs.createDir(host, port, user, pass, full, secure, knownFp, ftpPrompt)
                            } finally {
                                KeystoreSecret.wipe(pass)
                            }
                            activity.runOnUiThread {
                                if (activity.isFinishing) return@runOnUiThread
                                if (err != null) {
                                    setBusy(false)
                                    showError(err)
                                } else {
                                    Toast.makeText(activity, Tr.t("Папка создана"), Toast.LENGTH_SHORT).show()
                                    load(parent)
                                }
                            }
                        }.start()
                    }
                }
            }
            dlg.show()
        }

        val dialog = ThemedDialog.Builder(activity)
            .setView(view)
            .setCancelable(true)
            .create()
        if (onClosed != null) {
            // Диалог закрывается в той же активности (onResume не приходит) — сообщаем
            // вызывающему экрану, что окно обзора закрыто: перечитать доверие к ключу/сертификату.
            dialog.setOnDismissListener { onClosed() }
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            val row = rows.getOrNull(position) ?: return@setOnItemClickListener
            when (row.kind) {
                KIND_PARENT -> {
                    if (local) {
                        val p = currentDir?.parentFile?.absolutePath ?: currentPath
                        load(p)
                    } else if (profile.access == Access.SFTP) {
                        load(SftpLs.parentOf(currentPath))
                    } else {
                        load(FtpLs.parentOf(currentPath))
                    }
                }
                KIND_NEW_DIR -> createFolder()
                KIND_DIR -> {
                    if (local) load(File(currentDir, row.name).absolutePath)
                    else load(FtpLs.join(currentPath, row.name))
                }
                KIND_FILE -> {
                    val size = if (row.size >= 0) " · " + formatSize(row.size) else ""
                    Toast.makeText(activity, Tr.t(row.name + size), Toast.LENGTH_SHORT).show()
                }
            }
        }

        showFilesBox.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(PREF_SHOW_FILES, checked).apply()
            render()
            if (isCountText(statusView.text)) {
                val shownDirs = dirs.count { !(hideHiddenBox.isChecked && it.startsWith(".")) }
                val shownFiles = if (checked) files.count { !(hideHiddenBox.isChecked && it.first.startsWith(".")) } else 0
                statusView.text = Tr.t("Папок: $shownDirs, файлов: $shownFiles")
            }
        }
        hideHiddenBox.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(PREF_HIDE_HIDDEN, checked).apply()
            render()
            if (isCountText(statusView.text)) {
                val shownDirs = dirs.count { !(checked && it.startsWith(".")) }
                val shownFiles = if (showFilesBox.isChecked) files.count { !(checked && it.first.startsWith(".")) } else 0
                statusView.text = Tr.t("Папок: $shownDirs, файлов: $shownFiles")
            }
        }

        cancelButton.setOnClickListener { dialog.dismiss() }
        chooseButton.setOnClickListener {
            onPick(toCanonical(currentPath))
            dialog.dismiss()
        }
        switchButton.setOnClickListener {
            if (otherPath.isNullOrBlank()) {
                ThemedDialog.Builder(activity)
                    .setTitle("Папка не выбрана")
                    .setMessage(otherMissingMessage)
                    .setPositiveButton("Понятно", null)
                    .show()
            } else {
                dialog.dismiss()
                onSwitch(otherPath)
            }
        }

        dialog.show()
        load(toNamespace(startPath))
    }

    /**
     * Строка списка обзора: название на всю ширину окна, значок сети — слева от текста
     * (одной картинкой в самом TextView, без отдельного вида в строке — иначе текст
     * переносился заметно раньше правого края).
     */
    private class BrowserAdapter(
        private val activity: Activity,
        private val remote: Boolean,
        private val internet: Boolean,
        private val items: List<Row>
    ) : android.widget.BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
            val row = items[position]
            val d = activity.resources.displayMetrics.density
            val pal = AppTheme.palette()
            val tv = TextView(activity)
            tv.setTextSize(15f)
            tv.setTextColor(pal.textPrimary)
            tv.text = row.text
            tv.gravity = Gravity.CENTER_VERTICAL
            tv.setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
            tv.minimumHeight = (48 * d).toInt()
            if (remote && (row.kind == KIND_DIR || row.kind == KIND_FILE)) {
                val dr = ContextCompat.getDrawable(activity, if (internet) R.drawable.ic_folder_net else R.drawable.ic_net_lan)?.mutate()
                if (dr != null) {
                    val size = (20 * d).toInt()
                    dr.setBounds(0, 0, size, size)
                    // Цвет — как у папок на карточке: жёлтый/синий или акцент по галке «в акцентный цвет».
                    dr.setColorFilter(AppTheme.folderTintColor(internet), android.graphics.PorterDuff.Mode.SRC_IN)
                    tv.setCompoundDrawables(dr, null, null, null)
                    tv.compoundDrawablePadding = (8 * d).toInt()
                }
            }
            tv.layoutParams = android.widget.AbsListView.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            AppTheme.applyTextShadow(tv, d)
            return tv
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format("%.1f ГБ", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1L shl 20 -> String.format("%.1f МБ", bytes / (1024.0 * 1024))
        bytes >= 1024 -> String.format("%.1f КБ", bytes / 1024.0)
        else -> "$bytes Б"
    }
}
