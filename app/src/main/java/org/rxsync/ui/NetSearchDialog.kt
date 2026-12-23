package org.rxsync.ui

import android.app.Activity
import android.app.AlertDialog
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import org.rxsync.app.R
import org.rxsync.net.NetDiscovery

/** Диалог «Поиск в сети»: устройства из mDNS и SSDP, тап подставляет адрес в поле. */
object NetSearchDialog {

    fun show(activity: Activity, onPick: (String) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_net_search, null)
        val status = view.findViewById<TextView>(R.id.net_status)
        val hint = view.findViewById<TextView>(R.id.net_hint)
        val list = view.findViewById<ListView>(R.id.net_list)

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
                if (!finished) status.text = Tr.t("Найдено: ${found.size}")
            }

            override fun onFinished() {
                finished = true
                if (devices.isEmpty()) {
                    status.text = Tr.t("Поиск завершён: ничего не найдено")
                    hint.visibility = View.VISIBLE
                } else {
                    status.text = Tr.t("Поиск завершён. Выберите устройство")
                    hint.visibility = View.GONE
                }
            }
        })

        val dialog = ThemedDialog.Builder(activity)
            .setTitle("Поиск в сети")
            .setView(view)
            .setNegativeButton("Закрыть", null)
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
