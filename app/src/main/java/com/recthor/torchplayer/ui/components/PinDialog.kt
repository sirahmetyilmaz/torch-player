package com.recthor.torchplayer.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.recthor.torchplayer.R
import com.recthor.torchplayer.core.settings.ParentalLockStore

/** The app's parental lock, or null where none is wired (previews, tests). */
val LocalParentalLock = staticCompositionLocalOf<ParentalLockStore?> { null }

@Composable
fun ProvideParentalLock(store: ParentalLockStore, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalParentalLock provides store, content = content)

/** Asks for the PIN when one is set; runs [action] directly otherwise. */
class PinGate internal constructor(
    private val hasPin: () -> Boolean,
    private val request: (() -> Unit) -> Unit,
) {
    fun run(action: () -> Unit) = if (hasPin()) request(action) else action()
}

@Composable
fun rememberPinGate(): PinGate {
    val store = LocalParentalLock.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    pending?.let { action ->
        PinDialog(
            title = stringResource(R.string.pin_required_title),
            onDismiss = { pending = null },
            onSubmit = { pin ->
                if (store?.verify(pin) != false) {
                    pending = null
                    action()
                    true
                } else {
                    false
                }
            },
        )
    }
    return remember(store) { PinGate(hasPin = { store?.hasPin?.value == true }, request = { pending = it }) }
}

/**
 * Four digit PIN entry. [onSubmit] returns false for a wrong PIN, which keeps the dialog open
 * with an error.
 */
@Composable
fun PinDialog(
    title: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Boolean,
    message: String? = null,
) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    fun submit() {
        if (!ParentalLockStore.isValidPin(pin)) return
        if (!onSubmit(pin)) {
            wrong = true
            pin = ""
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        title = { Text(title, textAlign = TextAlign.Center) },
        text = {
            Column {
                message?.let {
                    Text(
                        it,
                        modifier = Modifier.padding(bottom = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = pin,
                    onValueChange = { value ->
                        pin = value.filter(Char::isDigit).take(ParentalLockStore.PIN_LENGTH)
                        wrong = false
                        if (pin.length == ParentalLockStore.PIN_LENGTH) submit()
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    singleLine = true,
                    label = { Text(stringResource(R.string.pin_label)) },
                    isError = wrong,
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.pin_wrong)) }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = pin.length == ParentalLockStore.PIN_LENGTH) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

