package io.github.jeroenzzx.salustua

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed

/** Fingerprint or face, or else the phone's own PIN, pattern or password. */
private const val WAYS_IN = Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL

/** Locked from the start, and again after a minute out of sight. Kept outside the screen, which folding rebuilds. */
object Lock {
    var open by mutableStateOf(false)
        private set
    private var leftAt = 0L

    fun unlocked() {
        open = true
    }

    fun left() {
        leftAt = SystemClock.elapsedRealtime()
    }

    fun back() {
        if (SystemClock.elapsedRealtime() - leftAt > 60_000) open = false
    }
}

/** False when the phone itself has no screen lock, so there is nothing to ask for. */
private fun canAsk(context: Context): Boolean =
    context.getSystemService(BiometricManager::class.java).canAuthenticate(WAYS_IN) !in
        listOf(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED, BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)

private fun ask(context: Context, onSuccess: () -> Unit) = BiometricPrompt.Builder(context)
    .setTitle(context.getString(R.string.unlock_title))
    .setAllowedAuthenticators(WAYS_IN)
    .build()
    .authenticate(
        CancellationSignal(), context.mainExecutor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        },
    )

@Composable
fun LockScreen() {
    val context = LocalActivity.current ?: LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Whoever removed the phone's screen lock knew it; staying locked would shut the owner out.
    fun unlock() = if (canAsk(context)) ask(context, Lock::unlocked) else Lock.unlocked()
    LaunchedEffect(Unit) { lifecycle.withResumed { unlock() } }
    Shell(emptyList(), 0, {}) {
        Page(stringResource(R.string.app_name)) {
            Panel {
                Text(stringResource(R.string.locked))
                PrimaryButton(stringResource(R.string.unlock), ::unlock)
            }
        }
    }
}

/** Switching the lock on or off takes unlocking as well. */
@Composable
fun LockRow() {
    val context = LocalActivity.current ?: LocalContext.current
    val settings = context.app.settings
    var lock by remember { mutableStateOf(settings.lock) }

    fun set(value: Boolean) {
        Lock.unlocked()
        settings.lock = value
        lock = value
        (context as? Activity)?.hideFromRecents(value)
    }
    ToggleRow(stringResource(R.string.lock), lock, stringResource(R.string.lock_note)) { value ->
        if (canAsk(context)) ask(context) { set(value) }
        else if (value) Toast.makeText(context, R.string.lock_unavailable, Toast.LENGTH_LONG).show()
        else set(false)
    }
}

/** A locked app shouldn't show its contents in the list of recent apps. */
fun Activity.hideFromRecents(hide: Boolean) = setRecentsScreenshotEnabled(!hide)
