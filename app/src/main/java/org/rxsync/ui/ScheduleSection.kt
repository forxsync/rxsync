package org.rxsync.ui

import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.app.databinding.ActivityEditProfileBinding
import org.rxsync.data.AppSettings
import org.rxsync.data.Schedule
import org.rxsync.sync.ScheduleAlarm

/**
 * Секция «Расписание» экрана профиля: участие профиля в расписании, общее время или своё,
 * строки своего расписания (день недели и время).
 *
 * Экран передаёт строки расписания из своего состояния и сообщает, засчитывается ли
 * правка полей сейчас; об изменении и выборе дня или времени секция сообщает через
 * [onChanged] и [onPicked].
 */
class ScheduleSection(
    private val activity: FragmentActivity,
    binding: ActivityEditProfileBinding,
    /** Профиль связан с ведущим: есть галка «запускать после ведущего». */
    private val isFollower: () -> Boolean,
    /** Строки своего расписания профиля (из состояния экрана). */
    private val rows: () -> MutableList<Schedule.Row>,
    /** Правка полей сейчас засчитывается: экран загружен и не заполняет форму. */
    private val active: () -> Boolean,
    /** Что-то в расписании изменено: экран отмечает правку. */
    private val onChanged: () -> Unit
) {

    private val enabledCheck: CheckBox = binding.schedEnabled
    private val modeGroup: RadioGroup = binding.schedModeGroup
    private val modeGlobal: RadioButton = binding.schedModeGlobal
    private val modeOwn: RadioButton = binding.schedModeOwn
    private val note: TextView = binding.schedNote
    private val ownBlock: View = binding.schedOwnBlock
    private val rowsBox: LinearLayout = binding.schedRows
    private val afterLeader: CheckBox = binding.schedAfterLeader

    init {
        enabledCheck.setOnCheckedChangeListener { _, _ -> changed() }
        afterLeader.setOnCheckedChangeListener { _, _ -> changed() }
        modeGroup.setOnCheckedChangeListener { _, _ -> changed() }
        binding.schedAdd.setOnClickListener {
            rows().add(Schedule.Row())
            update()
            onChanged()
        }
    }

    private fun changed() {
        if (!active()) return
        update()
        onChanged()
    }

    /** Профиль участвует в расписании. */
    val enabled: Boolean get() = enabledCheck.isChecked

    /** Запускать профиль после ведущего (только у связанного профиля). */
    val afterLeaderChecked: Boolean get() = afterLeader.isChecked

    /** Своё расписание у профиля (а не общее время из настроек). */
    val own: Boolean get() = modeOwn.isChecked

    /** Показывает значения расписания профиля (или черновика экрана). */
    fun show(enabled: Boolean, afterLeader: Boolean, own: Boolean) {
        if (own) modeOwn.isChecked = true else modeGlobal.isChecked = true
        enabledCheck.isChecked = enabled
        this.afterLeader.isChecked = afterLeader
        this.afterLeader.visibility = if (isFollower()) View.VISIBLE else View.GONE
    }

    /** Перерисовывает блок по текущим значениям: видимость частей, пояснение, строки. */
    fun update() {
        val enabled = enabledCheck.isChecked
        val own = modeOwn.isChecked
        val ui = ProfileVisibility.scheduleUi(isFollower(), enabled, own)
        afterLeader.visibility = if (ui.afterLeader) View.VISIBLE else View.GONE
        modeGroup.visibility = if (ui.modeGroup) View.VISIBLE else View.GONE
        ownBlock.visibility = if (ui.ownBlock) View.VISIBLE else View.GONE
        when (ProfileVisibility.scheduleNote(
            follower = isFollower(),
            enabled = enabled,
            own = own,
            afterLeader = afterLeader.isChecked,
            generalEnabled = AppSettings.scheduleEnabled(activity)
        )) {
            ProfileVisibility.SchedNote.LINKED_AFTER -> note.text = activity.getString(R.string.edit_sched_after)
            ProfileVisibility.SchedNote.LINKED_OFF -> note.text = activity.getString(R.string.edit_sched_linked_off)
            ProfileVisibility.SchedNote.OFF -> note.text = activity.getString(R.string.edit_sched_off)
            ProfileVisibility.SchedNote.OWN -> note.text = activity.getString(R.string.edit_sched_own)
            ProfileVisibility.SchedNote.GENERAL_OFF -> note.text = activity.getString(R.string.edit_sched_general_off)
            ProfileVisibility.SchedNote.GENERAL -> note.text = activity.getString(
                R.string.edit_sched_general,
                Schedule.describeRow(activity, ScheduleAlarm.generalRow(activity))
            )
        }
        if (enabled && own) {
            ScheduleEditorUi.build(activity, rowsBox, rows()) {
                onChanged()
                update()
            }
        } else {
            rowsBox.removeAllViews()
        }
    }

    /** Номер сценария окна — выбор дня недели или времени в строке расписания. */
    fun handles(id: String): Boolean =
        id.startsWith(ScheduleEditorUi.DAY_PREFIX) || id.startsWith(ScheduleEditorUi.TIME_PREFIX)

    /** Выбор дня недели или времени в строке расписания профиля. */
    fun onPicked(id: String, action: String, extra: String?) {
        val list = rows()
        if (id.startsWith(ScheduleEditorUi.DAY_PREFIX)) {
            if (action != ConfirmDialog.ACTION_SELECT) return
            val i = ScheduleEditorUi.rowIndexOf(id, ScheduleEditorUi.DAY_PREFIX)
            val which = extra?.toIntOrNull() ?: return
            val row = list.getOrNull(i) ?: return
            list[i] = row.copy(day = which + 1)
        } else {
            if (action != ConfirmDialog.ACTION_POSITIVE) return
            val i = ScheduleEditorUi.rowIndexOf(id, ScheduleEditorUi.TIME_PREFIX)
            val time = TimePickDialog.parse(extra) ?: return
            val row = list.getOrNull(i) ?: return
            list[i] = row.copy(hour = time.first, minute = time.second)
        }
        onChanged()
        update()
    }
}
