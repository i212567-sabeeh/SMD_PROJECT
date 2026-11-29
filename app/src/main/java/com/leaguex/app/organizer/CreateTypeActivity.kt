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

        b.knockout.isVisible = false
        b.knockoutRadio.isVisible = false
        b.league.isSelected = true
        b.leagueRadio.isChecked = true
        b.next.setOnClickListener {
            CreateDraftStore.draft = CreateDraftStore.draft.copy(kind = CompetitionRec.KIND_LEAGUE)
            go(CreateDetailsActivity::class)
        }
    }
}
