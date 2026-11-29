package com.leaguex.app.organizer

import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Places
import com.leaguex.app.databinding.ActivityCreateDetailsBinding
import com.leaguex.app.domain.CreateDraftStore
import com.leaguex.app.kit.check
import com.leaguex.app.kit.value

/** 33 Create / Details: name, season and where it's played. Continue opens Rules. */
class CreateDetailsActivity : LeagueXActivity() {

    private lateinit var b: ActivityCreateDetailsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityCreateDetailsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        createTop(b.top, b.steps, step = 2)
        backOn(b.top.back)
        // The banner is added from League settings once the league exists.
        b.changeBanner.isVisible = false

        val draft = CreateDraftStore.draft
        b.name.setText(draft.name)
        b.season.setText(draft.season)
        b.venue.setText(draft.venue)
        b.province.setSimpleItems(Places.provinces.toTypedArray())
        b.province.setText(draft.province.orEmpty(), false)
        b.city.setSimpleItems(Places.citiesIn(draft.province).toTypedArray())
        b.city.setText(draft.city.orEmpty(), false)
        b.province.setOnItemClickListener { _, _, position, _ ->
            b.city.setText("", false)
            b.city.setSimpleItems(Places.citiesIn(Places.provinces[position]).toTypedArray())
        }

        b.next.setOnClickListener {
            if (!b.name.check(b.name.value.isNotEmpty(), R.string.create_need_name)) return@setOnClickListener
            CreateDraftStore.draft = CreateDraftStore.draft.copy(
                name = b.name.value,
                season = b.season.value,
                province = b.province.value.ifEmpty { null },
                city = b.city.value.ifEmpty { null },
                venue = b.venue.value,
            )
            go(CreateRulesActivity::class)
        }
    }
}
