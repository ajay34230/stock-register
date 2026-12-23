package com.stockregister.app.data

import androidx.paging.PagingSource
import androidx.room.*
import kotlinx.coroutines.flow.Flow

private const val SUMMARY = """
SELECT i.*,
  COALESCE(SUM(b.qtyMicro), 0) AS onHandMicro,
  COALESCE(SUM(CASE WHEN b.status = 'AVAILABLE' AND (r.expiryDate IS NULL OR r.expiryDate >= :today) THEN b.qtyMicro ELSE 0 END), 0) AS availableMicro,
  COALESCE(SUM(CASE WHEN r.expiryDate < :today THEN b.qtyMicro ELSE 0 END), 0) AS expiredMicro,
  MIN(CASE WHEN r.expiryDate >= :today THEN r.expiryDate END) AS nextExpiry
FROM item i
LEFT JOIN balance b ON b.itemId = i.id
LEFT JOIN receipt r ON r.id = b.receiptId
"""

private const val STOCK = """
SELECT b.*, r.batch, r.receivedDate, r.expiryDate, r.mfgDate, r.supplier, r.reference, r.packMicro,
  r.createdAt AS receiptCreatedAt, l.name AS locationName, p.serial AS packetSerial
FROM balance b
JOIN receipt r ON r.id = b.receiptId
JOIN location l ON l.id = b.locationId
LEFT JOIN packet p ON p.id = b.packetKey
"""

private const val LEDGER = """
SELECT m.*, o.type, o.at, o.localDate, o.reference AS opReference, o.party, o.reason,
  EXISTS(SELECT 1 FROM stock_op x WHERE x.reversesOpId = o.id) AS reversed,
  i.name AS itemName, i.code AS itemCode, i.baseUnit, i.category, r.batch, f.name AS fromName, t.name AS toName, p.serial AS packetSerial
FROM movement m
JOIN stock_op o ON o.id = m.opId
JOIN item i ON i.id = m.itemId
JOIN receipt r ON r.id = m.receiptId
LEFT JOIN location f ON f.id = m.fromLocationId
LEFT JOIN location t ON t.id = m.toLocationId
LEFT JOIN packet p ON p.id = m.packetId
"""

/** filter: ALL, ARCHIVED, LOW, ZERO, EXPIRING, EXPIRED, IN_STOCK. sort: NAME, CODE, QTY, EXPIRY. */
private const val FILTERED = SUMMARY + """
WHERE i.archived = (:filter = 'ARCHIVED')
  AND (:category = '' OR i.category = :category)
  AND (:q = '' OR i.name LIKE '%' || :q || '%' ESCAPE '\' OR i.code LIKE '%' || :q || '%' ESCAPE '\'
    OR EXISTS(SELECT 1 FROM receipt s WHERE s.itemId = i.id AND (s.batch LIKE '%' || :q || '%' ESCAPE '\' OR s.supplier LIKE '%' || :q || '%' ESCAPE '\'))
    OR EXISTS(SELECT 1 FROM balance c JOIN location l ON l.id = c.locationId WHERE c.itemId = i.id AND l.name LIKE '%' || :q || '%' ESCAPE '\'))
GROUP BY i.id
HAVING :filter IN ('ALL', 'ARCHIVED')
  OR (:filter = 'LOW' AND i.minMicro > 0 AND availableMicro > 0 AND availableMicro <= i.minMicro)
  OR (:filter = 'ZERO' AND availableMicro = 0)
  OR (:filter = 'IN_STOCK' AND availableMicro > 0)
  OR (:filter = 'EXPIRING' AND nextExpiry IS NOT NULL AND nextExpiry <= :soon)
  OR (:filter = 'EXPIRED' AND expiredMicro > 0)
ORDER BY
  CASE WHEN :sort = 'CODE' THEN i.code END,
  CASE WHEN :sort = 'QTY' THEN availableMicro END,
  CASE WHEN :sort = 'EXPIRY' THEN COALESCE(nextExpiry, '9999') END,
  i.name COLLATE NOCASE, i.id
"""

