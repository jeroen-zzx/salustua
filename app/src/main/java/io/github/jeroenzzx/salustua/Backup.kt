package io.github.jeroenzzx.salustua

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Writes everything to a folder of the owner's choice, once a day and after each workout. */
class AutoBackup(private val app: SalustuaApp) {
    private val oneAtATime = Mutex()

    fun choose(folder: Uri?) {
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        app.settings.backupFolder?.takeIf { it != folder }?.let {
            try {
                app.contentResolver.releasePersistableUriPermission(it, access)
            } catch (_: SecurityException) {
                // It was withdrawn already.
            }
        }
        if (folder != null) app.contentResolver.takePersistableUriPermission(folder, access)
        app.settings.backupFolder = folder
        app.settings.backupResult = null
    }

    /** Whether it went well, or null when there was nothing to do. */
    suspend fun run(always: Boolean = false): Boolean? = oneAtATime.withLock {
        val folder = app.settings.backupFolder ?: return null
        val today = LocalDate.now().toString()
        if (!always && app.settings.backupResult == today) return null
        try {
            withContext(Dispatchers.IO) { write(folder) }
            app.settings.backupResult = today
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Salustua", "Backup", e)
            app.settings.backupResult = FAILED
            false
        }
    }

    private fun write(folder: Uri) {
        val files = app.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val name = PREFIX + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".zip"
        val file = checkNotNull(DocumentsContract.createDocument(files, parent, "application/zip", name)) { "No file" }
        try {
            checkNotNull(files.openOutputStream(file, "wt")).use {
                writeBackup(it, app.workouts.all.value, app.settings.profile.value, app.settings.export())
            }
        } catch (e: Exception) {
            DocumentsContract.deleteDocument(files, file) // Half a backup is worse than none.
            throw e
        }
        // Only now that the new one is complete, and only files with a name that this app gives.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mine = mutableListOf<Pair<String, String>>()
        files.query(children, columns, null, null, null)?.use {
            while (it.moveToNext()) if (OWN.matches(it.getString(1).orEmpty())) mine += it.getString(1) to it.getString(0)
        }
        mine.sortedByDescending { it.first }.drop(KEPT).forEach { (_, id) ->
            DocumentsContract.deleteDocument(files, DocumentsContract.buildDocumentUriUsingTree(folder, id))
        }
    }

    companion object {
        const val FAILED = "failed"
        const val KEPT = 10
        private const val PREFIX = "salustua-auto-"
        private val OWN = Regex("""salustua-auto-\d{8}-\d{6}\.zip""")
    }
}
