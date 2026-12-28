package org.rxsync.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.data.KeyFiles
import org.rxsync.data.ProfileStore
import org.rxsync.data.SshKey
import org.rxsync.data.SshKeys
import org.rxsync.util.appScope

/**
 * Секция «Ключ SSH» экрана профиля: список ключей и действия с ними — импорт из файла,
 * создание нового (Ed25519), показ публичного ключа, удаление.
 *
 * Экран сообщает, какой ключ выбран у связи (обзор или rsync через SSH) и сколько
 * ключей показывать, а получает результат через [onPicked] и [onDeleted].
 */
class SshKeySection(
    private val activity: Activity,
    /** Id выбранного ключа: true — для rsync через SSH, false — для обзора SFTP. */
    private val selectedId: (rsync: Boolean) -> String,
    /** Выбран ключ: экран ставит его в нужное соединение. */
    private val onPicked: (rsync: Boolean, key: SshKey) -> Unit,
    /** Ключ удалён: экран сбрасывает его из соединений и обновляет подписи. */
    private val onDeleted: (key: SshKey) -> Unit
) {

    /** Для какого соединения открыт список/импорт/создание. */
    private var targetRsync = false

    /** Системное окно выбора файла ключа (открывается из списка). */
    fun startImport(rsync: Boolean) {
        targetRsync = rsync
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        try {
            activity.startActivityForResult(intent, REQ_KEY_IMPORT)
        } catch (e: Exception) {
            Toast.makeText(activity, R.string.ssh_pick_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /** Результат выбора файла: импорт (или вопрос о парольной фразе). */
    fun onFileChosen(uri: Uri) {
        importFromUri(uri, null)
    }

    /** Список ключей и действия с ними. */
    fun show(rsync: Boolean) {
        val keys = SshKeys.all(activity)
        val labels = ArrayList<String>()
        for (k in keys) labels.add(k.name + " (" + k.type + ", " + k.fingerprint.take(20) + "…)")
        labels.add(activity.getString(R.string.ssh_import_file))
        val idxCreate = labels.size
        labels.add(activity.getString(R.string.ssh_create_new))
        val selected = SshKeys.get(activity, selectedId(rsync))
        val idxDelete = labels.size
        if (selected != null) labels.add(activity.getString(R.string.ssh_delete_item, selected.name))
        ThemedDialog.Builder(activity)
            .setTitle(R.string.profile_ssh_key_label)
            .setItems(labels.toTypedArray()) { _, which ->
                when {
                    which < keys.size -> onPicked(rsync, keys[which])
                    which == keys.size -> startImport(rsync)
                    which == idxCreate -> {
                        targetRsync = rsync
                        showCreateDialog()
                    }
                    which == idxDelete -> if (selected != null) confirmDelete(selected)
                }
            }
            .show()
    }

    private fun showCreateDialog() {
        val input = EditText(activity)
        input.setSingleLine(true)
        input.hint = activity.getString(R.string.ssh_key_name)
        val n = SshKeys.all(activity).size + 1
        input.setText(activity.getString(R.string.ssh_key_n, n))
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = FrameLayout(activity)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(input)
        ThemedDialog.Builder(activity)
            .setTitle(R.string.ssh_new_title)
            .setView(box)
            .setPositiveButton(R.string.browser_create) { _, _ ->
                val keyName = input.text.toString().trim().ifEmpty { activity.getString(R.string.ssh_key_n, n) }
                // Ключ создаётся и сохраняется в файл — в фоновом потоке.
                appScope.launch {
                    var created: SshKey? = null
                    var err: String? = null
                    try {
                        created = withContext(Dispatchers.IO) { SshKeys.generate(activity, keyName) }
                    } catch (e: Exception) {
                        err = e.message ?: ""
                    }
                    withContext(Dispatchers.Main) {
                        if (activity.isFinishing) return@withContext
                        val k = created
                        if (k != null) {
                            onPicked(targetRsync, k)
                            showPublicKey(k)
                        } else {
                            Toast.makeText(activity, activity.getString(R.string.ssh_create_failed, err ?: ""), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showPublicKey(key: SshKey) {
        ThemedDialog.Builder(activity)
            .setTitle(R.string.ssh_created)
            .setMessage(activity.getString(R.string.ssh_pub_note) + key.publicKey)
            .setPositiveButton(R.string.ssh_copy) { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("SSH public key", key.publicKey))
                Toast.makeText(activity, R.string.ssh_pub_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.common_done, null)
            .show()
    }

    private fun confirmDelete(key: SshKey) {
        val usedBy = ProfileStore.all().filter { it.sshKeyId == key.id || it.rsyncSshKeyId == key.id }
        if (usedBy.isNotEmpty()) {
            val names = usedBy.joinToString(", ") { it.name.ifBlank { activity.getString(R.string.ssh_no_name) } }
            ThemedDialog.Builder(activity)
                .setTitle(R.string.ssh_in_use_title)
                .setMessage(activity.getString(R.string.ssh_in_use_msg, key.name, names))
                .setPositiveButton(R.string.browser_got_it, null)
                .show()
            return
        }
        ThemedDialog.Builder(activity)
            .setTitle(R.string.ssh_delete_title)
            .setMessage(activity.getString(R.string.ssh_delete_msg, key.name))
            .setPositiveButton(R.string.main_delete) { _, _ ->
                SshKeys.remove(activity, key.id)
                onDeleted(key)
                Toast.makeText(activity, R.string.ssh_deleted, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun importFromUri(uri: Uri, passphrase: CharArray?) {
        appScope.launch {
            // Файл и криптография — в фоновом потоке; итог показываем в главном.
            val res = withContext(Dispatchers.IO) {
                KeyFiles.importFromUri(activity.applicationContext, uri, passphrase)
            }
            withContext(Dispatchers.Main) {
                if (activity.isFinishing) return@withContext
                when (res) {
                    is KeyFiles.Result.Imported -> {
                        onPicked(targetRsync, res.key)
                        Toast.makeText(activity, activity.getString(R.string.ssh_added, res.key.name), Toast.LENGTH_SHORT).show()
                    }
                    KeyFiles.Result.NeedPassphrase -> askPassphrase(uri)
                    is KeyFiles.Result.Failed -> showError(res.message)
                }
            }
        }
    }

    private fun askPassphrase(uri: Uri) {
        val input = EditText(activity)
        input.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.setSingleLine(true)
        input.hint = activity.getString(R.string.profile_key_passphrase_label)
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = FrameLayout(activity)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(input)
        ThemedDialog.Builder(activity)
            .setTitle(R.string.ssh_pass_title)
            .setMessage(R.string.ssh_pass_msg)
            .setView(box)
            .setPositiveButton(R.string.ssh_next) { _, _ ->
                val chars = input.text.toString().toCharArray()
                importFromUri(uri, chars)
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showError(msg: String) {
        ThemedDialog.Builder(activity)
            .setTitle(R.string.ssh_import_failed_title)
            .setMessage(msg)
            .setPositiveButton(R.string.browser_got_it, null)
            .show()
    }

    companion object {
        /** Код запроса окна выбора файла ключа (обрабатывается в экране). */
        const val REQ_KEY_IMPORT = 3
    }
}
