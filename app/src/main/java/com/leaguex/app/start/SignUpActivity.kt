package com.leaguex.app.start

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.AuthFailure
import com.leaguex.app.data.repo.AuthOutcome
import com.leaguex.app.data.repo.message
import com.leaguex.app.databinding.ActivitySignUpBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.check
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/** 03 Sign up: name, email and password. Creating the account emails a code, which Confirm email asks for. */
class SignUpActivity : LeagueXActivity() {

    private lateinit var binding: ActivitySignUpBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignUpBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)
        binding.top.title.setText(R.string.start_create_account)
        backOn(binding.top.back)

        binding.createAccount.setOnClickListener { createAccount() }
        binding.logIn.setOnClickListener { returnTo(LogInActivity::class) }
    }

    private fun createAccount() {
        val password = binding.password.text.toString()
        val nameOk = binding.name.check(Validation.name(binding.name.value), R.string.auth_need_name)
        val emailOk = binding.email.check(Validation.email(binding.email.value), R.string.auth_need_email)
        val passwordOk = binding.password.check(Validation.password(password), R.string.auth_need_password)
        if (!nameOk || !emailOk || !passwordOk) return

        binding.createAccount.busy(true)
        lifecycleScope.launch {
            val outcome = graph.auth.signUp(binding.name.value, binding.email.value, password)
            binding.createAccount.busy(false)
            when (outcome) {
                AuthOutcome.Ok -> startActivity(screen(ConfirmEmailActivity::class).putExtra(Extras.EMAIL, binding.email.value))
                is AuthOutcome.Failed -> {
                    val text = outcome.failure.message(this@SignUpActivity)
                    when (outcome.failure) {
                        AuthFailure.EMAIL_TAKEN -> binding.email.showError(text)
                        AuthFailure.WEAK_PASSWORD -> binding.password.showError(text)
                        else -> binding.root.showMessage(text, binding.footer)
                    }
                }
            }
        }
    }
}
