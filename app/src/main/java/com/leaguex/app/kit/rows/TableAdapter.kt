package com.leaguex.app.kit.rows

import android.graphics.Color
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.leaguex.app.R
import com.leaguex.app.data.TableRow
import com.leaguex.app.databinding.ItemTableHeadBinding
import com.leaguex.app.databinding.ItemTableRowBinding
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.crest

/**
 * The league table (ui.js tableHead and tableRow): the heading, then one row per team. [short] drops W, D and L
 * (12 League page), and [head] false leaves the heading out (02 Welcome). The [highlight] team's row is tinted,
 * and a dashed line follows the row at [playoffAfter].
 */
class TableAdapter(
    private val rows: List<TableRow>,
    private val short: Boolean = false,
    private val highlight: String? = null,
    private val playoffAfter: Int? = null,
    private val onClick: ((TableRow) -> Unit)? = null,
    private val head: Boolean = true,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val headerCount = if (head) 1 else 0

    override fun getItemCount() = rows.size + headerCount

    override fun getItemViewType(position: Int) = if (position < headerCount) HEAD else ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        if (viewType == HEAD) BindingHolder(parent.inflateRow(ItemTableHeadBinding::inflate))
        else BindingHolder(parent.inflateRow(ItemTableRowBinding::inflate))

    @Suppress("UNCHECKED_CAST")
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (getItemViewType(position) == HEAD) {
            val binding = (holder as BindingHolder<ItemTableHeadBinding>).binding
            listOf(binding.w, binding.d, binding.l).forEach { it.isVisible = !short }
            return
        }
        val row = rows[position - headerCount]
        bindRow((holder as BindingHolder<ItemTableRowBinding>).binding, row)
    }

    private fun bindRow(b: ItemTableRowBinding, row: TableRow) {
        b.pos.text = row.pos.toString()
        b.crest.crest(row.code)
        b.teamName.text = Teams.name(row.code)
        b.p.text = row.p.toString()
        b.w.text = row.w.toString()
        b.d.text = row.d.toString()
        b.l.text = row.l.toString()
        listOf(b.w, b.d, b.l).forEach { it.isVisible = !short }
        b.gd.text = goalDifference(row.gd)
        b.pts.text = row.pts.toString()
        val background = if (row.code == highlight) ContextCompat.getColor(b.root.context, R.color.tint) else Color.TRANSPARENT
        b.root.setBackgroundColor(background)
        b.playoffLine.isVisible = playoffAfter == row.pos
        clickable(b.root, row, onClick)
    }

    private companion object {
        const val HEAD = 0
        const val ROW = 1
    }
}

/** "+7", "0" or "−8", with a true minus sign as ui.js writes it. */
fun goalDifference(gd: Int): String = when {
    gd > 0 -> "+$gd"
    gd < 0 -> "−${-gd}"
    else -> "0"
}
