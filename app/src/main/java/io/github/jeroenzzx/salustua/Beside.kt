package io.github.jeroenzzx.salustua

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.widget.Toast

/** Another app on this phone. */
data class OtherApp(val id: String, val name: String)

/** What someone may want to see or hear during a workout. */
enum class Kind(val category: Int, val known: Set<String>) {
    MUSIC(ApplicationInfo.CATEGORY_AUDIO, setOf("com.spotify.music", "com.google.android.apps.youtube.music")),
    VIDEO(ApplicationInfo.CATEGORY_VIDEO, setOf("com.google.android.youtube", "com.netflix.mediaclient")),
}

/** Everything that can be opened, first what says it is of this [kind], and how many those are. */
fun Context.appsFor(kind: Kind): Pair<List<OtherApp>, Int> {
    val all = packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.ResolveInfoFlags.of(0),
    ).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName != packageName }
    val (fitting, others) = all.partition { it.packageName in kind.known || it.category == kind.category }
    fun List<ApplicationInfo>.named() =
        map { OtherApp(it.packageName, it.loadLabel(packageManager).toString()) }.sortedBy { it.name.lowercase() }
    return fitting.named() + others.named() to fitting.size
}

/** The chosen apps that are still there. Before anything was chosen, the ones almost everybody means. */
fun Context.chosenApps(kind: Kind): List<OtherApp> {
    val chosen = app.settings.apps(kind) ?: kind.known.toList()
    return chosen.mapNotNull { id ->
        if (packageManager.getLaunchIntentForPackage(id) == null) return@mapNotNull null
        OtherApp(id, packageManager.getApplicationInfo(id, 0).loadLabel(packageManager).toString())
    }
}

fun Context.openApp(id: String, flags: Int = 0) {
    val open = packageManager.getLaunchIntentForPackage(id)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or flags) ?: return
    try {
        startActivity(open)
    } catch (e: Exception) {
        Recorder.log("Could not open an app: $e")
        Toast.makeText(this, R.string.app_not_opened, Toast.LENGTH_LONG).show()
    }
}

/** The small window with the main meters, on top of any other app. */
object SmallWindow {
    private fun params(context: Context, byItself: Boolean): PictureInPictureParams {
        val paused = Recorder.live.value?.pausedAt != null
        val title = context.getString(if (paused) R.string.resume else R.string.pause)
        val icon = Icon.createWithResource(context, if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 10))
            .setAutoEnterEnabled(byItself)
            .setSeamlessResizeEnabled(false)
            .setActions(listOf(RemoteAction(icon, title, title, MeasureService.pauseIntent(context))))
            .build()
    }

    private fun can(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** To be called whenever a workout starts, stops or pauses. [byItself] is up to the setting. */
    fun prepare(activity: Activity, byItself: Boolean = activity.app.settings.smallWindow) {
        if (!can(activity)) return
        val running = Recorder.live.value?.running == true
        activity.setPictureInPictureParams(params(activity, running && byItself))
    }

    fun open(activity: Activity): Boolean {
        val opened = try {
            can(activity) && activity.enterPictureInPictureMode(params(activity, activity.app.settings.smallWindow))
        } catch (e: IllegalStateException) {
            Recorder.log("No small window: $e")
            false
        }
        if (!opened) Toast.makeText(activity, R.string.no_small_window, Toast.LENGTH_LONG).show()
        return opened
    }

    /**
     * Unfolded, the other app comes next to this one. On the cover screen it gets all of it, with this one small on top.
     * Getting small has to be off for the first, or Android puts whatever was open before in this place.
     */
    fun beside(activity: Activity, id: String, wide: Boolean) {
        val split = wide || activity.isInMultiWindowMode
        prepare(activity, byItself = !split)
        activity.openApp(id, if (split) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0)
        // Long enough for the other app to be there. After that leaving is up to the setting again.
        Handler(Looper.getMainLooper()).postDelayed({ if (!activity.isDestroyed) prepare(activity) }, 3_000)
    }
}
