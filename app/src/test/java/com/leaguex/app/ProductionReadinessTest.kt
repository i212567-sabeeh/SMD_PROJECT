package com.leaguex.app

import android.app.Activity
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.start.SplashActivity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** ProductionReadinessTest: the app is built from real data only, starts on Splash, and every screen survives emptiness. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class ProductionReadinessTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()
    private val sources = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun noScreenUsesSampleData() {
        assertTrue("the sources are found", sources.isNotEmpty())
        val using = sources.filter { it.readText().contains("SampleData") }.map { it.name }
        assertEquals("files still using SampleData", emptyList<String>(), using)
    }

    @Test
    fun theBackendAddressIsNotInTheSources() {
        val hardCoded = sources.filter { it.readText().contains(".supabase.co") }.map { it.name }
        assertEquals("files with a Supabase address", emptyList<String>(), hardCoded)
    }

    @Test
    fun theLauncherIsSplash() {
        assertEquals(SplashActivity::class.java.name, app.packageManager.getLaunchIntentForPackage(app.packageName)?.component?.className)
    }

    /** Signed in, with nothing saved and no extras, every screen opens and shows something instead of crashing. */
    @Test
    fun everyScreenOpensWithNothingSaved() {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.fakes.league.me = "me"
        val activities = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
        assertTrue("the manifest lists the screens", activities.size > 30)
        val failures = mutableListOf<String>()
        for (info in activities) {
            val cls = Class.forName(info.name).asSubclass(Activity::class.java)
            try {
                Robolectric.buildActivity(cls).setup()
                TestViews.waitFor(300) { false }
            } catch (e: Throwable) {
                failures += "${cls.simpleName}: ${e.javaClass.simpleName}: ${e.message?.take(160)}"
            }
        }
        assertEquals("screens that crash when empty", emptyList<String>(), failures)
    }
}
