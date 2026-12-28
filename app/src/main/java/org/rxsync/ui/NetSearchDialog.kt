package org.rxsync.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import org.rxsync.app.R
import org.rxsync.app.databinding.DialogNetSearchBinding
import org.rxsync.net.NetDiscovery

/** Диалог «Поиск в сети»: устройства из mDNS и SSDP, тап подставляет адрес в поле. */
object NetSearchDialog {

    fun show(activity: Activity, onPick: (String) -> Unit) {
        val binding = DialogNetSearchBinding.inflate(LayoutInflater.from(activity))
        val status = binding.netStatus
        val hint = binding.netHint
        val list = binding.netList

        val labels = ArrayList<String>()
        val devices = ArrayList<NetDiscovery.Device>()
        val adapter = ArrayAdapter(activity, R.layout.lab_list_item, labels)
        list.adapter = adapter

        var finished = false
        var closeDialog: (() -> Unit)? = null

        val session = NetDiscovery.Session(activity, object : NetDiscovery.Listener {
            override fun onFound(found: List<NetDiscovery.Device>) {
                devices.clear()
                devices.addAll(found)
                labels.clear()
                for (d in found) labels.add(d.caption)
                adapter.notifyDataSetChanged()
                if (!finished) status.text = activity.getString(R.string.net_search_found, found.size)
            }

            override fun onFinished() {
                finished = true
                if (devices.isEmpty()) {
                    status.text = activity.getString(R.string.net_search_nothing)
                    hint.visibility = View.VISIBLE
                } else {
                    status.text = activity.getString(R.string.net_search_pick)
                    hint.visibility = View.GONE
                }
            }
        })

        val dialog = ThemedDialog.Builder(activity)
            .setTitle(R.string.profile_net_search)
            .setView(binding.root)
            .setNegativeButton(R.string.common_close, null)
            .create()
        closeDialog = { dialog.dismiss() }
        dialog.setOnDismissListener { session.stop() }

        list.setOnItemClickListener { _, _, position, _ ->
            val d = devices.getOrNull(position) ?: return@setOnItemClickListener
            onPick(d.host)
            closeDialog?.invoke()
        }

        dialog.show()
        session.start()
    }
}
