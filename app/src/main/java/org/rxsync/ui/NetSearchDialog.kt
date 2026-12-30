package org.rxsync.ui

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import org.rxsync.app.R
import org.rxsync.app.databinding.DialogNetSearchBinding
import org.rxsync.net.NetDevices
import org.rxsync.net.NetDiscovery

/**
 * Окно «Поиск в сети»: устройства из mDNS и SSDP, выбор подставляет адрес в поле.
 * Переживает поворот экрана.
 *
 * Устроено так же, как [ConfirmDialog]: экран задаёт номер сценария ([show]) и отвечает
 * на него в общем слушателе [ConfirmDialog.listen]. Выбор устройства приходит с действием
 * [ConfirmDialog.ACTION_POSITIVE] и адресом в строке extra; закрытие окна — [ConfirmDialog.ACTION_CANCEL].
 */
object NetSearchDialog {

    internal const val ARG_LABELS = "arg_labels"
    internal const val ARG_HOSTS = "arg_hosts"
    internal const val ARG_STATUS = "arg_status"
    internal const val ARG_HINT = "arg_hint"
    internal const val ARG_FINISHED = "arg_finished"

    /** Показывает окно поиска в сети. */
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
        val f = NetSearchFragment()
        f.arguments = args
        f.show(fm, tagOf(id))
    }

    internal fun tagOf(id: String): String = "rx_net_search_$id"
}

/**
 * Окно поиска в сети (см. [NetSearchDialog]).
 *
 * Найденные устройства и надпись состояния сохраняются в сохранённом состоянии окна,
 * поэтому после поворота окно показывает уже найденное; незавершённый поиск продолжается
 * заново. Закрытие окна останавливает поиск.
 */
class NetSearchFragment : DialogFragment() {

    /** Ответ уже отправлен: закрытие окна после выбора отменой не считается. */
    private var answered = false

    private val labels = ArrayList<String>()
    private val hosts = ArrayList<String>()
    private var adapter: ArrayAdapter<String>? = null
    private var status: android.widget.TextView? = null
    private var hintView: View? = null
    private var finished = false
    private var session: NetDiscovery.Session? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val binding = DialogNetSearchBinding.inflate(layoutInflater)
        if (savedInstanceState != null) {
            labels.addAll(savedInstanceState.getStringArrayList(NetSearchDialog.ARG_LABELS).orEmpty())
            hosts.addAll(savedInstanceState.getStringArrayList(NetSearchDialog.ARG_HOSTS).orEmpty())
            finished = savedInstanceState.getBoolean(NetSearchDialog.ARG_FINISHED, false)
            savedInstanceState.getString(NetSearchDialog.ARG_STATUS)?.let { binding.netStatus.text = it }
            if (savedInstanceState.getBoolean(NetSearchDialog.ARG_HINT, false)) {
                binding.netHint.visibility = View.VISIBLE
            }
        }
        val adapter = ArrayAdapter(ctx, R.layout.lab_list_item, labels)
        binding.netList.adapter = adapter
        binding.netList.setOnItemClickListener { _, _, position, _ ->
            val host = hosts.getOrNull(position) ?: return@setOnItemClickListener
            answer(ConfirmDialog.ACTION_POSITIVE, host)
            dismissAllowingStateLoss()
        }
        this.adapter = adapter
        status = binding.netStatus
        hintView = binding.netHint

        val b = ThemedDialog.Builder(ctx)
        b.setTitle(R.string.profile_net_search)
        b.setView(binding.root)
        b.setNegativeButton(R.string.common_close, null)
        val dlg = b.create()
        dlg.setOnShowListener {
            ThemedDialog.applyTo(dlg)
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener {
                answer(ConfirmDialog.ACTION_CANCEL, null)
                dismissAllowingStateLoss()
            }
        }
        return dlg
    }

    override fun onStart() {
        super.onStart()
        if (!finished) startSession()
    }

    override fun onStop() {
        stopSession()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(NetSearchDialog.ARG_LABELS, ArrayList(labels))
        outState.putStringArrayList(NetSearchDialog.ARG_HOSTS, ArrayList(hosts))
        outState.putString(NetSearchDialog.ARG_STATUS, status?.text?.toString())
        outState.putBoolean(NetSearchDialog.ARG_HINT, hintView?.visibility == View.VISIBLE)
        outState.putBoolean(NetSearchDialog.ARG_FINISHED, finished)
    }

    private fun startSession() {
        if (session != null) return
        val ctx = requireContext()
        val s = NetDiscovery.Session(ctx, object : NetDiscovery.Listener {
            override fun onFound(found: List<NetDevices.Device>) {
                labels.clear()
                hosts.clear()
                for (d in found) {
                    labels.add(d.caption)
                    hosts.add(d.host)
                }
                adapter?.notifyDataSetChanged()
                if (!finished) status?.text = ctx.getString(R.string.net_search_found, found.size)
            }

            override fun onFinished() {
                finished = true
                if (hosts.isEmpty()) {
                    status?.text = ctx.getString(R.string.net_search_nothing)
                    hintView?.visibility = View.VISIBLE
                } else {
                    status?.text = ctx.getString(R.string.net_search_pick)
                    hintView?.visibility = View.GONE
                }
            }
        })
        session = s
        s.start()
    }

    private fun stopSession() {
        session?.stop()
        session = null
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
