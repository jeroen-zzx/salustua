package io.github.jeroenzzx.salustua

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as Phone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect

/** What the phone allows while the screen is off. */
data class Allowed(val place: Boolean, val exactly: Boolean, val unlimited: Boolean, val saving: Boolean)

private val Context.power get() = getSystemService(PowerManager::class.java)

fun Context.allowed(): Allowed {
    fun may(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    return Allowed(
        may(Manifest.permission.ACCESS_COARSE_LOCATION), may(Manifest.permission.ACCESS_FINE_LOCATION),
        power.isIgnoringBatteryOptimizations(packageName), power.isPowerSaveMode,
    )
}

/** For the log: whether the phone holds back GPS, and whether the screen is on. */
fun Context.powerState() = "saving=${power.isPowerSaveMode} place=${power.locationPowerSaveMode} screen=${power.isInteractive} " +
    "unlimited=${power.isIgnoringBatteryOptimizations(packageName)}"

private fun Context.open(vararg intents: Intent) {
    for (intent in intents) try {
        return startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Not every phone has every page. The next one is less exact.
    }
}

private val Context.self get() = Uri.fromParts("package", packageName, null)

// Google Play only wants this from some kinds of apps. This one is not there, and it needs it to measure a whole run.
@SuppressLint("BatteryLife")
private fun Context.askUnlimited() = open(
    Intent(Phone.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, self), Intent(Phone.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)

private fun Context.openSaver() = open(Intent(Phone.ACTION_BATTERY_SAVER_SETTINGS), Intent(Phone.ACTION_SETTINGS))

/** Up to date again after coming back from the settings of the phone. */
@Composable
private fun rememberAllowed(): Allowed {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.allowed()) }
    LifecycleResumeEffect(Unit) {
        allowed = context.allowed()
        onPauseOrDispose {}
    }
    return allowed
}

/** Before a workout outside, only when something can get in the way. */
@Composable
fun BackgroundNotice() {
    val context = LocalContext.current
    val settings = context.app.settings
    val allowed = rememberAllowed()
    var later by remember { mutableStateOf(settings.batteryLater) }
    if (allowed.saving) Panel(stringResource(R.string.saver_on)) {
        Text(stringResource(R.string.saver_note), color = Fold.Quiet)
        SecondaryButton(stringResource(R.string.open_saver), { context.openSaver() })
    }
    if (!allowed.unlimited && !later) Panel(stringResource(R.string.background)) {
        Text(stringResource(R.string.unlimited_ask), color = Fold.Quiet)
        Loose {
            SecondaryButton(stringResource(R.string.allow), { context.askUnlimited() })
            QuietButton(stringResource(R.string.not_now), {
                settings.batteryLater = true
                later = true
            })
        }
    }
}

/** Everything that decides whether measuring goes on with the screen off, in one place. */
@Composable
fun BackgroundSettings() {
    val context = LocalContext.current
    val allowed = rememberAllowed()
    Panel {
        Text(stringResource(R.string.background_how), color = Fold.Quiet)
        Hairline()
        State(R.string.place, if (allowed.exactly) R.string.place_fine else if (allowed.place) R.string.place_rough else R.string.place_none, allowed.exactly)
        if (!allowed.exactly) SecondaryButton(stringResource(R.string.phone_settings), {
            context.open(Intent(Phone.ACTION_APPLICATION_DETAILS_SETTINGS, context.self))
        })
        Hairline()
        State(R.string.battery_use, if (allowed.unlimited) R.string.unlimited_yes else R.string.unlimited_no, allowed.unlimited)
        if (!allowed.unlimited) SecondaryButton(stringResource(R.string.allow), { context.askUnlimited() })
        Hairline()
        State(R.string.saver, if (allowed.saving) R.string.saver_note else R.string.saver_off, !allowed.saving)
        if (allowed.saving) SecondaryButton(stringResource(R.string.open_saver), { context.openSaver() })
    }
    LockScreenSettings()
    Panel(stringResource(R.string.samsung)) { Text(stringResource(R.string.samsung_note), color = Fold.Quiet) }
}

/** How a workout goes, to see without unlocking the phone. */
@Composable
private fun LockScreenSettings() = Panel(stringResource(R.string.lock_screen)) {
    val context = LocalContext.current
    val settings = context.app.settings
    var on by remember { mutableStateOf(settings.lockInfo) }
    ToggleRow(stringResource(R.string.lock_info), on, stringResource(R.string.lock_info_note)) {
        settings.lockInfo = it
        on = it
    }
    Hairline()
    Text(stringResource(R.string.lock_info_samsung), color = Fold.Quiet)
    SecondaryButton(stringResource(R.string.phone_notifications), {
        context.open(
            Intent(Phone.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Phone.EXTRA_APP_PACKAGE, context.packageName),
            Intent(Phone.ACTION_APPLICATION_DETAILS_SETTINGS, context.self),
        )
    })
}

@Composable
private fun State(title: Int, text: Int, fine: Boolean) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(text), color = if (fine) Fold.Quiet else MaterialTheme.colorScheme.error)
}
