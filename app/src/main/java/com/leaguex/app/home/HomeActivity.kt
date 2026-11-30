package com.leaguex.app.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.Tab
import com.leaguex.app.across.opensSyncStatus
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.databinding.ActivityHomeBinding
import com.leaguex.app.domain.Bracket
import com.leaguex.app.domain.PointsRules
import com.leaguex.app.domain.Standings
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.StatusKind
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.minuteText
import com.leaguex.app.kit.roundName
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.ActionRow
import com.leaguex.app.kit.rows.ActionRowAdapter
import com.leaguex.app.kit.rows.MatchRowAdapter
import com.leaguex.app.kit.rows.ResultRowAdapter
import com.leaguex.app.kit.rows.TableAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.status
import com.leaguex.app.league.LeagueActivity
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.league.StandingsActivity
import com.leaguex.app.matchday.LineupsActivity
import com.leaguex.app.matchday.RecordMatchActivity
import com.leaguex.app.news.NotificationsActivity
import com.leaguex.app.news.SearchActivity
import com.leaguex.app.organizer.DashboardActivity
import com.leaguex.app.organizer.FixturesActivity
import com.leaguex.app.organizer.TeamRequestsActivity
import com.leaguex.app.screen
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** What Home draws from. */
private data class HomeData(
    val mine: List<MyCompetition>,
    val picked: MyCompetition?,
    val matches: List<MatchRec>,
    val entries: List<EntryRec>,
    val myTeams: Set<String>,
    val online: Boolean,
    val me: ProfileRec?,
    val suggestions: List<CompetitionRec>,
)

