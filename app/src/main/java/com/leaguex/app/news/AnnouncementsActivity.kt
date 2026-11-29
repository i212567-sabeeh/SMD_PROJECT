package com.leaguex.app.news

import android.os.Bundle
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.databinding.ActivityAnnouncementsBinding
import com.leaguex.app.databinding.IncludeEmptyStateBinding
import com.leaguex.app.databinding.IncludeNoticeCardBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.keepTogether
import com.leaguex.app.screen

/** 21 Announcements (Extras.ID is the competition): newest first, each opening 22 Announcement detail. */
class AnnouncementsActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityAnnouncementsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        backOn(b.top.back)
        b.top.title.setText(R.string.news_announcements)
        val competition = intent.getStringExtra(Extras.ID) ?: graph.picked.id.value.orEmpty()

        graph.announcements.observe(competition).show { list ->
            b.content.removeAllViews()
            if (list.isEmpty()) {
                val empty = IncludeEmptyStateBinding.inflate(layoutInflater, b.content, true)
                empty.bind(R.drawable.ic_campaign, getString(R.string.news_none_title), getString(R.string.news_none_body))
            }
            for (a in list) {
                val card = IncludeNoticeCardBinding.inflate(layoutInflater, b.content, true)
                card.title.text = keepTogether(a.title)
                card.body.text = keepTogether(a.body)
                card.byline.text = keepTogether(Dates.dayTime(a.createdAt).orEmpty())
                card.root.setOnClickListener { startActivity(screen(AnnouncementActivity::class).putExtra(Extras.ID, a.id)) }
            }
        }
        refresh({ graph.announcements.refresh(competition) })
    }
}
