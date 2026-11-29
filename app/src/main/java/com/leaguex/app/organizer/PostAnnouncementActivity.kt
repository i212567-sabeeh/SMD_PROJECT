package com.leaguex.app.organizer

import android.os.Bundle
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.rows.AnnouncementRec
import com.leaguex.app.databinding.ActivityPostAnnouncementBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.value
import com.leaguex.app.news.AnnouncementsActivity
import com.leaguex.app.screen

/**
 * 43 Post announcement (Extras.ID is the competition): a title and message for everyone following or only the
 * captains, with a push when the switch is on. Post opens the competition's announcements.
 */
class PostAnnouncementActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityPostAnnouncementBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.post_title)
        b.top.back.setIconResource(R.drawable.ic_close)
        b.top.back.contentDescription = getString(R.string.create_cd_close)
        backOn(b.top.back)
        val competition = intent.getStringExtra(Extras.ID) ?: graph.picked.id.value.orEmpty()
        b.push.bind(R.string.post_push, R.string.post_push_body, on = true)
        val audiences = resources.getStringArray(R.array.audiences)
        b.audience.setSimpleItems(audiences)
        b.audience.setText(audiences.first(), false)

        b.post.setOnClickListener {
            b.headline.showError(if (b.headline.value.isEmpty()) getString(R.string.post_need_title) else null)
            b.message.showError(if (b.message.value.isEmpty()) getString(R.string.post_need_message) else null)
            if (b.headline.value.isEmpty() || b.message.value.isEmpty()) return@setOnClickListener
            val audience = if (b.audience.text.toString() == audiences.getOrNull(1)) AnnouncementRec.AUDIENCE_CAPTAINS else AnnouncementRec.AUDIENCE_EVERYONE
            act(b.post, { graph.announcements.post(competition, b.headline.value, b.message.value, audience, b.push.toggle.isChecked) }) {
                startActivity(screen(AnnouncementsActivity::class).putExtra(Extras.ID, competition))
                finish()
            }
        }
    }
}
