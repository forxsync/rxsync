package org.rxsync.ui

import android.Manifest
import android.text.Editable
import android.text.TextWatcher
import androidx.core.app.ActivityCompat
import org.rxsync.app.R
import org.rxsync.data.AppSettings
import org.rxsync.data.Schedule
import org.rxsync.ops.TrashRules
import org.rxsync.sync.ScheduleAlarm

internal fun SettingsActivity.setupSwitches() {
        binding.setNotifications.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setNotificationsEnabled(this, checked)
            binding.setSilent.isEnabled = checked
            if (!checked) Notifier.cancelAll(this)
        }
        binding.setSilent.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setNotificationsSilent(this, checked)
        }
        binding.setSysNotif.setOnClickListener { openSystemNotificationSettings() }

        binding.setWifiOnly.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setWifiOnly(this, checked)
            updateWifiUi()
        }
        binding.setWifiSsidOnly.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            // Имя сети Wi-Fi Android даёт прочитать только с разрешением на геолокацию.
            if (checked && !hasLocation()) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    SettingsActivity.REQ_LOCATION
                )
                return@setOnCheckedChangeListener
            }
            AppSettings.setWifiSsidOnly(this, checked)
            updateWifiUi()
        }
        binding.setWifiSsids.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                AppSettings.setWifiSsids(this@setupSwitches, s?.toString() ?: "")
            }
        })

        binding.setChargeOnly.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setChargeOnly(this, checked)
        }
        binding.setBatteryMin.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                val n = s?.toString()?.trim()?.toIntOrNull() ?: return
                AppSettings.setBatteryMin(this@setupSwitches, n)
            }
        })
        binding.setBatteryMin.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) this@setupSwitches.normalizeBatteryMinField()
        }
        binding.setDataSaver.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setDataSaverRule(this, checked)
        }

        binding.setTrashDays.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                // Больше 30 — сразу 30; значение сохраняется при уходе с поля или экрана.
                val n = s?.toString()?.trim()?.toIntOrNull() ?: return
                if (n > TrashRules.DAYS_MAX) binding.setTrashDays.setText(String.format(java.util.Locale.ROOT, "%d", TrashRules.DAYS_MAX))
            }
        })
        binding.setTrashDays.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) this@setupSwitches.normalizeTrashDaysField()
        }

        externalRun.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setExternalRun(this, checked)
        }

        binding.setDeleteGuard.setOnCheckedChangeListener { _, checked ->
            if (loading) return@setOnCheckedChangeListener
            AppSettings.setDeleteGuard(this, checked)
            binding.setDeleteGuardCount.isEnabled = checked
        }
        binding.setDeleteGuardCount.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                val n = s?.toString()?.trim()?.toIntOrNull() ?: return
                AppSettings.setDeleteGuardCount(this@setupSwitches, n)
            }
        })
        binding.setDeleteGuardCount.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) this@setupSwitches.normalizeDeleteGuardField()
        }

        binding.setSchedEnabled.setOnCheckedChangeListener { btn, checked ->
            if (loading) return@setOnCheckedChangeListener
            if (checked) {
                AppSettings.setScheduleEnabled(this, true)
                updateScheduleUi()
                ScheduleAlarm.reload(this)
                return@setOnCheckedChangeListener
            }
            val linked = linkedProfiles()
            if (linked.isEmpty()) {
                AppSettings.setScheduleEnabled(this, false)
                updateScheduleUi()
                ScheduleAlarm.reload(this)
                return@setOnCheckedChangeListener
            }
            ConfirmDialog.show(
                this,
                SettingsActivity.CONFIRM_SCHED_OFF,
                title = getString(R.string.settings_sched_off_title),
                message = getString(
                    R.string.settings_sched_off_msg,
                    profileNames(linked),
                    Schedule.describeRow(this, state.schedRow)
                ),
                positive = getString(R.string.settings_sched_off_btn),
                negative = getString(R.string.common_cancel)
            )
        }
}

/** Поле порога заряда: пустое, нечисловое или вне 0–100 возвращается к сохранённому. */
internal fun SettingsActivity.normalizeBatteryMinField() {
    val n = binding.setBatteryMin.text?.toString()?.trim()?.toIntOrNull()
    if (n != null && n in 0..100) {
        if (n != AppSettings.batteryMin(this)) AppSettings.setBatteryMin(this, n)
        return
    }
    loading = true
    binding.setBatteryMin.setText(String.format(java.util.Locale.ROOT, "%d", AppSettings.batteryMin(this)))
    loading = false
}

/** Поле порога предохранителя: пустое или нечисловое значение возвращается к сохранённому. */
internal fun SettingsActivity.normalizeDeleteGuardField() {
    val n = binding.setDeleteGuardCount.text?.toString()?.trim()?.toIntOrNull()
    if (n != null && n >= 0) {
        if (n != AppSettings.deleteGuardCount(this)) AppSettings.setDeleteGuardCount(this, n)
        return
    }
    loading = true
    binding.setDeleteGuardCount.setText(String.format(java.util.Locale.ROOT, "%d", AppSettings.deleteGuardCount(this)))
    loading = false
}

/** Поле срока хранения корзины: значение в пределах 1–30 сохраняется, иначе в поле возвращается сохранённое раньше. */
internal fun SettingsActivity.normalizeTrashDaysField() {
    val n = binding.setTrashDays.text?.toString()?.trim()?.toIntOrNull()
    if (n != null && n in TrashRules.DAYS_MIN..TrashRules.DAYS_MAX) {
        if (n != AppSettings.trashDays(this)) AppSettings.setTrashDays(this, n)
        return
    }
    loading = true
    binding.setTrashDays.setText(String.format(java.util.Locale.ROOT, "%d", AppSettings.trashDays(this)))
    loading = false
}
