package com.stockregister.app

import com.stockregister.app.data.AppDatabase
import com.stockregister.app.port.*
import com.stockregister.app.qr.*
import com.stockregister.app.report.Cell
import com.stockregister.app.report.XlsxWriter
import com.stockregister.app.stock.*
import com.stockregister.app.sys.Photos
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PortTest {
    private val f = Fixture()
    private val importer = Importer(f.db, f.master, f.stock, f.clock)
    @After fun close() = f.db.close()

    private fun sheets(items: List<List<String>>, stock: List<List<String>>): ByteArray {
        val out = ByteArrayOutputStream()
        fun sheet(name: String, rows: List<List<String>>) =
            XlsxWriter.Sheet(name, rows.first(), rows.drop(1).map { r -> r.map { Cell.Text(it) as Cell } }.asSequence())
        XlsxWriter.write(out, listOf(sheet(Importer.ITEMS, items), sheet(Importer.STOCK, stock)))
        return out.toByteArray()
    }

    private val items = listOf(listOf("Code", "Name", "Unit", "Pack size"), listOf("007", "Basmati Rice", "kg", "2.5"))
    private val stockRows = listOf(
        listOf("Item code", "Quantity", "Unit", "Received date", "Location", "Batch"),
        listOf("007", "4", "Packet", "2026-12-01", "Store 01", "B1"),
        listOf("007", "0.125", "kg", "2026-12-01", "", ""),
    )

    private suspend fun planFor(bytes: ByteArray): ImportPlan {
        val read = XlsxReader.read(bytes.inputStream())
        return importer.plan(read, Importer.autoMapping(read), importer.hash(bytes))
    }

    @Test fun importKeepsZerosAndExactQuantitiesAndRepeatsSafely() = runBlocking {
        val file = sheets(items, stockRows)
        val plan = planFor(file)
        assertTrue(plan.errors.toString(), plan.canImport)
        assertTrue(importer.execute(plan))
        val item = f.db.items().byCode("007")!!
        assertEquals(f.q("10.125"), f.total(item.id))
        val again = planFor(file)
        assertFalse(again.canImport)
        assertEquals(3, again.duplicates)
        assertEquals(f.q("10.125"), f.total(item.id))
    }

    @Test fun anyBadRowBlocksTheWholeImport() = runBlocking {
        val plan = planFor(sheets(items, stockRows + listOf(listOf("nope", "1", "kg"), listOf("007", "1.5", "Packet"))))
        assertEquals(listOf(RowProblem.UNKNOWN_ITEM, RowProblem.BAD_CONVERSION), plan.errors.map { it.problem })
        assertEquals(listOf(4, 5), plan.errors.map { it.row })
        assertFalse(importer.execute(plan))
        assertEquals(0, f.db.items().all().size)
    }

    @Test fun formulasAndBrokenFilesAreRefused() {
        fun zip(vararg entries: Pair<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { z -> entries.forEach { z.putNextEntry(ZipEntry(it.first)); z.write(it.second.toByteArray()) } }
            return out.toByteArray()
        }
        fun reason(bytes: ByteArray) = try {
            XlsxReader.read(bytes.inputStream()); null
        } catch (e: BadSpreadsheet) { e.reason }
        val book = "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="Items" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        val rels = "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>"""
        val formula = "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1"><f>1+1</f><v>2</v></c></row></sheetData></worksheet>"""
        assertEquals(BadSpreadsheet.Reason.FORMULA, reason(zip(book, rels, formula)))
        assertEquals(BadSpreadsheet.Reason.MACRO, reason(zip("xl/vbaProject.bin" to "x")))
        assertEquals(BadSpreadsheet.Reason.NOT_XLSX, reason("plain text".toByteArray()))
        assertEquals(BadSpreadsheet.Reason.MALFORMED, reason(zip(book, rels, "xl/worksheets/sheet1.xml" to "<!DOCTYPE x><worksheet/>")))
    }

    @Test fun templateIsReadableAndEmpty() = runBlocking {
        val out = ByteArrayOutputStream()
        Importer.writeTemplate(out)
        File("build/reports-out").mkdirs()
        File("build/reports-out/template.xlsx").writeBytes(out.toByteArray())
        val plan = planFor(out.toByteArray())
        assertTrue(plan.errors.isEmpty())
        assertEquals(0, plan.newItems + plan.newReceipts)
    }

    // ---- Backup and restore use a real database file. ----

    private val name = "port-test.db"

    private class Live(val db: AppDatabase) {
        fun total() = runBlocking { db.stock().allBalances().sumOf { it.qtyMicro } }
    }

    private fun open() = Live(AppDatabase.build(f.context, name))

    private fun seed(live: Live, qty: String, photo: String): String = runBlocking {
        val master = com.stockregister.app.data.MasterRepository(live.db, f.clock)
        val id = (master.saveItem(com.stockregister.app.data.ItemDraft("Rice", baseUnit = "kg", photo = photo)) as com.stockregister.app.data.MasterResult.Saved).id
        StockService(live.db, f.clock).receive(UUID.randomUUID().toString(),
            ReceiveRequest(id, f.q(qty), "kg", com.stockregister.app.data.UNASSIGNED_LOCATION_ID, "2026-12-22"))
        Photos.file(f.context, photo).writeText(photo)
        id
    }

    private fun backupOf(live: Live): ByteArray = ByteArrayOutputStream().also { runBlocking { Backup(f.context, name).create(live.db, it) } }.toByteArray()

    /** Old data (5 kg) in a backup, then the live data moves on to 8 kg. */
    private fun setUpBackup(): Triple<Live, ByteArray, String> {
        val live = open()
        val item = seed(live, "5", "a-photo.jpg")
        val reference = runBlocking { Labels(live.db, f.clock).forTarget(LabelTarget.Item(item)).label.id }
        val file = backupOf(live)
        runBlocking {
            StockService(live.db, f.clock).receive(UUID.randomUUID().toString(),
                ReceiveRequest(item, f.q("3"), "kg", com.stockregister.app.data.UNASSIGNED_LOCATION_ID, "2026-12-22"))
        }
        Photos.file(f.context, "a-photo.jpg").delete()
        return Triple(live, file, reference)
    }

    @Test fun logoOfTheUsualLabelLayoutIsInTheBackup() = runBlocking {
        val live = open()
        seed(live, "5", "a-photo.jpg")
        Photos.file(f.context, "a-logo.jpg").writeText("logo")
        Photos.file(f.context, "unused.jpg").writeText("old")
        live.db.master().putSetting(com.stockregister.app.data.Setting(com.stockregister.app.data.LABEL_LAYOUT_SETTING, """{"logo":"a-logo.jpg"}"""))
        assertEquals("the item photo and the logo, not the unused file", 2, Backup(f.context, name).stage(backupOf(live).inputStream()).photos)
        live.db.close()
    }

    @Test fun restoreRoundTripKeepsStockPhotosAndOldReferences() = runBlocking {
        val (live, file, reference) = setUpBackup()
        val backup = Backup(f.context, name)
        val counts = backup.stage(file.inputStream())
        assertEquals(BackupCounts(1, 1, 1, 1), counts)
        assertEquals("staging must not touch live data", f.q("8"), live.total())
        assertTrue(backup.apply(live.db))
        val restored = open()
        assertEquals(f.q("5"), restored.total())
        assertEquals("a-photo.jpg", Photos.file(f.context, "a-photo.jpg").readText())
        assertNotNull(restored.db.labels().get(reference))
        assertEquals(0, Reconciler.mismatches(restored.db))
        restored.db.close()
    }

    @Test fun interruptedRestoreAlwaysEndsInOneCompleteState() = runBlocking {
        for (step in SwapStep.entries) {
            f.context.deleteDatabase(name)
            val (live, file, _) = setUpBackup()
            val backup = Backup(f.context, name)
            backup.stage(file.inputStream())
            assertTrue(runCatching { backup.apply(live.db, stopAt = step) }.isFailure)
            Backup(f.context, name).recover()
            val after = open()
            assertEquals(step.name, f.q("8"), after.total())
            assertEquals(0, Reconciler.mismatches(after.db))
            after.db.close()
        }
    }

    private fun rewrite(file: ByteArray, change: (String, ByteArray) -> Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            ZipInputStream(file.inputStream()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    val (n, data) = change(entry.name, input.readBytes())
                    zip.putNextEntry(ZipEntry(n)); zip.write(data)
                }
            }
        }
        return out.toByteArray()
    }

    /** A database exactly as version 1 made it, from the schema file kept in the repository, with 5 kg in stock. */
    private fun versionOne(file: File) {
        file.parentFile!!.mkdirs()
        val schema = org.json.JSONObject(File("schemas/com.stockregister.app.data.AppDatabase/1.json").readText()).getJSONObject("database")
        fun org.json.JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            schema.getJSONArray("entities").objects().forEach { e ->
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                e.optJSONArray("indices")?.objects().orEmpty().forEach { db.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", table)) }
            }
            schema.getJSONArray("setupQueries").let { q -> (0 until q.length()).forEach { db.execSQL(q.getString(it)) } }
            val place = com.stockregister.app.data.UNASSIGNED_LOCATION_ID
            db.execSQL("INSERT INTO location VALUES ('$place', 'Unassigned', '', '', '', '', '', 0)")
            db.execSQL("INSERT INTO unit VALUES ('u', 'kg', 'MASS', 1, 1), ('p', 'Packet', 'COUNT', 0, 1), ('b', 'Box', 'COUNT', 0, 1)")
            db.execSQL("INSERT INTO item VALUES ('i', 'OLD-1', 'Old rice', '', 'kg', 3, 0, 2500000, NULL, 'note', '{}', 0, 1, 1)")
            db.execSQL("INSERT INTO receipt VALUES ('r', 'i', '2026-01-01', '', '', 'B1', NULL, NULL, 5000000, 'kg', 1000000, 5000000, NULL, '{}', 1, 1)")
            db.execSQL("INSERT INTO stock_op VALUES ('o', 'RECEIVE', 1, '2026-01-01', '', '', '', NULL, NULL)")
            db.execSQL("INSERT INTO movement VALUES (1, 'm', 'o', 'i', 'r', NULL, 5000000, 5000000, 'kg', 1000000, NULL, NULL, '$place', 'AVAILABLE', NULL)")
            db.execSQL("INSERT INTO balance VALUES ('r', '$place', '', 'AVAILABLE', 'i', 5000000)")
            db.version = 1
        }
    }

    private suspend fun checkUpgraded(live: Live) {
        val item = live.db.items().byCode("OLD-1")!!
        assertEquals("Old rice", item.name); assertEquals(f.q("2.5"), item.packMicro); assertNull(item.boxMicro)
        assertEquals(f.q("5"), live.total())
        assertEquals(0, Reconciler.mismatches(live.db))
        assertEquals(AppDatabase.VERSION, live.db.openHelper.readableDatabase.version)
        val more = StockService(live.db, f.clock).receive(UUID.randomUUID().toString(),
            ReceiveRequest(item.id, f.q("1"), "kg", com.stockregister.app.data.UNASSIGNED_LOCATION_ID, "2026-12-22"))
        assertTrue(more is PostResult.Posted)
        live.db.close()
    }

    @Test fun anUpgradeFromVersionOneKeepsAllData() = runBlocking {
        versionOne(f.context.getDatabasePath(name))
        checkUpgraded(open())
    }

    @Test fun aBackupFromVersionOneCanBeRestored() = runBlocking {
        val (live, file, _) = setUpBackup()
        val old = File(f.context.cacheDir, "old.db").also { it.delete(); versionOne(it) }.readBytes()
        fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        var newer = ""
        rewrite(file) { n, d -> if (n == "stock.db") newer = sha(d); n to d }
        val oldFile = rewrite(file) { n, d ->
            when (n) {
                "stock.db" -> n to old
                "manifest.json" -> n to d.decodeToString().replace(newer, sha(old)).replace("\"schema\":${AppDatabase.VERSION}", "\"schema\":1").toByteArray()
                else -> n to d
            }
        }
        val backup = Backup(f.context, name)
        assertEquals(1, backup.stage(oldFile.inputStream()).items)
        assertTrue(backup.apply(live.db))
        checkUpgraded(open())
    }

    @Test fun importReadsTheBoxSize() = runBlocking {
        val sheets = mapOf(
            Importer.ITEMS to listOf(listOf("Name", "Unit", "Box size"), listOf("Soap", "Nos", "12")),
            Importer.STOCK to listOf(listOf("Item name", "Quantity", "Unit"), listOf("Soap", "3", "Box")),
        )
        val plan = importer.plan(sheets, Importer.autoMapping(sheets), "box")
        assertEquals(emptyList<RowError>(), plan.errors)
        assertTrue(importer.execute(plan))
        assertEquals(f.q("36"), f.total(f.db.items().byName("Soap").single().id))
        val bad = sheets + (Importer.ITEMS to listOf(listOf("Name", "Unit", "Box size"), listOf("Soap 2", "Nos", "-1")))
        assertEquals(RowProblem.BAD_NUMBER, importer.plan(bad, Importer.autoMapping(bad), "bad").errors.first().problem)
    }

    @Test fun damagedOrHostileBackupsLeaveDataAlone() = runBlocking {
        val (live, file, _) = setUpBackup()
        val backup = Backup(f.context, name)
        suspend fun reason(bytes: ByteArray) = try {
            backup.stage(bytes.inputStream()); null
        } catch (e: BadBackup) { e.reason }
        assertEquals(BadBackup.Reason.NOT_A_BACKUP, reason("junk".toByteArray()))
        assertEquals(BadBackup.Reason.DAMAGED, reason(rewrite(file) { n, d -> if (n == "stock.db") n to d.copyOf(d.size - 100) else n to d }))
        assertEquals(BadBackup.Reason.NOT_A_BACKUP, reason(rewrite(file) { n, d -> (if (n.startsWith("photos")) "../../evil" else n) to d }))
        assertEquals(BadBackup.Reason.NEWER_VERSION,
            reason(rewrite(file) { n, d -> n to if (n == "manifest.json") String(d).replace("\"schema\":${AppDatabase.VERSION}", "\"schema\":99").toByteArray() else d }))
        assertTrue(runCatching { reason(file.copyOf(file.size / 2)) }.getOrNull() != null)
        assertEquals(f.q("8"), live.total())
        live.db.close()
    }

    /** Entries that were still only in the write-ahead log when a restore was cut off come back with their database. */
    @Test fun rollbackKeepsEntriesStillInTheWriteAheadLog() = runBlocking {
        val (live, file, _) = setUpBackup()
        val path = f.context.getDatabasePath(name)
        Backup(f.context, name).stage(file.inputStream())
        val item = live.db.items().all().single().id
        StockService(live.db, f.clock).receive(UUID.randomUUID().toString(),
            ReceiveRequest(item, f.q("2"), "kg", com.stockregister.app.data.UNASSIGNED_LOCATION_ID, "2026-12-22"))
        val expected = live.total()
        val oldDb = path.readBytes()
        val oldLog = File(path.path + "-wal").readBytes()
        assertTrue(oldLog.isNotEmpty())
        assertTrue(runCatching { Backup(f.context, name).apply(live.db, stopAt = SwapStep.NEW_MOVED) }.isFailure)
        // The state left behind when the checkpoint could not finish before the files were moved.
        val rollback = File(f.context.filesDir, "restore/rollback")
        File(rollback, "stock.db").writeBytes(oldDb)
        File(rollback, "stock.db-wal").writeBytes(oldLog)
        File(rollback, "stock.db-shm").delete()
        Backup(f.context, name).recover()
        val after = open()
        assertEquals(expected, after.total())
        after.db.close()
    }

    /** Power lost again while the first interruption was being repaired. */
    @Test fun interruptedRepairIsFinishedAtTheNextStart() = runBlocking {
        val (live, file, _) = setUpBackup()
        val path = f.context.getDatabasePath(name)
        Backup(f.context, name).stage(file.inputStream())
        val expected = live.total()
        val oldDb = path.readBytes()
        val oldLog = File(path.path + "-wal").readBytes()
        assertTrue(runCatching { Backup(f.context, name).apply(live.db, stopAt = SwapStep.NEW_MOVED) }.isFailure)
        val rollback = File(f.context.filesDir, "restore/rollback")
        File(rollback, "stock.db").writeBytes(oldDb)
        File(rollback, "stock.db-wal").writeBytes(oldLog)
        assertTrue(runCatching { Backup(f.context, name).recover(stopAfterDatabase = true) }.isFailure)
        Backup(f.context, name).recover()
        val after = open()
        assertEquals(expected, after.total())
        assertEquals(0, Reconciler.mismatches(after.db))
        after.db.close()
    }

    @Test fun repeatedImportSurvivesCorrectionsRenamesAndArchiving() = runBlocking {
        val row = listOf("007", "1", "kg", "2026-12-01", "Store 01", "B1")
        val twice = sheets(items, listOf(stockRows.first(), row, row))
        assertTrue(importer.execute(planFor(twice)))
        val item = f.db.items().byCode("007")!!
        // Same rows after the batch was corrected: nothing new. A third identical row is a new delivery.
        val receipt = f.db.stock().receipts(item.id).first()
        f.master.editReceipt(receipt.id, "", "", "B1-corrected", null, null)
        assertEquals(0, planFor(twice).newReceipts)
        assertEquals(1, planFor(sheets(items, listOf(stockRows.first(), row, row, row))).newReceipts)

        val byName = sheets(listOf(listOf("Name", "Unit"), listOf("Tea", "kg")), listOf(listOf("Item name", "Quantity", "Unit"), listOf("Tea", "2", "kg")))
        val first = planFor(byName)
        assertTrue(first.errors.toString(), importer.execute(first))
        val tea = f.db.items().byName("Tea").single()
        f.master.saveItem(com.stockregister.app.data.ItemDraft("Assam Tea", code = tea.code, baseUnit = "kg"), tea.id)
        val renamed = planFor(byName)
        assertEquals(renamed.errors.toString(), 0, renamed.newItems + renamed.newReceipts + renamed.errors.size)
        f.issue(tea.id, "2", "kg")
        assertTrue(f.master.setArchived(tea.id, true))
        val archived = planFor(byName)
        assertEquals(archived.errors.toString(), 0, archived.newItems + archived.newReceipts + archived.errors.size)
    }

    @Test fun aFloodOfRowsIsRefused() {
        val rows = (1..XlsxReader.MAX_ROWS + 5).joinToString("") { "<row><c><v>1</v></c></row>" }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            listOf(
                "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="Items" sheetId="1" r:id="rId1"/></sheets></workbook>""",
                "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""",
                "xl/worksheets/sheet1.xml" to "<worksheet><sheetData>$rows</sheetData></worksheet>",
            ).forEach { z.putNextEntry(ZipEntry(it.first)); z.write(it.second.toByteArray()) }
        }
        val error = runCatching { XlsxReader.read(out.toByteArray().inputStream()) }.exceptionOrNull()
        assertEquals(BadSpreadsheet.Reason.TOO_LARGE, (error as? BadSpreadsheet)?.reason)
    }

    @Test fun hugeExponentInANumberIsRefused() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            listOf(
                "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="Items" sheetId="1" r:id="rId1"/></sheets></workbook>""",
                "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""",
                "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1"><v>1E+300000000</v></c></row></sheetData></worksheet>""",
            ).forEach { z.putNextEntry(ZipEntry(it.first)); z.write(it.second.toByteArray()) }
        }
        val error = runCatching { XlsxReader.read(out.toByteArray().inputStream()) }.exceptionOrNull()
        assertEquals(BadSpreadsheet.Reason.MALFORMED, (error as? BadSpreadsheet)?.reason)
    }
}