@Dao
interface ItemDao {
    @Insert suspend fun insert(item: Item)
    @Update suspend fun update(item: Item)
    @Query("SELECT * FROM item WHERE id = :id") suspend fun get(id: String): Item?
    @Query("SELECT * FROM item WHERE code = :code COLLATE NOCASE") suspend fun byCode(code: String): Item?
    @Query("SELECT * FROM item WHERE name = :name COLLATE NOCASE AND archived = 0") suspend fun byName(name: String): List<Item>
    @Query("SELECT * FROM item WHERE archived = 0 AND (name LIKE '%' || :q || '%' ESCAPE '\\' OR code LIKE '%' || :q || '%' ESCAPE '\\') ORDER BY name COLLATE NOCASE LIMIT 50")
    suspend fun search(q: String): List<Item>
    @Query("SELECT * FROM item ORDER BY name COLLATE NOCASE") suspend fun all(): List<Item>
    @Query("SELECT DISTINCT category FROM item WHERE category <> '' ORDER BY category") fun categories(): Flow<List<String>>
    /** Highest automatic code number in use. */
    @Query("SELECT COALESCE(MAX(CAST(SUBSTR(code, 5) AS INTEGER)), 0) FROM item WHERE code LIKE 'INV-_%' AND SUBSTR(code, 5) NOT GLOB '*[^0-9]*' AND LENGTH(code) < 20")
    suspend fun maxAutoCode(): Long
    @Query("SELECT photo FROM item WHERE photo IS NOT NULL") suspend fun photos(): List<String>

    @Transaction @Query(FILTERED)
    fun page(today: String, soon: String, q: String, category: String, filter: String, sort: String): PagingSource<Int, ItemSummary>

    @Transaction @Query(FILTERED)
    suspend fun list(today: String, soon: String, q: String, category: String, filter: String, sort: String): List<ItemSummary>

    @Query(SUMMARY + " WHERE i.archived = 0 GROUP BY i.id") fun summaries(today: String): Flow<List<ItemSummary>>
    @Query(SUMMARY + " WHERE i.id = :id GROUP BY i.id") fun summary(id: String, today: String): Flow<ItemSummary?>
}

@Dao
interface MasterDao {
    @Insert suspend fun insertLocation(location: Location)
    @Update suspend fun updateLocation(location: Location)
    @Query("SELECT * FROM location WHERE id = :id") suspend fun location(id: String): Location?
    @Query("SELECT * FROM location WHERE name = :name COLLATE NOCASE") suspend fun locationByName(name: String): Location?
    @Query("SELECT * FROM location WHERE archived = 0 ORDER BY name COLLATE NOCASE") fun locations(): Flow<List<Location>>
    @Query("SELECT * FROM location ORDER BY name COLLATE NOCASE") suspend fun allLocations(): List<Location>

    @Insert suspend fun insertUnit(unit: UnitEntity)
    @Query("SELECT * FROM unit ORDER BY builtIn DESC, code") fun units(): Flow<List<UnitEntity>>
    @Query("SELECT * FROM unit WHERE code = :code COLLATE NOCASE") suspend fun unit(code: String): UnitEntity?

    @Query("SELECT * FROM setting") fun settings(): Flow<List<Setting>>
    @Query("SELECT value FROM setting WHERE `key` = :key") suspend fun setting(key: String): String?
    @Upsert suspend fun putSetting(setting: Setting)

    @Insert suspend fun insertAudit(entry: AuditLog)
    @Query("SELECT * FROM audit_log WHERE entityId = :entityId ORDER BY id DESC") suspend fun audit(entityId: String): List<AuditLog>

    @Upsert suspend fun putTemplate(template: Template)
    @Query("SELECT * FROM template ORDER BY name") fun templates(): Flow<List<Template>>
    @Query("SELECT specJson FROM template") suspend fun templateSpecs(): List<String>
    @Query("DELETE FROM template WHERE id = :id") suspend fun deleteTemplate(id: String)

    @Query("SELECT COUNT(*) FROM alert_state WHERE recordId = :recordId AND kind = :kind AND threshold = :threshold")
    suspend fun alertShown(recordId: String, kind: String, threshold: Int): Int
    @Upsert suspend fun putAlert(state: AlertState)
    @Query("DELETE FROM alert_state WHERE recordId = :recordId AND kind = :kind") suspend fun clearAlert(recordId: String, kind: String)

    @Query("SELECT COUNT(*) FROM import_log WHERE rowKey = :rowKey") suspend fun imported(rowKey: String): Int
    @Insert suspend fun insertImport(entry: ImportLog)
}

@Dao
interface LabelDao {
    @Insert suspend fun insert(label: Label)
    @Query("SELECT * FROM label WHERE id = :id") suspend fun get(id: String): Label?
    @Query("SELECT * FROM label WHERE targetKey = :key") suspend fun byTarget(key: String): Label?
}

