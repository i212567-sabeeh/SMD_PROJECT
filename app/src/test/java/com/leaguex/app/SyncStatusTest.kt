package com.leaguex.app

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.across.SyncStatusActivity
import com.leaguex.app.data.sync.OutboxItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** SyncStatusTest: a change the backend refused says so, and tapping it puts it back in line to upload. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class SyncStatusTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun aFailedUploadCanBeRetried() {
        runBlocking {
            app.graph.db.outbox().upsert(
                OutboxItem("f1", OutboxItem.PHOTO, "{}", "Team logo, Margalla Strikers", "Saved 7:38 pm", state = OutboxItem.FAILED, lastError = "HTTP 403"),
            )
        }
        val screen = FlowHarness.open(app.screen(SyncStatusActivity::class))
        val failedText = app.getString(R.string.row_upload_failed)
        assertTrue("the refusal shows", TestViews.waitFor { TestViews.textOf(screen.window.decorView).contains(failedText) })
        assertTrue(TestViews.textOf(screen.window.decorView).contains("Team logo, Margalla Strikers"))

        val row = screen.findViewById<RecyclerView>(R.id.failedItems).getChildAt(0)
        row.performClick()
        assertTrue("the change waits to upload again", TestViews.waitFor { runBlocking { app.graph.db.outbox().observe().first() }.single().state == OutboxItem.PENDING })
        assertTrue("it moves to the waiting list", TestViews.waitFor { screen.findViewById<View>(R.id.items).let { it.isShown } })
        assertEquals(null, runBlocking { app.graph.db.outbox().observe().first() }.single().lastError)
    }
}
