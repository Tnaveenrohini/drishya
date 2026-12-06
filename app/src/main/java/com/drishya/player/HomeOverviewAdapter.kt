package com.drishya.player

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

internal class HomeOverviewAdapter(
    private val videos: Int,
    private val folders: Int,
    private val openLibrary: () -> Unit,
) : RecyclerView.Adapter<HomeOverviewAdapter.Holder>() {
    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.home_overview_card)
        val counts: TextView = v.findViewById(R.id.home_overview_counts)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_home_overview, parent, false))

    override fun getItemCount() = 1

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.counts.text = holder.counts.context.getString(R.string.count_summary, videos, folders)
        holder.card.setOnClickListener { openLibrary() }
    }
}
