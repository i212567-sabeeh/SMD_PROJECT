package com.leaguex.app.news

import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.captains.EditTeamActivity
import com.leaguex.app.captains.ManageSquadActivity
import com.leaguex.app.data.repo.SquadMember
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.databinding.ActivityTeamBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.StatusKind
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.PlayerRow
import com.leaguex.app.kit.rows.PlayerRowAdapter
import com.leaguex.app.kit.rows.ResultRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.status
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

private data class TeamPage(
    val team: TeamRec?,
    val captain: ProfileRec?,
    val squad: List<SquadMember>,
    val competitions: List<CompetitionRec>,
    val matches: List<MatchRec>,
)

/** Which Team page the frontend drew; the page now works out the captain's view itself. */
enum class TeamVersion { DEFAULT, CAPTAIN, LOADING }

/** 19 Team page (Extras.ID is the team): crest, captain, competitions, squad and results; its captain gets their tools. */
@OptIn(ExperimentalCoroutinesApi::class)
class TeamActivity : LeagueXActivity() {

    private lateinit var b: ActivityTeamBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }
    private var showAll = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTeamBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = b.content)
        backOn(b.top.back)
        b.top.title.setText(R.string.team_title)
        b.top.action.isVisible = true
        b.top.action.contentDescription = getString(R.string.league_cd_share)
        b.squadHead.title.setText(R.string.team_squad)
        b.resultsHead.title.setText(R.string.team_results)
        b.manageSquad.setOnClickListener { startActivity(screen(ManageSquadActivity::class).putExtra(Extras.ID, id)) }
        b.editTeam.setOnClickListener { startActivity(screen(EditTeamActivity::class).putExtra(Extras.ID, id)) }

        val g = graph
        g.teams.observe(id).flatMapLatest { team ->
            combine(
                team?.let { g.profiles.observe(it.captainId) } ?: flowOf(null),
                g.teams.observeSquad(id),
                g.db.entries().observeOfTeams(listOf(id)),
                g.matches.observeOfTeam(id),
            ) { captain, squad, entries, matches -> Triple(captain, squad, entries) to matches }
                .flatMapLatest { (parts, matches) ->
                    val (captain, squad, entries) = parts
                    val approved = entries.filter { it.status == EntryRec.STATUS_APPROVED }.map { it.competitionId }
                    combine(approved.map { g.competitions.observe(it) }.ifEmpty { listOf(flowOf(null)) }) { list ->
                        TeamPage(team, captain, squad, list.filterNotNull(), matches)
                    }
                }
        }.show { render(it) }
        refresh({ g.teams.refreshTeam(id) })
    }

    private fun render(p: TeamPage) {
        val team = p.team ?: return
        b.crest.crest(team.id)
        b.name.text = team.name
        b.about.text = getString(R.string.team_captain_place, p.captain?.fullName ?: getString(R.string.teams_captain_unknown), p.captain?.city ?: "")
            .trimEnd(' ', ',')
        val chips = listOf(b.league, b.cup)
        chips.forEachIndexed { i, chip ->
            val c = p.competitions.getOrNull(i)
            chip.isVisible = c != null
            if (c != null) chip.status(StatusKind.ON_BLUE, c.name)
        }
        b.competitions.isVisible = p.competitions.isNotEmpty()
        b.captainActions.isVisible = team.captainId == graph.auth.userId
        b.top.action.setOnClickListener {
            val text = getString(R.string.team_share_text, team.name)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }

        val squad = p.squad.filter { it.member.status == MemberRec.STATUS_ACTIVE }.sortedBy { it.member.shirtNumber ?: 100 }
        val shown = if (showAll) squad else squad.take(4)
        b.squadHead.action.isVisible = !showAll && squad.size > shown.size
        b.squadHead.action.text = getString(R.string.team_see_all, squad.size)
        b.squadHead.action.setOnClickListener {
            showAll = true
            render(p)
        }
        b.squad.showRows(PlayerRowAdapter(shown.map { PlayerRow(it.name, it.member.position, number = it.member.shirtNumber) }) { row ->
            shown.firstOrNull { it.name == row.name }?.let { startActivity(screen(PlayerActivity::class).putExtra(Extras.ID, it.member.playerId)) }
        })

        val results = p.matches.filter { it.isFinished }.sortedByDescending { it.kickoffAt ?: "" }.take(3)
        b.resultsSection.isVisible = results.isNotEmpty()
        b.results.showRows(ResultRowAdapter(results.map { it.row() }) { row ->
            results.firstOrNull { it.homeTeamId == row.home && it.awayTeamId == row.away }?.let {
                startActivity(screen(MatchActivity::class).putExtra(Extras.ID, it.id))
            }
        })
    }
}
