package org.rxsync.ui

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.databinding.ActivityTrashBinding
import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore

/** Окно «Корзина»: объекты, удалённые с этой стороны, — исходный путь, размер, дата; восстановление,
 * удаление и очистка корзины. Просроченное убирается при открытии окна. Логика окна — в [TrashWindow]. */
class TrashActivity : ThemedActivity() {

    private lateinit var window: TrashWindow

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityTrashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ProfileStore.init(this)
        val id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        val profile = ProfileStore.get(id) ?: run { finish(); return }
        val mode = intent.getIntExtra(EXTRA_MODE, MODE_SERVER)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: profile.name
        window = TrashWindow(this, binding)
        ConfirmDialog.listen(this) { cid, action, extra -> window.onConfirm(cid, action, extra) }
        window.open(profile, mode, title)
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_TITLE = "title"

        const val MODE_SERVER = 0
        const val MODE_DEVICE = 1
        const val MODE_BOTH = 2

        /** Открывает окно корзины: [mode] — какая сторона (сервер, устройство или обе). */
        fun start(
            activity: FragmentActivity,
            profile: Profile,
            mode: Int,
            title: String
        ) {
            activity.startActivity(
                Intent(activity, TrashActivity::class.java)
                    .putExtra(EXTRA_ID, profile.id)
                    .putExtra(EXTRA_MODE, mode)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }
}
