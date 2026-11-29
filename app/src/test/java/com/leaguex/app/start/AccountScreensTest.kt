package com.leaguex.app.start

import android.content.Intent
import android.widget.Button
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.Extras
import com.leaguex.app.FlowHarness.drainStarted
import com.leaguex.app.FlowHarness.open
import com.leaguex.app.LeagueXApp
import com.leaguex.app.R
import com.leaguex.app.TestViews
import com.leaguex.app.fakes
import com.leaguex.app.home.HomeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Splash, Confirm email and Reset password, against the fake accounts server. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class AccountScreensTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()
    private val auth get() = app.graph.fakes.auth

    @Test
    fun aSavedSessionOpensHome() {
        auth.signedInAs = "u1"
        open(SplashActivity::class)
        assertEquals(HomeActivity::class.java.name, firstStarted())
    }

    @Test
    fun noSessionOpensWelcome() {
        open(SplashActivity::class)
        assertEquals(WelcomeActivity::class.java.name, firstStarted())
    }

    @Test
    fun confirmWaitsForAFullCode() {
        val screen = open(Intent(app, ConfirmEmailActivity::class.java).putExtra(Extras.EMAIL, "usman@example.com"))
        val code = screen.findViewById<EditText>(R.id.code)
        val confirm = screen.findViewById<Button>(R.id.confirm)
        code.setText("12345")
        assertFalse(confirm.isEnabled)
        code.setText("123 456")
        assertTrue(confirm.isEnabled)
        assertTrue(TestViews.textOf(screen.window.decorView).contains("usman@example.com"))
    }

    @Test
    fun aConfirmedEmailEndsTheSignUpScreens() {
        val screen = open(Intent(app, ConfirmEmailActivity::class.java).putExtra(Extras.EMAIL, "usman@example.com"))
        screen.findViewById<EditText>(R.id.code).setText("123456")
        screen.findViewById<Button>(R.id.confirm).performClick()
        TestViews.idle()
        assertEquals(listOf("confirmSignUp usman@example.com 123456"), auth.calls)
        val welcome = drainStarted().single()
        assertEquals(WelcomeActivity::class.java.name, welcome.component?.className)
        assertTrue("Welcome passes on to Get started", welcome.hasExtra(Extras.THEN))
    }

    @Test
    fun aBadResetCodeSaysSo() {
        auth.failWith = "otp_expired"
        val screen = open(Intent(app, ResetPasswordActivity::class.java).putExtra(Extras.EMAIL, "usman@example.com"))
        screen.findViewById<EditText>(R.id.code).setText("123456")
        screen.findViewById<EditText>(R.id.password).setText("newpass12")
        screen.findViewById<Button>(R.id.save).performClick()
        TestViews.idle()
        assertTrue(TestViews.textOf(screen.window.decorView).contains(app.getString(R.string.auth_bad_code)))
    }

    private fun firstStarted(): String? {
        TestViews.idle()
        return drainStarted().firstOrNull()?.component?.className
    }
}
