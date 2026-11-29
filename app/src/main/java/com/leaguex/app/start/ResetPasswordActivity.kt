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
import com.leaguex.app.databinding.ActivityResetPasswordBinding
import com.leaguex.app.graph
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.check
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/** Reset password, after Forgot password: the code from the reset email and a new password, which signs the person in. */
class ResetPasswordActivity : LeagueXActivity() {

    private lateinit var binding: ActivityResetPasswordBinding
    private val email: String by lazy { intent.getStringExtra(Extras.EMAIL).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResetPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fitSystemBars(top = binding.root, bottom = binding.footer)
        binding.top.title.setText(R.string.start_reset_title)
        backOn(binding.top.back)

        binding.body.text = getString(R.string.new_password_body, email)
        binding.code.doAfterTextChanged { binding.code.showError(null) }
        binding.password.doAfterTextChanged { binding.password.showError(null) }
        binding.save.setOnClickListener { save() }
    }

    private fun save() {
        val codeOk = binding.code.check(Validation.code(binding.code.value) != null, R.string.auth_need_code)
        val passwordOk = binding.password.check(Validation.password(binding.password.text.toString()), R.string.auth_need_password)
        if (!codeOk || !passwordOk) return
        binding.save.busy(true)
        lifecycleScope.launch {
            val outcome = graph.auth.resetPassword(email, binding.code.value, binding.password.text.toString())
            binding.save.busy(false)
            when (outcome) {
                AuthOutcome.Ok -> endFlow(WelcomeActivity::class, screen(HomeActivity::class))
                is AuthOutcome.Failed -> {
                    val text = outcome.failure.message(this@ResetPasswordActivity)
                    when (outcome.failure) {
                        AuthFailure.BAD_CODE -> binding.code.showError(text)
                        AuthFailure.WEAK_PASSWORD -> binding.password.showError(text)
                        else -> binding.root.showMessage(text, binding.footer)
                    }
                }
            }
        }
    }
}
