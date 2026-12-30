package org.rxsync.ui

import android.view.View
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rxsync.app.R
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.ProfileStore
import org.rxsync.data.SshPaths
import org.rxsync.sync.FoundArchive
import org.rxsync.sync.RestoreArchive
import org.rxsync.sync.RestoreRunner
import org.rxsync.sync.RestoreSessions
import org.rxsync.sync.ArchiveManifest
import org.rxsync.util.Storage
import java.io.File

private val RestoreActivity.act: RestoreActivity get() = this

/** Восстановление: шаг 1 — поиск архивов профиля и выбор архива. */

    // ---------- шаг 1: поиск архивов профиля ----------

    internal fun RestoreActivity.startScan() {
        val cands = RestoreRunner.candidates(profile)
        if (cands.isEmpty()) {
            showNotFound(getString(R.string.restore_not_found))
            return
        }
        state.scanning = true
        binding.restoreScanStatus.text = getString(R.string.restore_scanning)
        val prompt = HostKeyPromptUi.create()
        val log = { line: String -> appendLog(line) }
        val gen = ++state.scanSeq
        uiScope.launch {
            val newly = ArrayList<FoundArchive>()
            var err: String? = null
            try {
                withContext(Dispatchers.IO) {
                    for (c in cands) {
                        val s = sessions.forSide(c.local, prompt, log)
                        val idx = s.readIndex(c.archiveDir) ?: continue
                        newly.add(RestoreArchive.makeFound(act, profile.id, c.local, c.archiveDir, idx))
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            if (isFinishing || gen != state.scanSeq) {
                state.wipe(newly)
                return@launch
            }
            state.scanning = false
            state.wipe(state.autoFound)
            state.autoFound.clear()
            state.autoFound.addAll(newly)
            state.found.clear()
            state.found.addAll(newly)
            if (err != null) {
                showNotFound(getString(R.string.restore_err_scan, err))
                binding.restoreStatus.text = ""
            } else if (state.found.isEmpty()) {
                showNotFound(getString(R.string.restore_not_found))
            } else {
                binding.restoreScanStatus.text = if (state.found.size == 1) getString(R.string.restore_found_one) else getString(R.string.restore_found_many, state.found.size)
                showSource(true, getString(R.string.restore_pick_other))
                scanningDone()
            }
        }
    }

    /**
     * Архивы в выбранной вручную папке (на устройстве или на сервере). Найденное
     * автопоиском не теряется: если в этой папке архивов нет — возвращается прежний список.
     */
    internal fun RestoreActivity.scanFolder(local: Boolean, folder: String) {
        if (state.scanning || state.running) return
        val f = folder.trim()
        if (f.isEmpty()) return
        resetSelection()
        binding.restoreArchives.removeAllViews()
        setSourceFolder(local, f)
        state.scanning = true
        showSource(false, null)
        binding.restoreScanStatus.text = getString(R.string.restore_scanning_in, f)
        binding.restoreStatus.text = ""
        val prompt = HostKeyPromptUi.create()
        val log = { line: String -> appendLog(line) }
        val gen = ++state.scanSeq
        uiScope.launch {
            val newly = ArrayList<FoundArchive>()
            var err: String? = null
            try {
                withContext(Dispatchers.IO) {
                    val s = sessions.forSide(local, prompt, log)
                    for ((dir, idx) in RestoreArchive.archivesIn(s, f)) {
                        newly.add(RestoreArchive.makeFound(act, profile.id, local, dir, idx))
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
            }
            if (isFinishing || gen != state.scanSeq) {
                state.wipe(newly)
                return@launch
            }
            state.scanning = false
            if (err != null || newly.isEmpty()) {
                val msg = if (err != null) getString(R.string.restore_err_open_folder, err)
                else getString(R.string.restore_no_archives_in, f)
                state.wipe(newly)
                // Прежний список (найденный автоматически) возвращаем на место.
                state.found.clear()
                state.found.addAll(state.autoFound)
                state.selected = null
                showKeyBlock(false)
                binding.restoreSummary.visibility = View.GONE
                // Список снова прежний — и папка в блоке «Откуда восстановить» тоже.
                refreshSourceDefault()
                buildArchiveRows()
                binding.restoreScanStatus.text = msg
                showSource(true, if (state.found.isEmpty()) null else getString(R.string.restore_pick_other))
                updateStart()
                return@launch
            }
            state.found.clear()
            state.found.addAll(newly)
            binding.restoreScanStatus.text = if (state.found.size == 1) getString(R.string.restore_found_one) else getString(R.string.restore_found_many, state.found.size)
            showSource(true, getString(R.string.restore_pick_other))
            scanningDone()
        }
    }

    internal fun RestoreActivity.scanningDone() {
        state.selected = null
        showKeyBlock(false)
        binding.restoreSummary.visibility = View.GONE
        updateStart()
        buildArchiveRows()
        if (state.found.size == 1) select(0)
    }

    /** Автопоиск ничего не нашёл: подсказка и ручной выбор («Откуда восстановить»). */
    internal fun RestoreActivity.showNotFound(text: String) {
        resetSelection()
        state.wipe(state.found)
        state.found.clear()
        binding.restoreArchives.removeAllViews()
        binding.restoreScanStatus.text = text
        showSource(true, null)
        updateStart()
    }

    /** Блок «Откуда восстановить»: заголовок, ссылка на назначение профиля и кнопка «Выбрать папку…». */
    internal fun RestoreActivity.showSource(show: Boolean, hint: String?) {
        val v = if (show) View.VISIBLE else View.GONE
        binding.restoreSourceTitle.visibility = v
        binding.restoreSourcePick.visibility = v
        binding.restoreSourceDefault.visibility = if (show && state.sourceFolder != null) View.VISIBLE else View.GONE
        val hv = if (show && !hint.isNullOrEmpty()) View.VISIBLE else View.GONE
        binding.restoreSourceHint.visibility = hv
        if (hint != null) binding.restoreSourceHint.text = hint
    }

    /** Папка, по которой показан список: назначение профиля (просто текст, не ссылка). */
    internal fun RestoreActivity.refreshSourceDefault() {
        setSourceFolder(archiveSideLocal(), profile.destination.trim())
    }

    /** Папка, из которой взят текущий список архивов (назначение профиля или выбранная вручную). */
    internal fun RestoreActivity.setSourceFolder(local: Boolean, folder: String) {
        state.sourceLocal = local
        state.sourceFolder = folder.ifEmpty { null }
        val f = state.sourceFolder
        binding.restoreSourceDefault.text = when {
            f == null -> ""
            local -> f
            else -> getString(R.string.restore_server_prefix, f)
        }
    }

    /** С какой папки начинать ручной обзор: всегда с назначения профиля. */
    internal fun RestoreActivity.sourceStartLocal(): String =
        RestoreRules.sourceStartLocal(archiveSideLocal(), profile.destination, Storage.startDir(this))

    internal fun RestoreActivity.sourceStartServer(): String =
        RestoreRules.sourceStartServer(archiveSideLocal(), profile.destination)

    internal fun RestoreActivity.buildArchiveRows() {
        binding.restoreArchives.removeAllViews()
        val pal = AppTheme.palette()
        val density = resources.displayMetrics.density
        for ((i, f) in state.found.withIndex()) {
            val row = TextView(this)
            val mark = if (f === state.selected) "●" else "○"
            val info = f.manifest?.let { m ->
                " · ${Fmt.files(this, m.entries.size)} · ${Fmt.bytes(this, m.entries.sumOf { it.size })}"
            } ?: (" · " + getString(R.string.restore_need_pass))
            val where = if (f.local) "" else " " + getString(R.string.restore_where_server)
            row.text = getString(R.string.restore_item_row, mark, f.name, info, where, f.archiveDir)
            row.textSize = 14f
            row.setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            row.setTextColor(if (f === state.selected) pal.accent else pal.textPrimary)
            row.setOnClickListener {
                if (!state.running) select(i)
            }
            binding.restoreArchives.addView(row)
        }
    }

    internal fun RestoreActivity.select(i: Int) {
        if (i !in state.found.indices) return
        state.selected = state.found[i]
        buildArchiveRows()
        val f = state.found[i]
        val m = f.manifest
        val key = f.dataKey
        if (m != null && key != null) {
            showKeyBlock(false)
            showSummary(m, f.index.time)
            binding.restoreStatus.text = ""
        } else {
            showKeyBlock(true)
            binding.restoreSummary.visibility = View.VISIBLE
            binding.restoreSummary.text = getString(R.string.restore_key_needed)
            binding.restorePassword.setText("")
        }
        updateStart()
    }

    /** Снимает выбор (ключи найденных архивов остаются, пока список не заменён). */
    internal fun RestoreActivity.resetSelection() {
        state.selected = null
        showKeyBlock(false)
        binding.restoreSummary.visibility = View.GONE
        binding.restoreStart.isEnabled = false
    }

    /** Блок пароля: подпись, поле и кнопка «Открыть архив». */
    internal fun RestoreActivity.showKeyBlock(show: Boolean) {
        state.keyPrompt = show
        val v = if (show) View.VISIBLE else View.GONE
        binding.restorePassLabel.visibility = v
        binding.restorePassword.visibility = v
        binding.restoreOpen.visibility = v
    }

    internal fun RestoreActivity.showSummary(m: ArchiveManifest, indexTime: Long) {
        val bytes = m.entries.sumOf { it.size }
        binding.restoreSummary.visibility = View.VISIBLE
        val summary = getString(R.string.restore_summary, Fmt.files(this, m.entries.size), Fmt.bytes(this, bytes))
        binding.restoreSummary.text = if (indexTime > 0) {
            getString(R.string.restore_summary_with_date, summary, getString(R.string.restore_index_date, Fmt.dateTime(indexTime)))
        } else {
            summary
        }
    }

    internal fun RestoreActivity.openWithPassword() {
        val f = state.selected ?: return
        val pwd = binding.restorePassword.text.toString()
        if (pwd.isEmpty()) {
            Toast.makeText(this, getString(R.string.restore_enter_pass), Toast.LENGTH_SHORT).show()
            return
        }
        if (!binding.restoreOpen.isEnabled) return
        binding.restoreOpen.isEnabled = false
        binding.restoreStatus.text = getString(R.string.restore_opening)
        val chars = pwd.toCharArray()
        uiScope.launch {
            // Разбор индекса — в фоновом потоке; окно — в главном.
            val res = withContext(Dispatchers.IO) { RestoreArchive.openWithPassword(f.index.bytes, chars) }
            if (isFinishing) {
                (res as? RestoreArchive.OpenResult.Opened)?.key?.let { TransitCrypto.wipe(it) }
                return@launch
            }
            binding.restoreOpen.isEnabled = true
            when (res) {
                is RestoreArchive.OpenResult.Failed -> binding.restoreStatus.text = res.message
                is RestoreArchive.OpenResult.Opened -> {
                    f.manifest = res.manifest
                    f.dataKey = res.key
                    binding.restorePassword.setText("")
                    showKeyBlock(false)
                    showSummary(res.manifest, f.index.time)
                    binding.restoreStatus.text = ""
                    updateStart()
                }
            }
        }
    }

