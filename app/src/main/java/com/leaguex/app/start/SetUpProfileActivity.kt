package com.leaguex.app.start

import android.os.Bundle
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.Places
import com.leaguex.app.data.message
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.databinding.ActivitySetUpProfileBinding
import com.leaguex.app.graph
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/** 07 Set up your profile: positions, province, city and phone, after Get started. It can be skipped. */
class SetUpProfileActivity : LeagueXActivity() {

    private lateinit var binding: ActivitySetUpProfileBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySetUpProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)
        binding.top.title.setText(R.string.start_profile_title)
        backOn(binding.top.back)
        binding.top.actionText.isVisible = true
        binding.top.actionText.setText(R.string.start_skip)
        binding.top.actionText.setOnClickListener { done() }

        binding.province.setSimpleItems(Places.provinces.toTypedArray())
        binding.province.setOnItemClickListener { _, _, position, _ ->
            binding.city.setText("", false)
            binding.city.setSimpleItems(Places.citiesIn(Places.provinces[position]).toTypedArray())
        }
        binding.save.setOnClickListener { save() }
    }

    private fun save() {
        val positions = binding.positions.children.filterIsInstance<Chip>().filter { it.isChecked }.map { it.text.toString() }.toList()
        val change = ProfileChange(
            positions = positions,
            province = binding.province.value.ifEmpty { null },
            city = binding.city.value.ifEmpty { null },
        )
        binding.save.busy(true)
        lifecycleScope.launch {
            val saved = graph.profiles.updateMe(change)
            val phoneSaved = if (binding.phone.value.isEmpty()) saved else graph.profiles.saveMyPhone(binding.phone.value)
            binding.save.busy(false)
            val failed = listOf(saved, phoneSaved).firstOrNull { it is Outcome.Failed } as Outcome.Failed?
            if (failed == null) done() else binding.root.showMessage(failed.failure.message(this@SetUpProfileActivity), binding.footer)
        }
    }

    /** Set up ends the getting-started screens, so back from Home doesn't return to them. */
    private fun done() = endFlow(GetStartedActivity::class, screen(HomeActivity::class))
}
