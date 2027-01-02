package io.github.jeroenzzx.salustua

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/*
 * Keeps the look the same in FotoSlide, Salustua, Luxaeris, Libratua and Lectaeris. Whoever changes it tells the others,
 * and each of them only listens to the rest of the family, known by the key they are signed with.
 */

/** The apps with the fingerprint of the key that signs them. */
private val FAMILY = mapOf(
    "io.github.jeroenzzx.fotoslide" to "4bd8e6bf377921b78abc5a0a83f7bda6d9b97b706f131ea6cddde59dcfdeef26",
    "io.github.jeroenzzx.salustua" to "29ce7efd412d0166589962a6bde6b71c8797185405d896cba718a276a4ef1233",
    "io.github.jeroenzzx.luxaeris" to "2b8f3c45822fbf4a682aa9120434e1797ce284a5be00f415634435ee2861cbb1",
    "io.github.jeroenzzx.libratua" to "821524d2ab7e30b87ac086c45faf4e9cadaf7dbb98951ba5a5c88bb48a217306",
    "io.github.jeroenzzx.lectaeris" to "f0190a34dd1f82b838e17861b663b31664942821f9ffb436348be3b0126b05c6",
)
private const val TRIAL = ".debug"
private const val SHOW = "show"
private const val TAKE = "take"
private const val LOOK = "look"

/** Whether [app] is one of the family, and not something else that took its name. Trial versions only know each other. */
private fun Context.trusts(app: String): Boolean {
    val print = FAMILY[app.removeSuffix(TRIAL)] ?: return false
    if (app.endsWith(TRIAL) != packageName.endsWith(TRIAL)) return false
    if (app.endsWith(TRIAL)) return packageManager.checkSignatures(packageName, app) == PackageManager.SIGNATURE_MATCH
    val key = ByteArray(32) { print.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    return packageManager.hasSigningCertificate(app, key, PackageManager.CERT_INPUT_SHA256)
}

/** The others, as far as they are on this phone. */
fun Context.siblings(): List<String> {
    val end = if (packageName.endsWith(TRIAL)) TRIAL else ""
    return FAMILY.keys.map { it + end }.filter { it != packageName && trusts(it) }
}

/** Not on the main thread: this may have to start the other app. An older version of it simply doesn't answer. */
private fun Context.ask(app: String, what: String, look: String? = null): String? =
    runCatching { contentResolver.call(Uri.parse("content://$app.look"), what, look, null)?.getString(LOOK) }.getOrNull()

fun Context.showSiblings(look: Look) = siblings().forEach { ask(it, TAKE, look.asText()) }

/** What the others look like, if one of them was ever changed. */
fun Context.lookOfSiblings(): String? = siblings().firstNotNullOfOrNull { ask(it, SHOW) }

/** The look of [text], but saving power stays a choice for each app. */
fun Look.dressedAs(text: String) = Look.from(text).copy(inPowerSave = inPowerSave)

/** Where the others come in. It holds nothing but the look, and answers nobody else. */
class LookProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        val from = callingPackage ?: return null
        val prefs = LookStore.prefsOf(context)
        if (!context.trusts(from) || !LookStore.isShared(prefs)) return null
        when (method) {
            SHOW -> prefs.getString(LookStore.NAME, null)?.let { return Bundle().apply { putString(LOOK, it) } }
            TAKE -> if (arg != null) {
                val next = Look.from(prefs.getString(LookStore.NAME, null)).dressedAs(arg)
                prefs.edit().putString(LookStore.NAME, next.asText()).apply()
            }
        }
        return null
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, values: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}
