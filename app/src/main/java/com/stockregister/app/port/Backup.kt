package com.stockregister.app.port

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.system.Os
import android.system.OsConstants
import androidx.room.Room
import androidx.room.withTransaction
import com.stockregister.app.data.LABEL_LAYOUT_SETTING
import com.stockregister.app.data.AppDatabase
import com.stockregister.app.stock.Reconciler
import com.stockregister.app.sys.Photos
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BadBackup(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NOT_A_BACKUP, DAMAGED, NEWER_VERSION, TOO_LARGE, NO_SPACE }
}

data class BackupCounts(val items: Int, val receipts: Int, val movements: Int, val photos: Int)

/** Points at which a test can stop a restore, to prove that start-up recovery works. */
enum class SwapStep { JOURNAL, OLD_MOVED, NEW_MOVED, VERIFIED }

/**
 * Backup file: a zip holding manifest.json (with a SHA-256 per file), stock.db and photos/.
 * Restore validates a staged copy first and keeps the previous data until the new data checks out.
 */
class Backup(private val context: Context, private val dbName: String = AppDatabase.NAME) {
    private val work = File(context.filesDir, "restore")
    private val staging = File(work, "staging")
    private val rollback = File(work, "rollback")
    private val journal = File(work, "journal")
    private val liveDb get() = context.getDatabasePath(dbName)

    companion object {
        private const val FORMAT = 1
        private const val MAX_ENTRIES = 100_000
        private const val MAX_MANIFEST = 20L * 1024 * 1024
        private const val SPARE_SPACE = 50L * 1024 * 1024
        private const val SPACE_STEP = 1L shl 22

        /** Set while files are being swapped; nothing else may open the database until the app restarts. */
        @Volatile var restoring = false
        private val tables = setOf(
            "item", "location", "unit", "receipt", "packet", "stock_op", "movement", "balance", "count_session",
            "count_line", "label", "template", "audit_log", "alert_state", "import_log", "setting",
            "room_master_table", "android_metadata", "sqlite_sequence",
        )
    }

    private fun write(file: File, block: (OutputStream) -> Unit) = FileOutputStream(file).use {
        block(it)
        it.fd.sync()
    }