/**
 * 08 Home: the picked competition's match that matters now (the one you're recording, the live one, or your next),
 * then its table and latest results. Following nothing, it suggests the newest competitions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeActivity : LeagueXActivity() {

    override val tab: Tab get() = Tab.HOME

    private lateinit var b: ActivityHomeBinding
    private val suggestions = MutableStateFlow<List<CompetitionRec>>(emptyList())
    private var shown: HomeData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = null)
        bottomNav(b.bottomNav.root)

        val switch = View.OnClickListener { switchLeague() }
        b.league.leagueName.setOnClickListener(switch)
        b.league.switchArrow.setOnClickListener(switch)
        b.top.search.setOnClickListener { go(SearchActivity::class) }
        b.top.notifications.setOnClickListener { go(NotificationsActivity::class) }
        b.findLeagues.setOnClickListener { go(SearchActivity::class) }
        b.offline.root.opensSyncStatus()

        val g = graph
        val me = g.auth.userId.orEmpty()
        combine(g.competitions.observeMine(), g.picked.id, g.connectivity.online) { mine, pickedId, online -> Triple(mine, pickedId, online) }
            .flatMapLatest { (mine, pickedId, online) ->
                val picked = mine.firstOrNull { it.competition.id == pickedId } ?: mine.firstOrNull()
                if (picked == null) {
                    combine(suggestions, g.profiles.observe(me)) { s, profile -> HomeData(mine, null, emptyList(), emptyList(), emptySet(), online, profile, s) }
                } else {
                    val id = picked.competition.id
                    combine(g.matches.observeCompetition(id), g.teams.observeEntries(id), g.teams.observeMine(), flowOf(Unit)) { matches, entries, myTeams, _ ->
                        HomeData(mine, picked, matches, entries.map { it.entry }, myTeams.map { it.id }.toSet(), online, null, emptyList())
                    }
                }
            }
            .show { render(it) }
        g.db.outbox().observeCount().show {
            waiting = it
            chip()
        }
        g.notifications.observeUnread().show {
            unread = it
            b.top.badge.isVisible = it > 0
        }
        // The picked competition's latest announcement, as a strip under its name.
        g.picked.id.flatMapLatest { id -> if (id == null) flowOf(null) else g.announcements.observeLatest(id) }.show { latest ->
            announcement = latest
            showNotice()
        }
    }

    private var unread = 0
    private var announcement: com.leaguex.app.data.rows.AnnouncementRec? = null

    private fun showNotice() {
        val a = announcement
        b.notice.isVisible = a != null && b.league.root.isVisible
        if (a != null) {
            b.noticeText.text = a.title
            b.notice.setOnClickListener { startActivity(screen(com.leaguex.app.news.AnnouncementActivity::class).putExtra(Extras.ID, a.id)) }
        }
    }

    private var offline = false
    private var waiting = 0

    /** Synced, Offline, or how many changes wait to upload. */
    private fun chip() {
        when {
            offline -> b.league.status.status(StatusKind.OFFLINE, getString(R.string.home_offline))
            waiting > 0 -> b.league.status.status(StatusKind.WAITING, resources.getQuantityString(R.plurals.home_waiting, waiting, waiting))
            else -> b.league.status.status(StatusKind.SYNCED_ON_BLUE, getString(R.string.home_synced))
        }
    }

    /** Android 13+ shows notifications only once allowed; Home asks once, after sign-in. */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("push", MODE_PRIVATE)
        if (prefs.getBoolean(ASKED, false)) return
        prefs.edit().putBoolean(ASKED, true).apply()
        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onStart() {
        super.onStart()
        askForNotificationsOnce()
        lifecycleScope.launch { graph.syncPushTopics() }
        val g = graph
        refresh(
            { g.competitions.refreshMine() },
            { g.teams.refreshMine() },
            { g.picked.id.value?.let { g.teams.refreshCompetitionTeams(it) } ?: Outcome.Ok(Unit) },
            { g.picked.id.value?.let { g.matches.refreshCompetition(it) } ?: Outcome.Ok(Unit) },
            { g.picked.id.value?.let { g.announcements.refresh(it) } ?: Outcome.Ok(Unit) },
            { g.notifications.refresh() },
        )
        lifecycleScope.launch { (g.competitions.latest() as? Outcome.Ok)?.let { suggestions.value = it.value } }
    }

    /** 09 Switch league: picking another competition shows it here and on every tab. */
    private fun switchLeague() {
        val data = shown ?: return
        showSwitchLeague(data.mine, data.picked?.competition?.id) { competition ->
            graph.picked.pick(competition.id)
            refresh({ graph.teams.refreshCompetitionTeams(competition.id) }, { graph.matches.refreshCompetition(competition.id) })
        }
    }

    private fun render(d: HomeData) {
        shown = d
        listOf(
            b.tableSection, b.resultsSection, b.semisSection, b.quartersSection, b.eventsSection, b.earlierSection,
            b.popularSection, b.attentionSection, b.recordedSection,
        ).forEach { it.isVisible = false }
        b.offline.root.isVisible = !d.online
        b.saved.isVisible = false
        b.notice.isVisible = false
        b.top.badge.isVisible = unread > 0
        val picked = d.picked
        val state = homeState(picked?.competition, graph.auth.userId, d.matches.any { it.isLive }, d.online)
        if (picked == null || state.kind == HomeKind.NOTHING_FOLLOWED) {
            nothingFollowed(d)
            return
        }
        b.welcome.isVisible = false
        b.league.root.isVisible = true
        showNotice()
        val c = picked.competition
        b.league.leagueName.text = c.name
        offline = state.offline
        chip()
        val live = d.matches.firstOrNull { it.isLive }
        when {
            state.organizer -> organizer(c, d)
            live != null -> live(c, live)
            else -> nextMatch(c, d)
        }
        table(c, d)
        results(c, d)
    }

    private fun nothingFollowed(d: HomeData) {
        b.league.root.isVisible = false
        b.hero.isVisible = false
        b.welcome.isVisible = true
        val first = d.me?.fullName?.trim()?.substringBefore(' ')?.ifBlank { null }
        b.welcomeTitle.text = getString(R.string.home_welcome, first ?: getString(R.string.home_there))
        b.content.updatePadding(top = dp(24))
        if (d.suggestions.isEmpty()) return
        section(b.popularSection, b.popularHead.title, getString(R.string.home_newest))
        val rows = d.suggestions.map { ActionRow(R.drawable.ic_emoji_events, it.name, describe(it), getString(R.string.home_follow)) }
        val byRow = rows.zip(d.suggestions).toMap()
        b.popular.showRows(
            ActionRowAdapter(
                rows,
                onAction = { row -> byRow[row]?.let { follow(it) } },
                onClick = { row -> byRow[row]?.let { startActivity(screen(LeagueActivity::class).putExtra(Extras.ID, it.id)) } },
            ),
        )
    }

    private fun follow(competition: CompetitionRec) {
        act(action = { graph.competitions.follow(competition.id) }) {
            refresh({ graph.teams.refreshCompetitionTeams(competition.id) }, { graph.matches.refreshCompetition(competition.id) })
        }
    }

    /** The organizer's Home: the match to record next, then what needs doing. */
    private fun organizer(c: CompetitionRec, d: HomeData) {
        val next = d.matches.filter { !it.isFinished && it.homeTeamId != null }.sortedWith(compareBy({ !it.isLive }, { it.kickoffAt ?: "~" })).firstOrNull()
        if (next == null) {
            b.hero.isVisible = false
        } else {
            val label = when {
                next.isLive -> getString(R.string.home_live_now)
                Dates.isToday(next.kickoffAt) -> getString(R.string.home_today_to_record)
                else -> getString(R.string.home_next_to_record_plain)
            }
            hero(label, next, c, pill = getString(R.string.home_you_organize))
            b.primary.setText(R.string.home_record_match)
            b.primary.setIconResource(R.drawable.ic_sports_soccer)
            b.primary.setOnClickListener {
                startActivity(screen(if (next.isLive) RecordMatchActivity::class else LineupsActivity::class).putExtra(Extras.ID, next.id))
            }
        }
        b.secondary.setText(R.string.home_dashboard)
        b.secondary.icon = null
        b.secondary.setOnClickListener { startActivity(screen(DashboardActivity::class).putExtra(Extras.ID, c.id)) }

        val todo = mutableListOf<Pair<ActionRow, () -> Unit>>()
        val pending = d.entries.count { it.status == EntryRec.STATUS_PENDING }
        if (pending > 0) {
            todo += ActionRow(R.drawable.ic_group_add, resources.getQuantityString(R.plurals.home_requests, pending, pending), c.name, getString(R.string.home_review)) to
                { startActivity(screen(TeamRequestsActivity::class).putExtra(Extras.ID, c.id)) }
        }
        val approved = d.entries.count { it.status == EntryRec.STATUS_APPROVED }
        if (d.matches.isEmpty() && approved >= 2) {
            todo += ActionRow(R.drawable.ic_calendar_month, getString(R.string.home_make_fixtures), resources.getQuantityString(R.plurals.home_teams_in, approved, approved), getString(R.string.home_start)) to
                { startActivity(screen(FixturesActivity::class).putExtra(Extras.ID, c.id)) }
        }
        if (todo.isNotEmpty()) {
            section(b.attentionSection, b.attentionHead.title, getString(R.string.home_attention))
            val actions = todo.toMap()
            b.attention.showRows(ActionRowAdapter(todo.map { it.first }, onAction = { actions[it]?.invoke() }, onClick = { actions[it]?.invoke() }))
        }
        val today = d.matches.filter { it.isFinished && Dates.isToday(it.kickoffAt) }
        if (today.isNotEmpty()) {
            section(b.recordedSection, b.recordedHead.title, getString(R.string.home_recorded_today))
            b.recorded.showRows(MatchRowAdapter(today.map { it.row(c) }) { openMatch(it.home, it.away, today) })
        }
    }

    private fun live(c: CompetitionRec, live: MatchRec) {
        hero(getString(R.string.home_live_now), live, c, liveMinute = live.minuteText(c.halfMinutes))
        b.primary.setText(R.string.home_follow_live)
        b.primary.setOnClickListener { startActivity(screen(MatchActivity::class).putExtra(Extras.ID, live.id)) }
        b.secondary.setText(R.string.home_match_details)
        b.secondary.icon = null
        b.secondary.setOnClickListener { startActivity(screen(MatchActivity::class).putExtra(Extras.ID, live.id)) }
    }

    /** Your team's next match, or the competition's. */
    private fun nextMatch(c: CompetitionRec, d: HomeData) {
        val upcoming = d.matches.filter { it.status == MatchRec.STATUS_SCHEDULED && it.homeTeamId != null && it.awayTeamId != null }
            .sortedBy { it.kickoffAt ?: "~" }
        val mine = upcoming.firstOrNull { it.homeTeamId in d.myTeams || it.awayTeamId in d.myTeams }
        val next = mine ?: upcoming.firstOrNull()
        if (next == null) {
            b.hero.isVisible = false
            return
        }
        val rounds = d.matches.maxOfOrNull { it.round } ?: next.round
        hero(getString(if (mine != null) R.string.home_your_next_match else R.string.home_next_match), next, c, pill = roundName(c, next.round, rounds))
        b.primary.setText(R.string.home_match_details)
        b.primary.setOnClickListener { startActivity(screen(MatchActivity::class).putExtra(Extras.ID, next.id)) }
        b.secondary.setText(R.string.home_remind_me)
        b.secondary.setIconResource(R.drawable.ic_notifications)
        b.secondary.setOnClickListener { remindMe(c) }
    }

    /** Remind me: follows the competition and, when match reminders are off, turns them on (that's what was asked). */
    private fun remindMe(c: CompetitionRec) {
        lifecycleScope.launch {
            val g = graph
            val followed = g.competitions.follow(c.id)
            if (followed is Outcome.Failed) {
                b.root.showMessage(followed.failure.message(this@HomeActivity))
                return@launch
            }
            val prefs = g.notifications.observePrefs().first() ?: PrefsRec(g.auth.userId.orEmpty())
            if (prefs.reminders) {
                b.root.showMessage(getString(R.string.home_reminder_set))
                return@launch
            }
            when (val on = g.notifications.savePrefs(prefs.copy(reminders = true))) {
                is Outcome.Ok -> {
                    b.root.showMessage(getString(R.string.home_reminders_turned_on))
                    g.syncPushTopics()
                }
                is Outcome.Failed -> b.root.showMessage(on.failure.message(this@HomeActivity))
            }
        }
    }

    private fun hero(label: String, match: MatchRec, c: CompetitionRec, pill: String? = null, liveMinute: String? = null) {
        b.hero.isVisible = true
        b.heroLabel.text = label
        b.pill.isVisible = pill != null
        b.pill.text = pill
        b.livePill.isVisible = liveMinute != null
        if (liveMinute != null) b.livePill.status(StatusKind.LIVE, getString(R.string.home_live, liveMinute))
        b.homeCode.text = Teams.code(match.homeTeamId)
        b.homeName.text = Teams.name(match.homeTeamId)
        b.awayCode.text = Teams.code(match.awayTeamId)
        b.awayName.text = Teams.name(match.awayTeamId)
        val scored = match.isLive || match.isFinished
        b.mid.isVisible = !scored
        b.score.isVisible = scored
        if (scored) b.score.text = "${match.homeScore}–${match.awayScore}" else b.mid.setText(R.string.home_vs)
        b.meta.text = listOfNotNull(Dates.dayTime(match.kickoffAt), match.venue ?: c.venue).joinToString(", ")
    }

    private fun table(c: CompetitionRec, d: HomeData) {
        if (!c.isLeague) return
        val teams = d.entries.filter { it.status == EntryRec.STATUS_APPROVED }.map { it.teamId }
        if (teams.isEmpty()) return
        val table = Standings.table(d.matches.filter { !Bracket.isKnockout(it.round) }, teams, PointsRules(c.pointsWin, c.pointsDraw, c.pointsLoss), Teams::name)
        section(b.tableSection, b.tableHead.title, getString(R.string.home_table))
        b.table.showRows(
            TableAdapter(
                table.take(4).mapIndexed { i, r -> r.row(i + 1) }, short = true,
                highlight = table.firstOrNull { it.teamId in d.myTeams }?.teamId,
                playoffAfter = c.playoffTeams.takeIf { it > 0 },
                onClick = { go(StandingsActivity::class) },
            ),
        )
    }

    private fun results(c: CompetitionRec, d: HomeData) {
        val latest = d.matches.filter { it.isFinished }.sortedByDescending { it.kickoffAt ?: "" }.take(2)
        if (latest.isEmpty()) return
        section(b.resultsSection, b.resultsHead.title, getString(R.string.home_latest_results))
        b.results.showRows(ResultRowAdapter(latest.map { it.row(c) }) { openMatch(it.home, it.away, latest) })
    }

    private fun openMatch(home: String, away: String, among: List<MatchRec>) {
        among.firstOrNull { it.homeTeamId == home && it.awayTeamId == away }?.let {
            startActivity(screen(MatchActivity::class).putExtra(Extras.ID, it.id))
        }
    }

    private fun section(section: View, title: TextView, text: String) {
        section.isVisible = true
        title.text = text
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        /** Extras.SHEET value that opens 09 Switch league over Home. */
        const val SHEET_SWITCH_LEAGUE = "switch_league"

        private const val ASKED = "asked_notifications"
    }
}
