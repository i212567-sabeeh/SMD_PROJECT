package com.leaguex.app.matchday

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.across.opensSyncStatus
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.databinding.ActivityRecordMatchBinding
import com.leaguex.app.databinding.IncludeEventButtonsBinding
import com.leaguex.app.databinding.IncludePlayerPickBinding
import com.leaguex.app.databinding.IncludeTeamPickBinding
import com.leaguex.app.databinding.SheetAddCardBinding
import com.leaguex.app.databinding.SheetAddGoalBinding
import com.leaguex.app.databinding.SheetAddSubBinding
import com.leaguex.app.domain.ClockState
import com.leaguex.app.domain.Period
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.MatchClock
import com.leaguex.app.kit.StatusKind
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.clock
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.display
import com.leaguex.app.kit.minuteLabel
import com.leaguex.app.kit.rows.EventAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.showSavedOffline
import com.leaguex.app.kit.showSheet
import com.leaguex.app.kit.status
import com.leaguex.app.screen
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class Recording(
    val match: MatchRec,
    val competition: CompetitionRec?,
    val events: List<EventRec>,
    val lineups: List<LineupRec>,
    val members: List<MemberRec>,
    val people: List<ProfileRec>,
    val waiting: Set<String>,
    val online: Boolean,
)

/**
 * 46 Record match (Extras.ID is the match): the score and the match clock on blue, Goal, Card and Sub for each team,
 * and the events so far. Everything is saved on the phone at once and uploads when there's a connection, so a match
 * can be recorded with no signal; the clock lives in the match row, so it survives the app being closed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordMatchActivity : LeagueXActivity() {

    private lateinit var b: ActivityRecordMatchBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }
    private var rec: Recording? = null
    private var headTop = 0

    /** 51 Confirm full time answers RESULT_OK once the match is finished, and then there's nothing left to record. */
    private val finishing = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityRecordMatchBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = b.content)
        headTop = b.head.paddingTop
        backOn(b.top.back)
        b.top.title.setText(R.string.record_title)
        b.top.action.isVisible = true
        b.top.action.setIconResource(R.drawable.ic_more_vert)
        b.top.action.contentDescription = getString(R.string.kit_cd_more)
        // Penalties only follow a drawn knockout match, and knockouts aren't offered yet.
        b.top.action.setOnClickListener { matchMenu(it, id) }
        b.eventsHead.title.setText(R.string.record_events)
        b.offline.root.opensSyncStatus()
        eventButtons(b.homeEvents, home = true)
        eventButtons(b.awayEvents, home = false)
        b.pause.setOnClickListener { togglePause() }
        b.end.setOnClickListener { endPeriod() }
        b.startSecond.setOnClickListener { startPeriod() }

        val g = graph
        g.matches.observe(id).flatMapLatest { m ->
            if (m == null) return@flatMapLatest flowOf(null)
            val teams = listOfNotNull(m.homeTeamId, m.awayTeamId)
            combine(
                g.competitions.observe(m.competitionId), g.matches.observeEvents(id), g.matches.observeLineups(id),
                g.db.members().observeSquads(teams), combine(g.db.outbox().observe(), g.connectivity.online) { o, online -> o to online },
            ) { c, events, lineups, members, (outbox, online) ->
                Recording(m, c, events, lineups, members, emptyList(), outbox.filter { it.kind == OutboxItem.EVENT_INSERT }.mapNotNull { it.entityId }.toSet(), online)
            }.flatMapLatest { r ->
                val ids = (r.members.map { it.playerId } + r.lineups.map { it.playerId }).distinct()
                g.teams.observePeople(ids).map { people -> r.copy(people = people) }
            }
        }.show { r -> if (r != null) render(r) }
        refresh({ g.matches.refreshMatch(id) })

        // The clock face follows the stored clock every second.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    rec?.let(::showClock)
                    delay(1_000)
                }
            }
        }
    }

    private fun half(r: Recording) = r.competition?.halfMinutes ?: 20

    private fun render(r: Recording) {
        rec = r
        val m = r.match
        b.homeCrest.crest(m.homeTeamId)
        b.homeCode.text = Teams.code(m.homeTeamId)
        b.awayCrest.crest(m.awayTeamId)
        b.awayCode.text = Teams.code(m.awayTeamId)
        b.homeTeam.crest(m.homeTeamId)
        b.awayTeam.crest(m.awayTeamId)
        b.score.text = getString(R.string.record_score, m.homeScore, m.awayScore)
        b.offline.root.isVisible = !r.online
        b.head.updatePadding(top = if (r.online) headTop else headTop + (OFFLINE_HEAD_TOP * resources.displayMetrics.density).toInt())
        showClock(r)

        val clock = m.clock()
        val playing = clock.period.playing
        b.pause.isVisible = playing
        b.end.isVisible = playing
        b.startSecond.isVisible = clock.period == Period.NOT_STARTED || clock.period == Period.HALF_TIME
        b.startSecond.setText(if (clock.period == Period.NOT_STARTED) R.string.record_kick_off else R.string.record_start_second)
        b.end.setText(if (clock.period == Period.SECOND_HALF) R.string.record_end_match else R.string.record_end_half)
        b.end.setIconResource(if (clock.period == Period.SECOND_HALF) R.drawable.ic_sports_score else R.drawable.ic_flag)
        b.pause.setText(if (clock.running) R.string.record_pause else R.string.record_resume)
        b.pause.setIconResource(if (clock.running) R.drawable.ic_pause else R.drawable.ic_play_arrow)
        b.state.status(if (clock.running) StatusKind.LIVE else StatusKind.ON_BLUE, getString(if (clock.running) R.string.record_running else R.string.record_paused))
        b.period.setText(
            when (clock.period) {
                Period.NOT_STARTED -> R.string.record_not_started
                Period.FIRST_HALF -> R.string.record_first_half
                Period.HALF_TIME -> R.string.record_half_time
                Period.SECOND_HALF -> R.string.record_second_half
                else -> R.string.record_full_time
            },
        )
        listOf(b.homeEvents.root, b.awayEvents.root).forEach { it.isVisible = playing || clock.period == Period.HALF_TIME }

        val names = r.people.associate { it.id to it.fullName }
        val newestFirst = r.events.filter { it.kind != EventRec.PEN_SCORED && it.kind != EventRec.PEN_MISSED }.reversed()
        val shown = newestFirst.mapNotNull { e -> e.display(m, names, waiting = e.id in r.waiting)?.let { e to it } }
        b.events.showRows(EventAdapter(shown.map { it.second }) { i -> shown.getOrNull(i)?.first?.let { remove(r, it) } }, divided = false)
    }

    private fun showClock(r: Recording) {
        val clock = r.match.clock()
        b.clock.text = MatchClock.text(clock.elapsedAt(System.currentTimeMillis()), clock.period.endMinute(half(r)).coerceAtLeast(half(r)))
    }

    private fun saveClock(r: Recording, clock: ClockState, label: Int) {
        val status = if (clock.period == Period.FULL_TIME) MatchRec.STATUS_FINISHED else if (clock.period == Period.NOT_STARTED) MatchRec.STATUS_SCHEDULED else MatchRec.STATUS_LIVE
        lifecycleScope.launch { graph.matches.updateClock(r.match, clock, status, getString(label), detail(r)) }
    }

    private fun startPeriod() {
        val r = rec ?: return
        val now = System.currentTimeMillis()
        val started = r.match.clock().start(now, half(r))
        saveClock(r, started, if (started.period == Period.FIRST_HALF) R.string.record_label_kick_off else R.string.record_label_second_half)
    }

    private fun togglePause() {
        val r = rec ?: return
        val clock = r.match.clock()
        val now = System.currentTimeMillis()
        saveClock(r, if (clock.running) clock.pause(now) else clock.resume(now), if (clock.running) R.string.record_label_paused else R.string.record_label_resumed)
    }

    private fun endPeriod() {
        val r = rec ?: return
        val clock = r.match.clock()
        if (clock.period == Period.SECOND_HALF) {
            finishing.launch(screen(ConfirmFullTimeActivity::class).putExtra(Extras.ID, id))
        } else {
            saveClock(r, clock.endPeriod(System.currentTimeMillis(), half(r)), R.string.record_label_half_time)
        }
    }

    /** "MAR vs RAW, saved 7:46 pm", as Sync status describes a change. */
    private fun detail(r: Recording) = getString(
        R.string.record_saved, Teams.code(r.match.homeTeamId), Teams.code(r.match.awayTeamId), Dates.time(Instant.now()),
    )

    private fun eventButtons(buttons: IncludeEventButtonsBinding, home: Boolean) {
        buttons.goal.setOnClickListener { goalSheet(home) }
        buttons.card.setOnClickListener { cardSheet(home) }
        buttons.sub.setOnClickListener { subSheet(home) }
    }

    /** The players to pick from for a team: its line-up, or its squad when no line-up was set. */
    private fun playersOf(r: Recording, team: String?, squadOnly: Boolean = false): List<String> {
        val lineup = r.lineups.filter { it.teamId == team }.map { it.playerId }
        if (!squadOnly && lineup.isNotEmpty()) return lineup
        return r.members.filter { it.teamId == team && it.status == MemberRec.STATUS_ACTIVE }.map { it.playerId }
    }

    private fun fillPlayers(r: Recording, team: String?, field: IncludePlayerPickBinding, squadOnly: Boolean = false) {
        val names = r.people.associate { it.id to it.fullName }
        val numbers = r.members.filter { it.teamId == team }.associate { it.playerId to it.shirtNumber }
        val ids = playersOf(r, team, squadOnly)
        val labels = ids.map { id ->
            val name = names[id]?.takeIf { it.isNotBlank() } ?: getString(R.string.record_player)
            numbers[id]?.let { getString(R.string.record_player_with_number, it, name) } ?: name
        }
        val counts = labels.groupingBy { it }.eachCount()
        val dropdown = field.dropdown
        dropdown.tag = null
        dropdown.setText("", false)
        dropdown.setSimpleItems(labels.mapIndexed { index, label ->
            if (counts.getValue(label) > 1) getString(R.string.record_player_choice, label, index + 1) else label
        }.toTypedArray())
        dropdown.setOnItemClickListener { _, _, position, _ ->
            dropdown.tag = ids.getOrNull(position)
        }
    }

    private val IncludePlayerPickBinding.selectedPlayerId: String?
        get() = dropdown.tag as? String

    private fun minuteNow(r: Recording): String {
        val clock = r.match.clock()
        return MatchClock.minute(clock.elapsedAt(System.currentTimeMillis()), clock.period.endMinute(half(r)).coerceAtLeast(half(r)))
    }

    /** "33'" or "20+1'" as typed, or null. */
    private fun parseMinute(text: String): Pair<Int, Int>? {
        val found = Regex("(\\d+)(?:\\s*\\+\\s*(\\d+))?").find(text) ?: return null
        return found.groupValues[1].toInt() to (found.groupValues[2].toIntOrNull() ?: 0)
    }

    /** The team chips, with [home] picked; each player field lists the picked team's players. Returns the picked team. */
    private fun teamPick(r: Recording, team: IncludeTeamPickBinding, home: Boolean, vararg fields: IncludePlayerPickBinding): () -> String? {
        team.home.text = Teams.name(r.match.homeTeamId)
        team.away.text = Teams.name(r.match.awayTeamId)
        (if (home) team.home else team.away).isChecked = true
        fillTeam(r, home, *fields)
        team.home.setOnCheckedChangeListener { _, on -> if (on) fillTeam(r, true, *fields) }
        team.away.setOnCheckedChangeListener { _, on -> if (on) fillTeam(r, false, *fields) }
        return { if (team.away.isChecked) r.match.awayTeamId else r.match.homeTeamId }
    }

    /** Lists one team's players in each of [fields], clearing what was picked. */
    private fun fillTeam(r: Recording, home: Boolean, vararg fields: IncludePlayerPickBinding) {
        val teamId = if (home) r.match.homeTeamId else r.match.awayTeamId
        fields.forEach { fillPlayers(r, teamId, it) }
    }

    private fun other(r: Recording, team: String?) = if (team == r.match.homeTeamId) r.match.awayTeamId else r.match.homeTeamId

    private fun goalSheet(home: Boolean) {
        val r = rec ?: return
        val s = SheetAddGoalBinding.inflate(layoutInflater)
        s.head.sheetTitle.setText(R.string.goal_title)
        s.scorer.label.setText(R.string.goal_scorer)
        s.assist.label.setText(R.string.goal_assist)
        val team = teamPick(r, s.team, home, s.scorer, s.assist)
        // An own goal counts for the picked team, scored by one of the other team's players.
        val scorerTeam = { if (s.ownGoal.isChecked) other(r, team()) else team() }
        val fillScorers = {
            fillPlayers(r, scorerTeam(), s.scorer)
            s.assist.root.isVisible = !s.ownGoal.isChecked
        }
        s.ownGoal.setOnCheckedChangeListener { _, _ -> fillScorers() }
        s.team.home.setOnCheckedChangeListener { _, on -> if (on) { fillTeam(r, true, s.assist); fillScorers() } }
        s.team.away.setOnCheckedChangeListener { _, on -> if (on) { fillTeam(r, false, s.assist); fillScorers() } }
        s.minute.value.setText(minuteNow(r))
        val sheet = showSheet(s.root)
        s.save.setOnClickListener {
            val scorer = s.scorer.selectedPlayerId ?: return@setOnClickListener s.scorer.dropdown.setError(getString(R.string.record_need_player))
            val (minute, added) = parseMinute(s.minute.value.text.toString()) ?: (0 to 0)
            val note = when {
                s.ownGoal.isChecked -> EventRec.NOTE_OWN_GOAL
                s.penalty.isChecked -> EventRec.NOTE_PENALTY
                else -> null
            }
            val assist = if (s.ownGoal.isChecked) null else s.assist.selectedPlayerId
            record(r, EventRec(UUID.randomUUID().toString(), id, EventRec.GOAL, team(), scorer, assist, minute = minute, addedMinute = added, note = note, recordedAt = Instant.now().toString()), R.string.record_label_goal)
            sheet.dismiss()
        }
    }

    private fun cardSheet(home: Boolean) {
        val r = rec ?: return
        val s = SheetAddCardBinding.inflate(layoutInflater)
        s.head.sheetTitle.setText(R.string.card_title)
        s.player.label.setText(R.string.card_player)
        val team = teamPick(r, s.team, home, s.player)
        var yellow = true
        val pickCard = { isYellow: Boolean ->
            yellow = isYellow
            s.yellowRadio.isChecked = isYellow
            s.redRadio.isChecked = !isYellow
        }
        pickCard(true)
        listOf(s.yellow, s.yellowRadio).forEach { view -> view.setOnClickListener { pickCard(true) } }
        listOf(s.red, s.redRadio).forEach { view -> view.setOnClickListener { pickCard(false) } }
        s.minute.value.setText(minuteNow(r))
        val sheet = showSheet(s.root)
        s.save.setOnClickListener {
            val player = s.player.selectedPlayerId ?: return@setOnClickListener s.player.dropdown.setError(getString(R.string.record_need_player))
            val (minute, added) = parseMinute(s.minute.value.text.toString()) ?: (0 to 0)
            record(r, EventRec(UUID.randomUUID().toString(), id, if (yellow) EventRec.YELLOW else EventRec.RED, team(), player, minute = minute, addedMinute = added, recordedAt = Instant.now().toString()), if (yellow) R.string.record_label_yellow else R.string.record_label_red)
            sheet.dismiss()
        }
    }

    private fun subSheet(home: Boolean) {
        val r = rec ?: return
        val s = SheetAddSubBinding.inflate(layoutInflater)
        s.head.sheetTitle.setText(R.string.sub_title)
        s.playerOff.label.setText(R.string.sub_off)
        s.playerOn.label.setText(R.string.sub_on)
        val team = teamPick(r, s.team, home, s.playerOff, s.playerOn)
        // Anyone in the squad can come on, not only the line-up.
        val fillOn = { fillPlayers(r, team(), s.playerOn, squadOnly = true) }
        fillOn()
        s.team.home.setOnCheckedChangeListener { _, on -> if (on) { fillTeam(r, true, s.playerOff); fillOn() } }
        s.team.away.setOnCheckedChangeListener { _, on -> if (on) { fillTeam(r, false, s.playerOff); fillOn() } }
        s.minute.value.setText(minuteNow(r))
        val sheet = showSheet(s.root)
        s.save.setOnClickListener {
            val off = s.playerOff.selectedPlayerId ?: return@setOnClickListener s.playerOff.dropdown.setError(getString(R.string.record_need_player))
            val on = s.playerOn.selectedPlayerId
                ?: return@setOnClickListener s.playerOn.dropdown.setError(getString(R.string.record_need_player))
            val (minute, added) = parseMinute(s.minute.value.text.toString()) ?: (0 to 0)
            record(r, EventRec(UUID.randomUUID().toString(), id, EventRec.SUB, team(), off, playerOnId = on, minute = minute, addedMinute = added, recordedAt = Instant.now().toString()), R.string.record_label_sub)
            sheet.dismiss()
        }
    }

    private fun record(r: Recording, event: EventRec, label: Int) {
        val names = r.people.associate { it.id to it.fullName }
        val text = getString(label, names[event.playerId] ?: getString(R.string.record_player), event.minuteLabel())
        lifecycleScope.launch {
            graph.matches.recordEvent(event, text, detail(r))
            if (!r.online) b.root.showSavedOffline(b.content)
        }
    }

    /** Tapping an event offers to remove it, for one recorded by mistake. */
    private fun remove(r: Recording, event: EventRec) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.record_remove_title)
            .setMessage(R.string.record_remove_body)
            .setPositiveButton(R.string.record_remove) { _, _ ->
                lifecycleScope.launch {
                    graph.matches.removeEvent(event, getString(R.string.record_label_removed, event.minuteLabel()), detail(r))
                    b.root.showMessage(getString(R.string.record_removed))
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private companion object {
        /** Extra room above the score while the offline banner shows. */
        const val OFFLINE_HEAD_TOP = 12
    }
}
