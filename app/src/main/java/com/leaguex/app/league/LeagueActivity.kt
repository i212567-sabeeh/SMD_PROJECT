package com.leaguex.app.league

import com.leaguex.app.data.images.Bucket
import com.leaguex.app.kit.show
import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.captains.RegisterTeamActivity
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.databinding.ActivityLeagueBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.MatchRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

private data class LeaguePage(
    val competition: CompetitionRec?,
    val organizer: ProfileRec?,
    val following: Boolean,
    val teams: Int,
    val matches: List<MatchRec>,
    val online: Boolean,
)

/** 12 League page: what someone sees of a league or tournament before following it (Extras.ID is its id). */
@OptIn(ExperimentalCoroutinesApi::class)
class LeagueActivity : LeagueXActivity() {

    private lateinit var b: ActivityLeagueBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityLeagueBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        backOn(b.top.back)
        b.top.title.setText(R.string.league_title)
        b.top.action.isVisible = true
        b.top.action.setIconResource(R.drawable.ic_share)
        b.top.action.contentDescription = getString(R.string.league_cd_share)
        b.nextHead.title.setText(R.string.league_next_matches)
        b.announcement.root.isVisible = false
        graph.announcements.observeLatest(id).show { latest ->
            b.announcement.root.isVisible = latest != null
            if (latest != null) {
                b.announcement.icon.setImageResource(R.drawable.ic_campaign)
                b.announcement.title.text = latest.title
                b.announcement.meta.text = com.leaguex.app.kit.Dates.dayTime(latest.createdAt).orEmpty()
                b.announcement.root.setOnClickListener { startActivity(screen(com.leaguex.app.news.AnnouncementsActivity::class).putExtra(Extras.ID, id)) }
            }
        }
        refresh({ graph.announcements.refresh(id) })
        b.empty.bind(
            R.drawable.ic_wifi_off, getString(R.string.error_no_connection_title),
            getString(R.string.error_no_connection_body), getString(R.string.error_try_again),
        )
        b.empty.button.setOnClickListener { load() }
        b.register.setOnClickListener { go(RegisterTeamActivity::class) }

        val g = graph
        g.competitions.observe(id).flatMapLatest { c ->
            combine(
                c?.let { g.profiles.observe(it.organizerId) } ?: flowOf(null),
                g.competitions.observeFollowing(id), g.teams.observeApproved(id), g.matches.observeCompetition(id), g.connectivity.online,
            ) { organizer, following, teams, matches, online -> LeaguePage(c, organizer, following, teams.size, matches, online) }
        }.show { render(it) }
        load()
    }

    private fun load() {
        val g = graph
        refresh({ g.competitions.refresh(id) }, { g.teams.refreshCompetitionTeams(id) }, { g.matches.refreshCompetition(id) })
    }

    private fun render(p: LeaguePage) {
        val c = p.competition
        b.page.isVisible = c != null
        b.error.isVisible = c == null && !p.online
        if (c == null) return
        b.top.title.text = getString(R.string.league_title)
        b.name.text = c.name
        b.banner.pattern.show(Bucket.BANNERS, c.bannerPath, R.drawable.bg_banner_league)
        b.place.text = listOfNotNull(c.city, c.province).joinToString(", ").ifEmpty { c.venue.orEmpty() }
        b.organizer.text = getString(R.string.league_organized_by, p.organizer?.fullName ?: getString(R.string.league_organizer))
        b.teams.text = p.teams.toString()
        b.season.text = c.season ?: "–"
        val rounds = p.matches.maxOfOrNull { it.round } ?: 0
        val played = p.matches.filter { it.isFinished }.maxOfOrNull { it.round } ?: 0
        b.matchday.text = if (rounds == 0) "–" else getString(R.string.league_matchday_of, maxOf(1, played), rounds)

        b.follow.setText(if (p.following) R.string.league_following_button else R.string.league_follow)
        b.follow.setIconResource(if (p.following) R.drawable.ic_check else R.drawable.ic_add)
        b.follow.setOnClickListener {
            act(b.follow, { if (p.following) graph.competitions.unfollow(c.id) else graph.competitions.follow(c.id) }) {}
        }
        b.register.isVisible = c.organizerId != graph.auth.userId && c.status == "open"
        b.top.action.setOnClickListener {
            val text = getString(R.string.league_share_text, c.name)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }

        val next = p.matches.filter { !it.isFinished && it.homeTeamId != null }.sortedBy { it.kickoffAt ?: "~" }.take(3)
        b.nextHead.root.isVisible = next.isNotEmpty()
        b.next.isVisible = next.isNotEmpty()
        b.next.showRows(MatchRowAdapter(next.map { it.row(c) }) { row ->
            next.firstOrNull { it.homeTeamId == row.home && it.awayTeamId == row.away }?.let {
                startActivity(screen(MatchActivity::class).putExtra(Extras.ID, it.id))
            }
        })
    }
}
