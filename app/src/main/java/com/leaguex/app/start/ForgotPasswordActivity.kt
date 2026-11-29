package com.leaguex.app.start

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.AuthOutcome
import com.leaguex.app.data.repo.message
import com.leaguex.app.databinding.ActivityForgotPasswordBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.check
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/**
 * 05 Forgot password: the email signed up with, then "Check your email". The email holds a code, which Reset password
 * takes with the new password.
 */
class ForgotPasswordActivity : LeagueXActivity() {

    private lateinit var binding: ActivityForgotPasswordBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityForgotPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)
        binding.top.title.setText(R.string.start_reset_title)
        backOn(binding.top.back)

        binding.email.setText(intent.getStringExtra(Extras.EMAIL).orEmpty())
        show(sent = false)
        binding.sendLink.setOnClickListener {
            if (binding.email.check(Validation.email(binding.email.value), R.string.auth_need_email)) send(binding.sendLink)
        }
        binding.sendAgain.setOnClickListener { send(binding.sendAgain) }
        // Once the email is on its way, the footer's button goes on to typing the code.
        binding.backToLogIn.setText(R.string.start_enter_code)
        binding.backToLogIn.setOnClickListener {
            startActivity(screen(ResetPasswordActivity::class).putExtra(Extras.EMAIL, binding.email.value))
        }
    }

    private fun send(button: com.google.android.material.button.MaterialButton) {
        button.busy(true)
        lifecycleScope.launch {
            val outcome = graph.auth.sendReset(binding.email.value)
            button.busy(false)
            when (outcome) {
                AuthOutcome.Ok -> show(sent = true)
                is AuthOutcome.Failed -> binding.root.showMessage(outcome.failure.message(this@ForgotPasswordActivity), binding.footer)
            }
        }
    }

    private fun show(sent: Boolean) {
        binding.form.isVisible = !sent
        binding.sendLink.isVisible = !sent
        binding.sent.isVisible = sent
        binding.backToLogIn.isVisible = sent
        binding.sendAgainRow.isVisible = sent
        if (sent) {
            binding.empty.bind(
                R.drawable.ic_mark_email_read,
                getString(R.string.start_check_title),
                getString(R.string.start_check_body, binding.email.value),
            )
        }
    }
}
