package com.leaguex.app.news

import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.leaguex.app.databinding.ActivityAnnouncementBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.avatar
import com.leaguex.app.kit.keepTogether
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** 22 Announcement detail (Extras.ID is the announcement): its title, who posted it and when, and the message. */
@OptIn(ExperimentalCoroutinesApi::class)
class AnnouncementActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityAnnouncementBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        backOn(b.top.back)
        b.top.title.setText(R.string.news_announcement)
        b.top.action.isVisible = true
        b.top.action.setIconResource(R.drawable.ic_share)
        b.top.action.contentDescription = getString(R.string.league_cd_share)
        b.matches.isVisible = false
        val id = intent.getStringExtra(Extras.ID).orEmpty()

        val g = graph
        b.headline.setText(R.string.news_loading)
        b.body.text = ""
        // Opened from a notification, the announcement may not be on the phone yet.
        lifecycleScope.launch {
            val loaded = g.announcements.refreshOne(id)
            if (loaded is Outcome.Failed && loaded.failure == Failure.NOT_FOUND) b.headline.setText(R.string.news_missing)
        }
        g.announcements.observeOne(id).flatMapLatest { a ->
            if (a == null) flowOf(null) else g.profiles.observe(a.authorId).map { author -> a to author }
        }.show { pair ->
            val (a, author) = pair ?: return@show
            b.headline.text = a.title
            b.body.text = keepTogether(a.body)
            val name = author?.fullName.orEmpty()
            b.avatar.avatar(name, author?.photoPath)
            b.byline.text = getString(R.string.news_byline, name.ifEmpty { getString(R.string.news_organizer) })
            b.posted.text = keepTogether(Dates.dayTime(a.createdAt).orEmpty())
            b.top.action.setOnClickListener {
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${a.title}\n\n${a.body}")
                startActivity(Intent.createChooser(share, getString(R.string.league_cd_share)))
            }
            if (author == null) refresh({ g.profiles.refresh(a.authorId) })
        }
    }
}
