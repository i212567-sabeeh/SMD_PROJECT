package com.leaguex.app.across

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.databinding.ActivitySyncStatusBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.StatusKind
import com.leaguex.app.kit.rows.SyncItem
import com.leaguex.app.kit.rows.SyncItemAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showMessage
import com.leaguex.app.screen
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 52 Sync status: the changes saved on this phone that haven't reached the backend yet. Waiting ones upload by
 * themselves once there's a connection; a refused one shows "Upload failed. Tap to retry", and Sync now (or Retry
 * upload) asks for everything to go again.
 */
class SyncStatusActivity : LeagueXActivity() {

    private lateinit var b: ActivitySyncStatusBinding
    private var online = true
    private var defaultSummary: ColorStateList? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySyncStatusBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.sync_title)
        backOn(b.top.back)
        defaultSummary = b.summary.backgroundTintList

        val g = graph
        combine(g.db.outbox().observe(), g.connectivity.online) { items, online -> items to online }.show { (items, online) -> render(items, online) }
        b.sync.setOnClickListener {
            lifecycleScope.launch {
                g.db.outbox().retryAll()
                g.requestSync()
                b.root.showMessage(getString(if (online) R.string.sync_asked else R.string.sync_when_online))
            }
        }
    }

    private fun render(items: List<OutboxItem>, online: Boolean) {
        this.online = online
        val waiting = items.filter { it.state == OutboxItem.PENDING }
        val failed = items.filter { it.state == OutboxItem.FAILED }
        b.offline.root.isVisible = !online
        b.content.updatePadding(top = dp(if (!online) WAITING_TOP else FAILED_TOP))

        val problem = failed.isNotEmpty()
        b.summaryGlyph.isVisible = !problem
        b.summaryIcon.isVisible = problem
        b.summary.backgroundTintList = if (problem) ColorStateList.valueOf(ContextCompat.getColor(this, R.color.error_bg)) else defaultSummary
        when {
            problem -> {
                b.summaryTitle.text = resources.getQuantityString(R.plurals.sync_failed_count, failed.size, failed.size)
                b.summaryBody.setText(R.string.sync_failed_body)
            }
            waiting.isNotEmpty() && !online -> {
                b.summaryTitle.text = resources.getQuantityString(R.plurals.sync_waiting_count, waiting.size, waiting.size)
                b.summaryBody.setText(R.string.sync_offline_body)
            }
            waiting.isNotEmpty() -> {
                b.summaryTitle.text = resources.getQuantityString(R.plurals.sync_uploading, waiting.size, waiting.size)
                b.summaryBody.setText(R.string.sync_online_body)
            }
            else -> {
                b.summaryTitle.setText(R.string.sync_all_done)
                b.summaryBody.setText(R.string.sync_all_done_body)
            }
        }

        b.itemsLabel.isVisible = waiting.isNotEmpty()
        b.itemsLabel.setText(R.string.sync_waiting)
        b.items.isVisible = waiting.isNotEmpty()
        b.items.showRows(SyncItemAdapter(waiting.map { row(it, failed = false) }))
        b.failedItems.isVisible = problem
        val failedRows = failed.map { it to row(it, failed = true) }
        b.failedItems.showRows(SyncItemAdapter(failedRows.map { it.second }, onRetry = { tapped -> failedRows.firstOrNull { it.second === tapped }?.first?.let(::retry) }))

        b.sync.isEnabled = items.isNotEmpty()
        b.sync.setText(if (problem) R.string.sync_retry else R.string.sync_now)
        b.sync.setIconResource(if (problem) R.drawable.ic_refresh else R.drawable.ic_sync)
    }

    private fun row(item: OutboxItem, failed: Boolean) = SyncItem(
        icon = when (item.kind) {
            OutboxItem.EVENT_INSERT, OutboxItem.EVENT_DELETE -> R.drawable.ic_sports_soccer
            OutboxItem.MATCH_STATE -> R.drawable.ic_timer
            OutboxItem.LINEUPS -> R.drawable.ic_groups
            OutboxItem.PHOTO -> R.drawable.ic_image
            else -> R.drawable.ic_account_circle
        },
        title = item.label,
        meta = item.detail,
        status = StatusKind.WAITING,
        statusText = getString(R.string.sync_waiting),
        failed = failed,
    )

    private fun retry(item: OutboxItem) {
        lifecycleScope.launch {
            graph.db.outbox().retry(item.id)
            graph.requestSync()
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val WAITING_TOP = 16
        const val FAILED_TOP = 8
    }
}

/** The offline banner (ui.js offlineBanner) is a way into 52 Sync status: tapping it shows what's waiting to upload. */
fun View.opensSyncStatus() {
    setOnClickListener { context.startActivity(context.screen(SyncStatusActivity::class)) }
}
