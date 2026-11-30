package app.wayfinder

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log

/**
 * 1.5-beta3 (the owner's pick): automatic backups. Off by default. Once a day or once a week, the same
 * file Back up now makes ([Backup.make]) is written into a folder the user picked with Android's folder picker (a
 * persisted permission; no network code: a cloud folder only if the user picks one their own sync app provides). The
 * last [KEEP] automatic files are kept, older ones removed; files the user made by hand are never touched (their names
 * differ). It runs when the screen turns off ([onScreenOff]), off the main thread: no timer, no wake-up of its own.
 */
object AutoBackup {
    private const val TAG = "ThorAutoBackup"
    /** How many automatic backups stay in the folder. */
    const val KEEP = 5
    /** The automatic files' name: "Wayfinder auto backup 2026-11-24 2215.json" (sorts by date). */
    const val PREFIX = "Wayfinder auto backup "
    private const val DAY_MS = 24L * 60 * 60 * 1000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("thor_settings", Context.MODE_PRIVATE)

    /** 0 off · 1 daily · 2 weekly. */
    fun every(ctx: Context): Int = prefs(ctx).getInt("auto_backup", 0).coerceIn(0, 2)
    fun folder(ctx: Context): Uri? = prefs(ctx).getString("auto_backup_dir", null)?.let { runCatching { Uri.parse(it) }.getOrNull() }
    fun lastAt(ctx: Context): Long = prefs(ctx).getLong("auto_backup_last", 0L)

    /** The folder's name as Android's picker shows it ("Download/Backups"), or "Pick one". */
    fun folderName(tree: Uri?): String = tree?.let { runCatching { DocumentsContract.getTreeDocumentId(it).substringAfter(':') }.getOrNull() }
        ?.ifEmpty { "Main storage" } ?: "Pick one"

    fun setEvery(ctx: Context, n: Int) { prefs(ctx).edit().putInt("auto_backup", n.coerceIn(0, 2)).apply() }

    /** The folder the picker returned: its permission kept across restarts, the previous folder's let go. */
    fun setFolder(ctx: Context, tree: Uri) {
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        folder(ctx)?.takeIf { it != tree }?.let { old -> runCatching { ctx.contentResolver.releasePersistableUriPermission(old, flags) } }
        runCatching { ctx.contentResolver.takePersistableUriPermission(tree, flags) }
        // a new folder: an old failure no longer says anything about it (D-2)
        prefs(ctx).edit().putString("auto_backup_dir", tree.toString()).remove(FAIL_KEY).apply()
    }

    // ── 1.5-beta3 (D-2, HUB-137 / HUB-140): what the last try did, said on the card ──

    /** The last automatic backup worked (or none was tried yet). */
    const val FAIL_NONE = 0
    /** The folder could not be written: gone, its permission released, or no longer writable. */
    const val FAIL_FOLDER = 1
    /** The backup is over [Backup.MAX_BYTES], so it was not made (a restore would refuse it). */
    const val FAIL_TOO_BIG = 2
    private const val FAIL_KEY = "auto_backup_fail"

    /** Why the last try failed ([FAIL_NONE] when it worked). In thor_settings, as the other auto_backup keys (a restore keeps
     *  this Thor's own: BackupRules.keptOnRestore). */
    fun failure(ctx: Context): Int = prefs(ctx).getInt(FAIL_KEY, FAIL_NONE)

    private fun record(ctx: Context, why: Int) {
        val e = prefs(ctx).edit()
        if (why == FAIL_NONE) e.remove(FAIL_KEY) else e.putInt(FAIL_KEY, why).putLong("auto_backup_fail_at", System.currentTimeMillis())
        e.apply()
        if (why != FAIL_NONE) Log.w(TAG, "auto backup failed: ${if (why == FAIL_TOO_BIG) "too big" else "folder not writable"}")
    }

    /** The card's line (pure: Beta3BugfixTest): the failure first, else when the last one was made ([when] formats it), else
     *  that none was made yet. [folder]: the folder's name ([folderName]). */
    fun statusLine(last: Long, fail: Int, folder: String, `when`: (Long) -> String): String = when (fail) {
        FAIL_FOLDER -> "Couldn't write to $folder. Pick the folder again."
        FAIL_TOO_BIG -> "Couldn't back up: the file would be over 2 MB, too big to restore."
        else -> if (last > 0) "Last backup: ${`when`(last)}" else "No backup yet. The first one is made when the screen turns off."
    }

    /** "24 Nov 2026, 22:15" in the Thor's language. */
    fun dateOf(at: Long): String =
        java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at))

    /** Due? Pure: [every] 1 = a day, 2 = a week since [last]; a clock set back counts as due. */
    fun due(every: Int, last: Long, now: Long): Boolean = when (every) {
        1 -> now - last >= DAY_MS || now < last
        2 -> now - last >= 7 * DAY_MS || now < last
        else -> false
    }

    /** Which automatic files to remove so [KEEP] stay: the oldest by name (names sort by date). Pure. */
    fun toRemove(names: List<String>, keep: Int = KEEP): List<String> =
        names.filter { it.startsWith(PREFIX) && it.endsWith(".json") }.sorted().dropLast(keep)

    fun fileName(now: Long): String =
        PREFIX + java.text.SimpleDateFormat("yyyy-MM-dd HHmm", java.util.Locale.ROOT).format(java.util.Date(now)) + ".json"

    /** The screen went off: one backup if one is due, on a thread of its own. */
    fun onScreenOff(ctx: Context) {
        val app = ctx.applicationContext
        if (!due(every(app), lastAt(app), System.currentTimeMillis()) || folder(app) == null) return
        Thread { runCatching { runNow(app) }.onFailure { Log.w(TAG, "auto backup: $it") } }.apply { isDaemon = true }.start()
    }

    /** Write one now. False: no folder, the folder is gone or no longer writable, or the backup is too big. 1.5-beta3 (D-2):
     *  a failure is recorded ([failure]) and the card says it; a success clears it. */
    fun runNow(ctx: Context): Boolean {
        val tree = folder(ctx) ?: return false
        val (_, bytes) = Backup.make(ctx) ?: return false.also { record(ctx, FAIL_TOO_BIG) }
        val now = System.currentTimeMillis()
        val cr = ctx.contentResolver
        val written = runCatching {
            val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val file = DocumentsContract.createDocument(cr, dir, "application/json", fileName(now)) ?: return@runCatching false
            cr.openOutputStream(file)?.use { it.write(bytes) } != null
        }.getOrDefault(false)
        if (!written) { record(ctx, FAIL_FOLDER); return false }
        record(ctx, FAIL_NONE)
        prefs(ctx).edit().putLong("auto_backup_last", now).apply()
        // the oldest automatic ones go (never a file the user made)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val found = HashMap<String, String>()
        cr.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> while (c.moveToNext()) found[c.getString(1) ?: continue] = c.getString(0) }
        for (n in toRemove(found.keys.toList())) found[n]?.let { id ->
            runCatching { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
        }
        Log.d(TAG, "auto backup written")
        return true
    }
}