    /** Makes renames and deletions inside [dir] survive a power cut. */
    private fun syncDir(dir: File) {
        runCatching {
            val fd = Os.open(dir.path, OsConstants.O_RDONLY, 0)
            try { Os.fsync(fd) } finally { Os.close(fd) }
        }
    }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }

    private fun sha(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest)
    }

    private suspend fun counts(db: AppDatabase, photos: Int): BackupCounts {
        fun count(table: String) = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
        return BackupCounts(count("item"), count("receipt"), count("movement"), photos)
    }

    /**
     * A consistent single-file copy: holding the write lock stops any change while the files are copied.
     * Returns the photos that this copy refers to; replaced photos are left out.
     */
    private suspend fun snapshot(db: AppDatabase, target: File): List<File> {
        val source = File(db.openHelper.writableDatabase.path!!)
        val photos = db.withTransaction {
            val named = db.items().photos().toSet()
            // Saved labels and the usual label layout may name a logo.
            val layouts = db.master().templateSpecs() + listOfNotNull(db.master().setting(LABEL_LAYOUT_SETTING))
            source.copyTo(target, overwrite = true)
            val wal = File(source.path + "-wal")
            if (wal.exists()) wal.copyTo(File(target.path + "-wal"), overwrite = true)
            Photos.dir(context).listFiles().orEmpty()
                .filter { file -> file.isFile && (file.name in named || layouts.any { file.name in it }) }.sortedBy { it.name }
        }
        SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
            copy.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            copy.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
        }
        File(target.path + "-wal").delete()
        File(target.path + "-shm").delete()
        return photos
    }

    suspend fun create(db: AppDatabase, out: OutputStream) {
        work.mkdirs()
        val copy = File(work, "snapshot.db")
        try {
            val photos = snapshot(db, copy)
            // Never write a file that this app would later refuse to restore.
            if (photos.size + 2 > MAX_ENTRIES) throw BadBackup(BadBackup.Reason.TOO_LARGE)
            val files = listOf("stock.db" to copy) + photos.map { "photos/${it.name}" to it }
            val counts = counts(db, photos.size)
            val manifest = JSONObject()
                .put("format", FORMAT).put("schema", AppDatabase.VERSION)
                .put("items", counts.items).put("receipts", counts.receipts).put("movements", counts.movements)
                .put("files", JSONObject().apply { files.forEach { put(it.first, sha(it.second)) } })
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray())
                zip.closeEntry()
                files.forEach { (name, file) ->
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } finally {
            copy.delete()
        }
    }

    private fun unpack(input: InputStream) {
        staging.deleteRecursively()
        File(staging, "photos").mkdirs()
        var total = 0L
        var entries = 0
        ZipInputStream(input).use { zip ->
            val buffer = ByteArray(65536)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw BadBackup(BadBackup.Reason.TOO_LARGE)
                // Only these exact shapes are accepted, so no entry can escape the staging folder.
                val name = entry.name
                val allowed = name == "manifest.json" || name == "stock.db" || Regex("""photos/[A-Za-z0-9-]{1,64}\.jpg""").matches(name)
                if (!allowed) throw BadBackup(BadBackup.Reason.NOT_A_BACKUP)
                write(File(staging, name)) { out ->
                    var size = 0L
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        size += n
                        if (name == "manifest.json" && size > MAX_MANIFEST) throw BadBackup(BadBackup.Reason.TOO_LARGE)
                        // Free space is the only limit on size: a backup made here must always be restorable.
                        if (total % SPACE_STEP < n && staging.usableSpace < SPARE_SPACE) throw BadBackup(BadBackup.Reason.NO_SPACE)
                        out.write(buffer, 0, n)
                    }
                }
            }
        }
    }

    /** Unpacks and fully checks a backup without touching live data. */
    suspend fun stage(input: InputStream): BackupCounts {
        work.mkdirs()
        try {
            unpack(input)
            val manifestFile = File(staging, "manifest.json")
            val dbFile = File(staging, "stock.db")
            if (!manifestFile.exists() || !dbFile.exists()) throw BadBackup(BadBackup.Reason.NOT_A_BACKUP)
            val manifest = JSONObject(manifestFile.readText())
            if (manifest.getInt("format") > FORMAT || manifest.getInt("schema") > AppDatabase.VERSION) throw BadBackup(BadBackup.Reason.NEWER_VERSION)
            val listed = manifest.getJSONObject("files")
            val present = listOf(dbFile) + File(staging, "photos").listFiles().orEmpty()
            if (listed.length() != present.size) throw BadBackup(BadBackup.Reason.DAMAGED)
            for (file in present) {
                val name = if (file == dbFile) "stock.db" else "photos/${file.name}"
                if (listed.optString(name) != sha(file)) throw BadBackup(BadBackup.Reason.DAMAGED)
            }
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
                if (raw.version > AppDatabase.VERSION) throw BadBackup(BadBackup.Reason.NEWER_VERSION)
                if (raw.version < 1) throw BadBackup(BadBackup.Reason.NOT_A_BACKUP)
                val foreign = mutableListOf<Pair<String, String>>()
                raw.rawQuery("SELECT type, name FROM sqlite_master", null).use {
                    while (it.moveToNext()) {
                        val type = it.getString(0)
                        val name = it.getString(1)
                        if (type == "trigger" || type == "view") foreign += type to name
                        else if (type == "table" && name !in tables) throw BadBackup(BadBackup.Reason.DAMAGED)
                    }
                }
                // No code from the file is kept; our own triggers are recreated when it is opened.
                foreign.forEach { (type, name) -> raw.execSQL("DROP ${type.uppercase()} IF EXISTS `${name.replace("`", "``")}`") }
            }
            return verify(dbFile, File(staging, "photos").list().orEmpty().size)
        } catch (e: BadBackup) {
            staging.deleteRecursively()
            throw e
        } catch (e: OutOfMemoryError) {
            staging.deleteRecursively()
            throw BadBackup(BadBackup.Reason.TOO_LARGE)
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw BadBackup(BadBackup.Reason.DAMAGED)
        }
    }

    /** Opens through Room (which migrates and checks the schema), then checks integrity and balances. */
    private suspend fun verify(file: File, photos: Int): BackupCounts {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            val sql = db.openHelper.writableDatabase
            val sound = sql.query("PRAGMA integrity_check").use { it.moveToFirst() && it.getString(0) == "ok" }
            val linked = sql.query("PRAGMA foreign_key_check").use { !it.moveToFirst() }
            if (!sound || !linked || Reconciler.mismatches(db) != 0) throw BadBackup(BadBackup.Reason.DAMAGED)
            val counts = counts(db, photos)
            sql.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            return counts
        } finally {
            db.close()
        }
    }

    private fun move(from: File, to: File) {
        if (!from.exists()) return
        to.parentFile?.mkdirs()
        if (to.isDirectory) to.deleteRecursively() else to.delete()
        check(from.renameTo(to)) { "Could not move ${from.name}" }
    }

    private fun sidecars(db: File) = listOf(File(db.path + "-wal"), File(db.path + "-shm"), File(db.path + "-journal"))

    /**
     * Replaces live data with the staged backup. [current] is closed; the caller must restart the app
     * afterwards whatever the result. Returns false when the old data was put back.
     */
    suspend fun apply(current: AppDatabase, stopAt: SwapStep? = null): Boolean {
        val staged = File(staging, "stock.db")
        check(staged.exists()) { "Nothing staged" }
        fun checkpoint(step: SwapStep) { if (step == stopAt) throw InterruptedException(step.name) }

        // Fold the write-ahead log into the database so one file holds everything.
        current.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        current.close()
        rollback.deleteRecursively()
        rollback.mkdirs()
        write(journal) { it.write("swap".toByteArray()) }
        listOf(staging, File(staging, "photos"), work, context.filesDir).forEach(::syncDir)
        checkpoint(SwapStep.JOURNAL)
        return try {
            // The log goes with its database: another connection may have blocked the checkpoint above.
            sidecars(liveDb).forEach { move(it, File(rollback, it.name.replaceFirst(liveDb.name, "stock.db"))) }
            move(liveDb, File(rollback, "stock.db"))
            move(Photos.dir(context), File(rollback, "photos"))
            checkpoint(SwapStep.OLD_MOVED)
            sidecars(liveDb).forEach { it.delete() }
            move(staged, liveDb)
            move(File(staging, "photos"), Photos.dir(context))
            checkpoint(SwapStep.NEW_MOVED)
            verify(liveDb, 0)
            checkpoint(SwapStep.VERIFIED)
            listOf(liveDb.parentFile!!, Photos.dir(context), context.filesDir, rollback).forEach(::syncDir)
            // Deleting the journal is the commit point. It must reach the disk before the old data goes.
            journal.delete()
            syncDir(work)
            work.deleteRecursively()
            true
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            recover()
            false
        }
    }

    /** Must run before the database is opened. An unfinished restore is undone. */
    fun recover(stopAfterDatabase: Boolean = false) {
        if (!journal.exists()) {
            work.deleteRecursively() // a staged backup that was never confirmed
            return
        }
        val oldDb = File(rollback, "stock.db")
        val oldLogs = sidecars(oldDb)
        if (oldDb.exists()) {
            // The live path now holds the new database, or nothing: drop it before its log can be mistaken for ours.
            sidecars(liveDb).forEach { it.delete() }
            liveDb.delete()
            // Database first: if this stops here, the next start finds only the logs left and brings them back too.
            move(oldDb, liveDb)
            if (stopAfterDatabase) throw InterruptedException("recover")
            oldLogs.forEach { move(it, File(it.path.replaceFirst(oldDb.path, liveDb.path))) }
        } else {
            // Stopped before the database itself moved, or after it was already put back.
            oldLogs.forEach { move(it, File(it.path.replaceFirst(oldDb.path, liveDb.path))) }
        }
        // The old photo folder was moved only after the old database, so its presence is reliable.
        val oldPhotos = File(rollback, "photos")
        if (oldPhotos.exists()) move(oldPhotos, Photos.dir(context))
        listOf(liveDb.parentFile!!, context.filesDir).forEach(::syncDir)
        journal.delete()
        syncDir(work)
        staging.deleteRecursively()
        rollback.deleteRecursively()
    }
}
