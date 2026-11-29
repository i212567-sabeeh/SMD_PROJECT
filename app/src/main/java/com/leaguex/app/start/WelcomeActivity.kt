package com.leaguex.app.start

import android.os.Bundle
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.databinding.ActivityWelcomeBinding
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.rows.TableAdapter
import com.leaguex.app.kit.rows.showRows

/** 02 Welcome: a taste of the app (the next match and the top of the table), then Create account or Log in. */
class WelcomeActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityWelcomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)

        // An illustration of a match card: two example crests and a kick-off, so a newcomer sees what the app is for.
        binding.matchday.setText(R.string.start_example_matchday)
        example(binding.homeCrest, binding.homeCode, getString(R.string.start_example_home), EXAMPLE_HOME_COLOUR)
        example(binding.awayCrest, binding.awayCode, getString(R.string.start_example_away), EXAMPLE_AWAY_COLOUR)
        binding.`when`.setText(R.string.start_example_when)
        binding.table.visibility = android.view.View.GONE
        binding.hero.clipToOutline = true

        binding.createAccount.setOnClickListener { go(SignUpActivity::class) }
        binding.logIn.setOnClickListener { go(LogInActivity::class) }
    }

    private fun example(crest: android.widget.TextView, code: android.widget.TextView, short: String, colour: Int) {
        crest.text = short
        crest.backgroundTintList = android.content.res.ColorStateList.valueOf(colour)
        crest.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.on_blue))
        code.text = short
    }

    private companion object {
        val EXAMPLE_HOME_COLOUR = android.graphics.Color.parseColor("#1F3FD1")
        val EXAMPLE_AWAY_COLOUR = android.graphics.Color.parseColor("#C2410C")
    }
}
