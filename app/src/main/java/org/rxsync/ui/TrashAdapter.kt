package org.rxsync.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.rxsync.app.R
import org.rxsync.app.databinding.ItemTrashBinding
import org.rxsync.ops.TrashEntry

internal class TrashAdapter(
    private val items: List<TrashEntry>,
    private val isPicking: () -> Boolean,
    private val isPicked: (TrashEntry) -> Boolean,
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit
) : RecyclerView.Adapter<TrashAdapter.Holder>() {

    class Holder(val b: ItemTrashBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemTrashBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val e = items[position]
        val ctx: Context = holder.itemView.context
        holder.b.trashName.text = e.original
        holder.b.trashDetail.text = ctx.getString(
            R.string.trash_row,
            BrowserFragment.formatSize(ctx, e.size),
            e.date
        )
        val pick = isPicking()
        holder.b.trashCheck.visibility = if (pick) View.VISIBLE else View.GONE
        holder.b.trashCheck.isChecked = pick && isPicked(e)
        holder.itemView.setOnClickListener { onClick(position) }
        holder.itemView.setOnLongClickListener {
            onLongClick(position)
            true
        }
        ThemePaint.applyShadows(holder.itemView, ctx.resources.displayMetrics.density, true)
    }
}