@Dao
interface StockDao {
    @Insert suspend fun insertReceipt(receipt: Receipt)
    @Update suspend fun updateReceipt(receipt: Receipt)
    @Query("SELECT * FROM receipt WHERE id = :id") suspend fun receipt(id: String): Receipt?
    @Query("SELECT * FROM receipt WHERE itemId = :itemId ORDER BY receivedDate DESC, createdAt DESC") suspend fun receipts(itemId: String): List<Receipt>

    @Query("SELECT DISTINCT batch FROM receipt WHERE batch <> '' ORDER BY batch COLLATE NOCASE") suspend fun batches(): List<String>

    @Insert suspend fun insertPacket(packet: Packet)
    @Query("SELECT * FROM packet WHERE id = :id") suspend fun packet(id: String): Packet?
    @Query("SELECT * FROM packet WHERE receiptId = :receiptId ORDER BY serial") suspend fun packets(receiptId: String): List<Packet>
    /** Packets of a reversed receipt are left out, so the same IDs can be received again correctly. */
    @Query("SELECT p.* FROM packet p JOIN receipt r ON r.id = p.receiptId WHERE r.itemId = :itemId AND p.serial = :serial " +
        "AND NOT EXISTS(SELECT 1 FROM movement m JOIN stock_op o ON o.id = m.opId AND o.type = 'RECEIVE' JOIN stock_op x ON x.reversesOpId = o.id WHERE m.receiptId = p.receiptId)")
    suspend fun packetsBySerial(itemId: String, serial: String): List<Packet>

    @Insert suspend fun insertOp(op: StockOp)
    @Query("SELECT * FROM stock_op WHERE id = :id") suspend fun op(id: String): StockOp?
    @Query("SELECT * FROM stock_op WHERE reversesOpId = :id") suspend fun reversalOf(id: String): StockOp?

    @Insert suspend fun insertMovement(movement: Movement)
    @Query("SELECT * FROM movement WHERE opId = :opId ORDER BY seq") suspend fun movements(opId: String): List<Movement>
    @Query("SELECT * FROM movement WHERE id = :id") suspend fun movement(id: String): Movement?
    @Query("SELECT COALESCE(MAX(seq), 0) FROM movement") suspend fun maxSeq(): Long
    @Query("SELECT COUNT(*) FROM movement WHERE itemId = :itemId") suspend fun movementCount(itemId: String): Int
    @Query("SELECT * FROM movement WHERE seq > :seq AND (fromLocationId = :locationId OR toLocationId = :locationId)")
    suspend fun movementsSince(seq: Long, locationId: String): List<Movement>

    /** Net quantity already returned against an issue line (reversed returns cancel out). */
    @Query("SELECT COALESCE(SUM(CASE WHEN toStatus IS NOT NULL THEN qtyMicro ELSE -qtyMicro END), 0) FROM movement WHERE issueMovementId = :movementId")
    suspend fun returned(movementId: String): Long

    @Query("SELECT * FROM balance WHERE receiptId = :receiptId AND locationId = :locationId AND packetKey = :packetKey AND status = :status")
    suspend fun balance(receiptId: String, locationId: String, packetKey: String, status: StockStatus): Balance?
    @Upsert suspend fun putBalance(balance: Balance)
    @Delete suspend fun deleteBalance(balance: Balance)
    @Query("SELECT COALESCE(SUM(qtyMicro), 0) FROM balance WHERE itemId = :itemId") suspend fun onHand(itemId: String): Long
    @Query("SELECT * FROM balance") suspend fun allBalances(): List<Balance>
    @Query("""
        SELECT receiptId, locationId, packetKey, status, SUM(q) AS qtyMicro FROM (
          SELECT receiptId, toLocationId AS locationId, COALESCE(packetId, '') AS packetKey, toStatus AS status, qtyMicro AS q
            FROM movement WHERE toLocationId IS NOT NULL
          UNION ALL
          SELECT receiptId, fromLocationId, COALESCE(packetId, ''), fromStatus, -qtyMicro
            FROM movement WHERE fromLocationId IS NOT NULL
        ) GROUP BY receiptId, locationId, packetKey, status HAVING SUM(q) <> 0
    """)
    suspend fun ledgerTotals(): List<BucketTotal>

    @Query("$STOCK WHERE b.itemId = :itemId") suspend fun stock(itemId: String): List<StockRow>
    @Query("$STOCK WHERE b.itemId = :itemId ORDER BY r.expiryDate IS NULL, r.expiryDate, r.receivedDate") fun watchStock(itemId: String): Flow<List<StockRow>>
    @Query("$STOCK WHERE b.locationId = :locationId") suspend fun stockAt(locationId: String): List<StockRow>
    @Query("$STOCK ORDER BY b.itemId, r.expiryDate") suspend fun allStock(): List<StockRow>

