package com.leaguex.app.start

import android.os.Bundle
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.AuthFailure
import com.leaguex.app.data.repo.AuthOutcome
import com.leaguex.app.data.repo.message
import com.leaguex.app.databinding.ActivityConfirmEmailBinding
import com.leaguex.app.graph
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Confirm email, after Sign up (or Log in with an unconfirmed account): the code from the confirmation email finishes
 * creating the account and signs the person in. A new code can be sent once a minute.
 */
class ConfirmEmailActivity : LeagueXActivity() {

    private lateinit var binding: ActivityConfirmEmailBinding
    private val email: String by lazy { intent.getStringExtra(Extras.EMAIL).orEmpty() }
    private var countdown: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityConfirmEmailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)
        binding.top.title.setText(R.string.email_confirm_title)
        backOn(binding.top.back)

        binding.body.text = getString(R.string.email_confirm_body, email)
        binding.confirm.isEnabled = false
        binding.code.doAfterTextChanged {
            binding.code.showError(null)
            binding.confirm.isEnabled = Validation.code(it?.toString().orEmpty()) != null
        }
        binding.confirm.setOnClickListener { confirm() }
        binding.sendNew.setOnClickListener { sendNew() }
        waitBeforeNextCode()
    }

    private fun confirm() {
        binding.confirm.busy(true)
        lifecycleScope.launch {
            val outcome = graph.auth.confirmEmail(email, binding.code.value)
            binding.confirm.busy(false)
            when (outcome) {
                AuthOutcome.Ok -> {
                    val fromLogIn = intent.getBooleanExtra(Extras.FROM_LOG_IN, false)
                    endFlow(WelcomeActivity::class, screen(if (fromLogIn) HomeActivity::class else GetStartedActivity::class))
                }
                is AuthOutcome.Failed ->
                    if (outcome.failure == AuthFailure.BAD_CODE) binding.code.showError(outcome.failure.message(this@ConfirmEmailActivity))
                    else binding.root.showMessage(outcome.failure.message(this@ConfirmEmailActivity), binding.footer)
            }
        }
    }

    private fun sendNew() {
        binding.sendNew.isEnabled = false
        lifecycleScope.launch {
            when (val outcome = graph.auth.resendConfirmation(email)) {
                AuthOutcome.Ok -> {
                    binding.root.showMessage(getString(R.string.email_confirm_sent), binding.footer)
                    waitBeforeNextCode()
                }
                is AuthOutcome.Failed -> {
                    binding.sendNew.isEnabled = true
                    binding.root.showMessage(outcome.failure.message(this@ConfirmEmailActivity), binding.footer)
                }
            }
        }
    }

    /** Supabase sends at most one code a minute to an address, so the button says when the next one can go. */
    private fun waitBeforeNextCode() {
        countdown?.cancel()
        countdown = lifecycleScope.launch {
            binding.sendNew.isEnabled = false
            for (seconds in RESEND_SECONDS downTo 1) {
                binding.sendNew.text = getString(R.string.email_confirm_send_new_in, seconds)
                delay(1_000)
            }
            binding.sendNew.setText(R.string.email_confirm_send_new)
            binding.sendNew.isEnabled = true
        }
    }

    private companion object {
        const val RESEND_SECONDS = 60
    }
}
