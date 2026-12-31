package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import org.rxsync.app.R
import org.rxsync.app.databinding.DialogImportBinding
import org.rxsync.data.ProfileStore

/**
 * Окно импорта настроек приложения: что делать с профилями и настройками, предупреждения.
 * Переживает поворот экрана.
 *
 * Устроено так же, как [ConfirmDialog]: экран задаёт номер сценария ([show]) и отвечает
 * на него в общем слушателе [ConfirmDialog.listen]. Нажатие «Импортировать» приходит
 * с действием [ConfirmDialog.ACTION_POSITIVE]; в строке extra — выбор через черту:
 * «1|0» значит заменить профили и сохранить текущие настройки. Сами данные импорта
 * лежат в состоянии экрана ([SettingsState.pendingImport]) и по отмене затираются.
 */
object ImportDialog {

    internal const val ARG_REPLACE_PROFILES = "arg_replace_profiles"
    internal const val ARG_REPLACE_SETTINGS = "arg_replace_settings"

    /** Показывает окно импорта. Данные копии должны быть уже положены в состояние экрана. */
    fun show(
        activity: FragmentActivity,
        id: String,
        resultKey: String = ConfirmDialog.RESULT
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val fm = activity.supportFragmentManager
        if (fm.isDestroyed || fm.findFragmentByTag(tagOf(id)) != null) return
        val args = Bundle()
        args.putString(ConfirmDialog.ARG_ID, id)
        args.putString(ConfirmDialog.ARG_RESULT_KEY, resultKey)
        val f = ImportFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_import_$id"

    /** Строка ресурса для предупреждения импорта. */
    internal fun warnRes(w: SettingsRules.ImportWarn): Int = when (w) {
        SettingsRules.ImportWarn.PLAIN -> R.string.settings_import_warn_plain
        SettingsRules.ImportWarn.PLAIN_REPLACE -> R.string.settings_import_warn_plain_replace
        SettingsRules.ImportWarn.NO_PASS -> R.string.settings_import_warn_no_pass
        SettingsRules.ImportWarn.REPLACE -> R.string.settings_import_warn_replace
        SettingsRules.ImportWarn.TRUST -> R.string.settings_import_warn_trust
    }
}

/**
 * Окно импорта настроек (см. [ImportDialog]).
 *
 * Данные копии берутся из состояния экрана, выбор радиокнопок сохраняется в сохранённом
 * состоянии окна, поэтому после поворота окно выглядит так же.
 */
class ImportFragment : DialogFragment() {

    /** Ответ уже отправлен: закрытие окна после нажатия кнопки отменой не считается. */
    private var answered = false

    private var replaceProfiles = true
    private var replaceSettings = true

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val state = ViewModelProvider(requireActivity())[SettingsState::class.java]
        val b = ThemedDialog.Builder(ctx)
        b.setTitle(R.string.settings_import_title)
        val data = state.pendingImport
        if (data == null) {
            // Данных импорта нет (экран создан заново): окно закрывается без ответа.
            Handler(Looper.getMainLooper()).post { dismissAllowingStateLoss() }
            return b.create()
        }
        if (savedInstanceState != null) {
            replaceProfiles = savedInstanceState.getBoolean(ImportDialog.ARG_REPLACE_PROFILES, true)
            replaceSettings = savedInstanceState.getBoolean(ImportDialog.ARG_REPLACE_SETTINGS, true)
        }
        val binding = DialogImportBinding.inflate(layoutInflater)
        binding.importProfilesReplace.isChecked = replaceProfiles
        binding.importProfilesAdd.isChecked = !replaceProfiles
        binding.importSettingsReplace.isChecked = replaceSettings
        binding.importSettingsKeep.isChecked = !replaceSettings
        val warn = binding.importWarn
        val haveProfiles = ProfileStore.all().isNotEmpty()
        val encrypted = state.pendingImportEncrypted

        fun updateWarn() {
            val codes = SettingsRules.importWarnings(
                encrypted = encrypted,
                replace = binding.importProfilesReplace.isChecked,
                hasPasswords = data.hasPasswords,
                profileCount = data.profiles.size,
                haveProfiles = haveProfiles
            )
            warn.text = codes.joinToString("\n\n") { ctx.getString(ImportDialog.warnRes(it)) }
            warn.visibility = if (codes.isEmpty()) View.GONE else View.VISIBLE
        }

        binding.importProfilesGroup.setOnCheckedChangeListener { _, checkedId ->
            replaceProfiles = checkedId == R.id.import_profiles_replace
            updateWarn()
        }
        binding.importSettingsGroup.setOnCheckedChangeListener { _, checkedId ->
            replaceSettings = checkedId == R.id.import_settings_replace
        }
        updateWarn()

        b.setView(binding.root)
        b.setPositiveButton(R.string.settings_import_apply, null)
        b.setNegativeButton(R.string.common_cancel, null)
        val dlg = b.create()
        dlg.setOnShowListener {
            ThemedDialog.applyTo(dlg)
            dlg.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
                val extra = (if (replaceProfiles) "1" else "0") + "|" + (if (replaceSettings) "1" else "0")
                answer(ConfirmDialog.ACTION_POSITIVE, extra)
                dismissAllowingStateLoss()
            }
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                answer(ConfirmDialog.ACTION_CANCEL, null)
                dismissAllowingStateLoss()
            }
        }
        return dlg
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ImportDialog.ARG_REPLACE_PROFILES, replaceProfiles)
        outState.putBoolean(ImportDialog.ARG_REPLACE_SETTINGS, replaceSettings)
    }

    private fun answer(action: String, extra: String?) {
        if (answered) return
        answered = true
        val a = arguments ?: return
        val id = a.getString(ConfirmDialog.ARG_ID) ?: return
        val resultKey = a.getString(ConfirmDialog.ARG_RESULT_KEY) ?: ConfirmDialog.RESULT
        ConfirmDialog.send(parentFragmentManager, resultKey, id, action, extra)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        // Окно закрыто без выбора: кнопка «Назад» или касание мимо окна.
        answer(ConfirmDialog.ACTION_CANCEL, null)
    }
}
