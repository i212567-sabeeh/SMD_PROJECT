package com.leaguex.app.organizer

import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.databinding.ActivityCreateTypeBinding
import com.leaguex.app.domain.CreateDraftStore

/**
 * 32 Create / Type: a league (knockout tournaments come later, so that card is hidden). Opening it fresh starts a new
 * draft; coming back from Review's Edit keeps the one being made.
 */
class CreateTypeActivity : LeagueXActivity() {

    private lateinit var b: ActivityCreateTypeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        b = ActivityCreateTypeBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        createTop(b.top, b.steps, step = 1)
        backOn(b.top.back)
        if (savedInstanceState == null && !intent.hasExtra(Extras.VERSION)) CreateDraftStore.startNew()

        fun pick(knockout: Boolean) {
            b.knockout.isSelected = knockout
            b.knockoutRadio.isChecked = knockout
            b.league.isSelected = !knockout
            b.leagueRadio.isChecked = !knockout
        }
        pick(CreateDraftStore.draft.kind == CompetitionRec.KIND_TOURNAMENT)
        b.league.setOnClickListener { pick(false) }
        b.leagueRadio.setOnClickListener { pick(false) }
        b.knockout.setOnClickListener { pick(true) }
        b.knockoutRadio.setOnClickListener { pick(true) }
        b.next.setOnClickListener {
            val kind = if (b.knockoutRadio.isChecked) CompetitionRec.KIND_TOURNAMENT else CompetitionRec.KIND_LEAGUE
            CreateDraftStore.draft = CreateDraftStore.draft.copy(kind = kind)
            go(CreateDetailsActivity::class)
        }
    }
}
