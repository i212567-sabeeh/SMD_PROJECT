package com.leaguex.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** LogOutTest (M15): logging out leaves nothing of the account behind for whoever signs in next. */
@RunWith(AndroidJUnit4::class)
class LogOutTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun loggingOutForgetsThePickedLeagueAndTheWaitingPhoto() = runBlocking {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.picked.pick("c1")
        val waiting = File(app.filesDir, "waiting/photo.jpg").apply { parentFile?.mkdirs(); writeText("jpeg") }

        app.graph.logOut()

        assertNull("the picked league is forgotten", app.graph.picked.id.value)
        assertNull(app.getSharedPreferences("session", Context.MODE_PRIVATE).getString("picked_competition", null))
        assertFalse("the waiting photo is deleted", waiting.exists())
    }
}