    @Query("$LEDGER ORDER BY m.seq DESC") fun ledgerAll(): PagingSource<Int, LedgerRow>
    @Query("$LEDGER WHERE m.itemId = :itemId ORDER BY m.seq DESC") fun ledgerOfItem(itemId: String): PagingSource<Int, LedgerRow>
    @Query("$LEDGER WHERE o.localDate = :date AND o.type = :type ORDER BY m.seq DESC") fun ledgerOn(date: String, type: OpType): PagingSource<Int, LedgerRow>
    /** Newest first, below [before]. Read in parts: one large cursor re-runs the query for every window it fills.
     *  The unary + keeps SQLite walking movements by seq instead of sorting every operation for each part. */
    @Query("$LEDGER WHERE m.seq < :before AND +o.localDate BETWEEN :from AND :to AND (:itemId = '' OR m.itemId = :itemId) " +
        "AND (:category = '' OR i.category = :category) AND (:batch = '' OR r.batch = :batch) " +
        "AND (:locationId = '' OR m.fromLocationId = :locationId OR m.toLocationId = :locationId) " +
        "AND +o.type IN (:types) ORDER BY m.seq DESC LIMIT :limit")
    suspend fun ledgerPart(
        before: Long, from: String, to: String, itemId: String, category: String, batch: String, locationId: String, types: Set<OpType>, limit: Int,
    ): List<LedgerRow>
    @Query("$LEDGER WHERE m.opId = :opId ORDER BY m.seq") suspend fun ledgerForOp(opId: String): List<LedgerRow>

    /** Distinct operations today that have not been reversed. */
    @Query("SELECT COUNT(*) FROM stock_op o WHERE o.localDate = :date AND o.type = :type AND NOT EXISTS(SELECT 1 FROM stock_op x WHERE x.reversesOpId = o.id)")
    fun opsOn(date: String, type: OpType): Flow<Int>
}

@Dao
interface CountDao {
    @Insert suspend fun insert(session: CountSession)
    @Update suspend fun update(session: CountSession)
    @Query("SELECT * FROM count_session WHERE id = :id") suspend fun session(id: String): CountSession?
    @Query("SELECT * FROM count_session WHERE state = 'DRAFT' ORDER BY createdAt DESC") fun drafts(): Flow<List<CountSession>>
    @Query("SELECT * FROM count_session ORDER BY createdAt DESC") suspend fun sessions(): List<CountSession>
    @Upsert suspend fun putLine(line: CountLine)
    @Query("UPDATE count_line SET countedMicro = :countedMicro WHERE sessionId = :sessionId AND receiptId = :receiptId AND packetKey = :packetKey AND status = :status")
    suspend fun setCounted(sessionId: String, receiptId: String, packetKey: String, status: StockStatus, countedMicro: Long?)
    @Query("""
        SELECT c.*, i.name AS itemName, i.baseUnit, i.`precision`, r.batch, p.serial AS packetSerial
        FROM count_line c JOIN receipt r ON r.id = c.receiptId JOIN item i ON i.id = r.itemId LEFT JOIN packet p ON p.id = c.packetKey
        WHERE c.sessionId = :sessionId ORDER BY i.name COLLATE NOCASE, r.batch, r.receivedDate, c.receiptId, p.serial, c.status
    """)
    suspend fun rows(sessionId: String): List<CountRow>
    /** Deliveries of an item that can be added to a count: not undone, not in tracked packets and not listed yet. */
    @Query("""
        SELECT r.* FROM receipt r WHERE r.itemId = :itemId
        AND NOT EXISTS(SELECT 1 FROM packet p WHERE p.receiptId = r.id)
        AND NOT EXISTS(SELECT 1 FROM movement m JOIN stock_op o ON o.id = m.opId AND o.type = 'RECEIVE' JOIN stock_op x ON x.reversesOpId = o.id WHERE m.receiptId = r.id)
        AND NOT EXISTS(SELECT 1 FROM count_line c WHERE c.sessionId = :sessionId AND c.receiptId = r.id AND c.packetKey = '' AND c.status = 'AVAILABLE')
        ORDER BY r.receivedDate DESC, r.createdAt DESC LIMIT 50
    """)
    suspend fun addable(sessionId: String, itemId: String): List<Receipt>
    @Query("SELECT * FROM count_line WHERE sessionId = :sessionId") suspend fun lines(sessionId: String): List<CountLine>
}
