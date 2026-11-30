package com.leaguex.app.players

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.across.opensSyncStatus
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.Places
import com.leaguex.app.data.message
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.data.valueOrNull
import com.leaguex.app.databinding.ActivityEditProfileBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.PhotoPicker
import com.leaguex.app.kit.avatar
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.picture
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.showSavedOffline
import com.leaguex.app.kit.value
import com.leaguex.app.kit.showError
import com.leaguex.app.start.Validation
import com.google.android.material.chip.Chip
import androidx.core.view.children
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 25 Edit profile: photo, phone and where you live. With no connection, changes are saved on the phone and upload
 * later (25 Saved offline); a new photo uploads straight away when it can (53 Photo upload / Uploading).
 */
class EditProfileActivity : LeagueXActivity() {

    private lateinit var b: ActivityEditProfileBinding
    private val me: String by lazy { graph.auth.userId.orEmpty() }
    private var online = true

    /** The phone number the form started with: Save leaves it alone unless it was changed. */
    private var loadedPhone: String? = null

    private val picker = PhotoPicker(this) { picture -> setPhoto(picture) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityEditProfileBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.edit_title)
        backOn(b.top.back)
        b.offline.root.opensSyncStatus()
        b.cancelUpload.isVisible = false

        b.province.setSimpleItems(Places.provinces.toTypedArray())
        b.province.setOnItemClickListener { _, _, position, _ ->
            b.city.setText("", false)
            b.city.setSimpleItems(Places.citiesIn(Places.provinces[position]).toTypedArray())
        }

        val g = graph
        // The form starts from the phone's copy, once; what's typed isn't overwritten by later refreshes.
        lifecycleScope.launch {
            val profile = g.profiles.observe(me).first()
            val contacts = g.profiles.observeContacts(me).first()
            loadedPhone = contacts?.phone.orEmpty()
            b.phone.setText(loadedPhone)
            b.name.setText(profile?.fullName.orEmpty())
            val saved = profile?.positions.orEmpty()
            b.positions.children.filterIsInstance<Chip>().forEach { it.isChecked = it.text.toString() in saved }
            b.province.setText(profile?.province.orEmpty(), false)
            profile?.province?.let { b.city.setSimpleItems(Places.citiesIn(it).toTypedArray()) }
            b.city.setText(profile?.city.orEmpty(), false)
            g.images.waitingPhoto(me)?.let { waiting ->
                b.avatar.picture(waiting, round = true)
                b.photoWaiting.isVisible = true
                b.changePhoto.isVisible = false
            }
        }
        combine(g.profiles.observe(me), g.connectivity.online) { profile, online -> profile to online }.show { (profile, online) ->
            this.online = online
            b.offline.root.isVisible = !online
            // A photo just picked, or one waiting to upload, stays shown over the saved one.
            if (!b.photoWaiting.isVisible && !b.uploading.isVisible) b.avatar.avatar(profile?.fullName.orEmpty(), profile?.photoPath)
        }
        refresh({ g.profiles.refresh(me) }, { g.profiles.refreshContacts(me) })

        b.changePhoto.setOnClickListener { picker.showSheet(R.string.photo_title) }
        b.avatar.setOnClickListener { picker.showSheet(R.string.photo_title) }
        b.save.setOnClickListener { save() }
    }

    /** The new photo shows at once; it uploads now, or waits on the phone for a connection. */
    private fun setPhoto(picture: ByteArray) {
        b.avatar.picture(picture, round = true)
        b.uploading.isVisible = true
        b.progress.isIndeterminate = true
        b.progressText.setText(R.string.photo_uploading_now)
        b.changePhoto.isVisible = false
        lifecycleScope.launch {
            val saved = graph.images.setMyPhoto(picture, getString(R.string.sync_item_photo), getString(R.string.photo_detail))
            b.uploading.isVisible = false
            val waiting = saved.valueOrNull() == false
            b.photoWaiting.isVisible = waiting
            b.changePhoto.isVisible = !waiting
            when {
                saved is Outcome.Failed -> b.root.showMessage(saved.failure.message(this@EditProfileActivity), b.footer)
                waiting -> b.root.showSavedOffline(b.footer)
                else -> b.root.showMessage(getString(R.string.photo_saved), b.footer)
            }
        }
    }

    private fun save() {
        if (!Validation.name(b.name.value)) {
            b.name.showError(getString(R.string.auth_need_name))
            return
        }
        b.name.showError(null)
        val positions = b.positions.children.filterIsInstance<Chip>().filter { it.isChecked }.map { it.text.toString() }.toList()
        val change = ProfileChange(
            fullName = b.name.value,
            positions = positions,
            province = b.province.value.ifEmpty { null },
            city = b.city.value.ifEmpty { null },
        )
        val wasOnline = online
        b.save.busy(true)
        lifecycleScope.launch {
            val label = getString(R.string.edit_title)
            val saved = graph.profiles.updateMe(change, label, getString(R.string.photo_detail))
            // Only a changed number is saved, so a form that couldn't load the old one never blanks it.
            val phoneChanged = loadedPhone != null && b.phone.value != loadedPhone
            val phone = if (saved is Outcome.Ok && phoneChanged) graph.profiles.saveMyPhone(b.phone.value, getString(R.string.edit_phone), getString(R.string.photo_detail)) else saved
            b.save.busy(false)
            when {
                phone is Outcome.Failed -> b.root.showMessage(phone.failure.message(this@EditProfileActivity), b.footer)
                !wasOnline -> b.root.showSavedOffline(b.footer)
                else -> finish()
            }
        }
    }
}
