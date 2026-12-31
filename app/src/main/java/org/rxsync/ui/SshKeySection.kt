package org.rxsync.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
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
    private val onDeleted: (key: SshKey) -> Unit,
    /** Файл ключа ждёт парольную фразу: экран запоминает его до ответа окна ввода. */
    private val onPassphraseNeeded: (Uri) -> Unit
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
        val act = activity as? FragmentActivity ?: return
        val keys = SshKeys.all(activity)
        val labels = ArrayList<String>()
        for (k in keys) labels.add(k.name + " (" + k.type + ", " + k.fingerprint.take(20) + "…)")
        labels.add(activity.getString(R.string.ssh_import_file))
        labels.add(activity.getString(R.string.ssh_create_new))
        val selected = SshKeys.get(activity, selectedId(rsync))
        if (selected != null) labels.add(activity.getString(R.string.ssh_delete_item, selected.name))
        ListDialog.show(
            act,
            idOfList(rsync),
            title = activity.getString(R.string.profile_ssh_key_label),
            items = labels
        )
    }

    /** Номер окна списка ключей: с какой стороны профиля его открыли. */
    private fun idOfList(rsync: Boolean): String = ID_LIST + if (rsync) ":r" else ":s"

    /** Выбран пункт списка ключей: ключ, импорт, создание или удаление. */
    fun onSelect(id: String, which: Int) {
        if (!id.startsWith(ID_LIST)) return
        val rsync = id.endsWith(":r")
        val keys = SshKeys.all(activity)
        val selected = SshKeys.get(activity, selectedId(rsync))
        when {
            which < keys.size -> onPicked(rsync, keys[which])
            which == keys.size -> startImport(rsync)
            which == keys.size + 1 -> showCreateDialog(rsync)
            which == keys.size + 2 && selected != null -> confirmDelete(selected)
        }
    }

    private fun showCreateDialog(rsync: Boolean) {
        val act = activity as? FragmentActivity ?: return
        val n = SshKeys.all(activity).size + 1
        InputDialog.show(
            act,
            ID_CREATE + if (rsync) ":r" else ":s",
            title = activity.getString(R.string.ssh_new_title),
            hint = activity.getString(R.string.ssh_key_name),
            initial = activity.getString(R.string.ssh_key_n, n),
            positive = activity.getString(R.string.browser_create),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    /** Создаёт ключ с введённым именем (пустое имя — «Ключ N») в фоновом потоке. */
    private fun createKey(rsync: Boolean, name: String) {
        val keyName = name.trim().ifEmpty { activity.getString(R.string.ssh_key_n, SshKeys.all(activity).size + 1) }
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
                    onPicked(rsync, k)
                    showPublicKey(k)
                } else {
                    Toast.makeText(activity, activity.getString(R.string.ssh_create_failed, err ?: ""), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showPublicKey(key: SshKey) {
        val act = activity as? FragmentActivity ?: return
        ConfirmDialog.show(
            act,
            ID_COPY,
            title = activity.getString(R.string.ssh_created),
            message = activity.getString(R.string.ssh_pub_note) + key.publicKey,
            positive = activity.getString(R.string.ssh_copy),
            negative = activity.getString(R.string.common_done),
            extra = key.publicKey
        )
    }

    private fun confirmDelete(key: SshKey) {
        val act = activity as? FragmentActivity ?: return
        val usedBy = ProfileStore.all().filter { it.sshKeyId == key.id || it.rsyncSshKeyId == key.id }
        if (usedBy.isNotEmpty()) {
            val names = usedBy.joinToString(", ") { it.name.ifBlank { activity.getString(R.string.ssh_no_name) } }
            ConfirmDialog.show(
                act,
                ID_IN_USE,
                title = activity.getString(R.string.ssh_in_use_title),
                message = activity.getString(R.string.ssh_in_use_msg, key.name, names),
                positive = activity.getString(R.string.browser_got_it)
            )
            return
        }
        ConfirmDialog.show(
            act,
            ID_DELETE,
            title = activity.getString(R.string.ssh_delete_title),
            message = activity.getString(R.string.ssh_delete_msg, key.name),
            positive = activity.getString(R.string.main_delete),
            negative = activity.getString(R.string.common_cancel),
            extra = key.id
        )
    }

    /** Ответ окна сообщения или подтверждения секции: удаление ключа и копирование публичного ключа. */
    fun onConfirm(id: String, action: String, extra: String?) {
        if (action != ConfirmDialog.ACTION_POSITIVE) return
        if (id.startsWith(ID_CREATE)) {
            createKey(id.endsWith(":r"), extra.orEmpty())
            return
        }
        when (id) {
            ID_DELETE -> {
                val key = SshKeys.all(activity).firstOrNull { it.id == extra } ?: return
                SshKeys.remove(activity, key.id)
                onDeleted(key)
                Toast.makeText(activity, R.string.ssh_deleted, Toast.LENGTH_SHORT).show()
            }
            ID_COPY -> {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("SSH public key", extra.orEmpty()))
                Toast.makeText(activity, R.string.ssh_pub_copied, Toast.LENGTH_SHORT).show()
            }
        }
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
        val act = activity as? FragmentActivity ?: return
        // Какой файл ждёт парольную фразу, помнит экран: после поворота окно ввода новое.
        onPassphraseNeeded(uri)
        InputDialog.show(
            act,
            ID_PASSPHRASE,
            title = activity.getString(R.string.ssh_pass_title),
            message = activity.getString(R.string.ssh_pass_msg),
            hint = activity.getString(R.string.profile_key_passphrase_label),
            password = true,
            positive = activity.getString(R.string.ssh_next),
            negative = activity.getString(R.string.common_cancel)
        )
    }

    /** Импорт ключа из файла [uri] с введённой парольной фразой. */
    fun importWithPassphrase(uri: Uri, passphrase: String) {
        importFromUri(uri, passphrase.toCharArray())
    }

    private fun showError(msg: String) {
        val act = activity as? FragmentActivity ?: return
        ConfirmDialog.show(
            act,
            ID_ERROR,
            title = activity.getString(R.string.ssh_import_failed_title),
            message = msg,
            positive = activity.getString(R.string.browser_got_it)
        )
    }

    companion object {
        /** Начало номеров окон секции: по нему экран отличает её окна. */
        const val ID_PREFIX = "edit:ssh:"
        private const val ID_IN_USE = ID_PREFIX + "in_use"
        private const val ID_DELETE = ID_PREFIX + "delete"
        private const val ID_COPY = ID_PREFIX + "copy"
        private const val ID_ERROR = ID_PREFIX + "error"
        private const val ID_CREATE = ID_PREFIX + "create"
        private const val ID_LIST = ID_PREFIX + "list"

        /** Окно парольной фразы при импорте ключа: файл ждёт экран в своём состоянии. */
        const val ID_PASSPHRASE = ID_PREFIX + "passphrase"

        /** Код запроса окна выбора файла ключа (обрабатывается в экране). */
        const val REQ_KEY_IMPORT = 3
    }
}
