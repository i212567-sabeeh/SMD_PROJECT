package com.leaguex.app.start

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.databinding.ActivitySplashBinding
import com.leaguex.app.graph
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/** 01 Splash: the wordmark on blue while the saved session loads; then Home for a signed-in person, or Welcome. */
class SplashActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = binding.root, bottom = null)

        lifecycleScope.launch {
            val signedIn = graph.auth.hasSession()
            startActivity(screen(if (signedIn) HomeActivity::class else WelcomeActivity::class))
            finish()
        }
    }
}
