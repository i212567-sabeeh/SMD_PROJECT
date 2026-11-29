package com.leaguex.app.start

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.AuthFailure
import com.leaguex.app.data.repo.AuthOutcome
import com.leaguex.app.data.repo.message
import com.leaguex.app.databinding.ActivityLogInBinding
import com.leaguex.app.graph
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.check
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/** 04 Log in. An account that was never confirmed gets a new code and goes to Confirm email. */
class LogInActivity : LeagueXActivity() {

    private lateinit var binding: ActivityLogInBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLogInBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)
        binding.top.title.setText(R.string.start_log_in)
        backOn(binding.top.back)

        binding.logIn.setOnClickListener { logIn() }
        binding.forgot.setOnClickListener {
            startActivity(screen(ForgotPasswordActivity::class).putExtra(Extras.EMAIL, binding.email.value))
        }
        binding.createAccount.setOnClickListener { returnTo(SignUpActivity::class) }
    }

    private fun logIn() {
        val email = binding.email.value
        val password = binding.password.text.toString()
        val emailOk = binding.email.check(Validation.email(email), R.string.auth_need_email)
        val passwordOk = binding.password.check(password.isNotEmpty(), R.string.auth_need_password)
        if (!emailOk || !passwordOk) return

        binding.logIn.busy(true)
        lifecycleScope.launch {
            val outcome = graph.auth.logIn(email, password)
            when {
                outcome == AuthOutcome.Ok -> endFlow(WelcomeActivity::class, screen(HomeActivity::class))
                outcome is AuthOutcome.Failed && outcome.failure == AuthFailure.NOT_CONFIRMED -> {
                    graph.auth.resendConfirmation(email)
                    startActivity(
                        screen(ConfirmEmailActivity::class).putExtra(Extras.EMAIL, email).putExtra(Extras.FROM_LOG_IN, true),
                    )
                }
                outcome is AuthOutcome.Failed && outcome.failure == AuthFailure.WRONG_DETAILS ->
                    binding.password.showError(outcome.failure.message(this@LogInActivity))
                outcome is AuthOutcome.Failed ->
                    binding.root.showMessage(outcome.failure.message(this@LogInActivity), binding.footer)
            }
            binding.logIn.busy(false)
        }
    }
}
