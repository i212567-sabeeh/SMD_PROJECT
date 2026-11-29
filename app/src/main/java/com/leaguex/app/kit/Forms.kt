package com.leaguex.app.kit

import android.view.View
import android.widget.EditText
import androidx.annotation.StringRes
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import com.leaguex.app.R

/** The TextInputLayout around this field, if it has one. */
private val EditText.inputLayout: TextInputLayout?
    get() {
        var parent = parent
        while (parent != null && parent !is TextInputLayout) parent = parent.parent
        return parent as? TextInputLayout
    }

/** Shows [message] under this field, or clears it when null. */
fun EditText.showError(message: CharSequence?) {
    val layout = inputLayout
    if (layout != null) {
        layout.error = message
        layout.isErrorEnabled = message != null
    } else {
        error = message
    }
}

/** Clears or shows [error] under this field, depending on [ok]; returns [ok]. */
fun EditText.check(ok: Boolean, @StringRes error: Int): Boolean {
    showError(if (ok) null else context.getString(error))
    return ok
}

/** The field's text, trimmed. */
val EditText.value: String get() = text?.toString()?.trim().orEmpty()

/** While [on], the button can't be pressed again and says it's working; then it's back as it was. */
fun MaterialButton.busy(on: Boolean) {
    if (on) {
        if (getTag(R.id.busyText) == null) setTag(R.id.busyText, text)
        setText(R.string.auth_working)
        isEnabled = false
    } else {
        (getTag(R.id.busyText) as? CharSequence)?.let { text = it }
        setTag(R.id.busyText, null)
        isEnabled = true
    }
}

/** A message at the bottom of the screen, in the app's snackbar style. */
fun View.showMessage(text: CharSequence, anchor: View? = null): Snackbar =
    Snackbar.make(this, text, Snackbar.LENGTH_LONG).apply {
        if (anchor != null) anchorView = anchor
        show()
    }
