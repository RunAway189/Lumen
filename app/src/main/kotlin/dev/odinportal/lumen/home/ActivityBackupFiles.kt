package dev.odinportal.lumen.home

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import dev.odinportal.lumen.home.shell.BackupFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Backup files through the current MainActivity's document pickers (create and open). The pending work lives here so a
 * result delivered to a recreated activity still finishes it.
 */
class ActivityBackupFiles(private val context: Context, private val scope: CoroutineScope) : BackupFiles {
    private var createLauncher: ActivityResultLauncher<String>? = null
    private var openLauncher: ActivityResultLauncher<Array<String>>? = null
    private var pendingSave: Pair<String, (Boolean) -> Unit>? = null
    private var pendingOpen: ((String?) -> Unit)? = null

    fun attach(create: ActivityResultLauncher<String>, open: ActivityResultLauncher<Array<String>>) {
        createLauncher = create
        openLauncher = open
    }

    fun detach(create: ActivityResultLauncher<String>) {
        if (createLauncher === create) {
            createLauncher = null
            openLauncher = null
        }
    }

    fun onCreated(uri: Uri?) {
        val (text, done) = pendingSave ?: return
        pendingSave = null
        if (uri == null) {
            done(false)
            return
        }
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
                } catch (e: IOException) {
                    LumenLog.w(TAG, "Backup not written", e.message)
                    false
                } catch (e: SecurityException) {
                    LumenLog.w(TAG, "Backup not written", e.message)
                    false
                }
            }
            done(written)
        }
    }

    fun onOpened(uri: Uri?) {
        val done = pendingOpen ?: return
        pendingOpen = null
        if (uri == null) {
            done(null)
            return
        }
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use(::readCapped)
                } catch (e: IOException) {
                    LumenLog.w(TAG, "Backup not read", e.message)
                    null
                } catch (e: SecurityException) {
                    LumenLog.w(TAG, "Backup not read", e.message)
                    null
                }
            }
            done(text)
        }
    }

    override fun save(name: String, text: String, done: (Boolean) -> Unit): Boolean {
        val launcher = createLauncher ?: return false
        pendingSave = text to done
        return try {
            launcher.launch(name)
            true
        } catch (_: ActivityNotFoundException) {
            pendingSave = null
            false
        }
    }

    override fun open(done: (String?) -> Unit): Boolean {
        val launcher = openLauncher ?: return false
        pendingOpen = done
        return try {
            launcher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            true
        } catch (_: ActivityNotFoundException) {
            pendingOpen = null
            false
        }
    }

    companion object {
        private const val TAG = "LumenBackup"
        internal const val MAX_BYTES = 2 * 1024 * 1024

        /** The file as text, or null when it is larger than [MAX_BYTES]: never more than that is read into memory. */
        internal fun readCapped(input: java.io.InputStream): String? {
            val bytes = input.readNBytes(MAX_BYTES + 1)
            return if (bytes.size > MAX_BYTES) null else String(bytes, Charsets.UTF_8)
        }
    }
}
