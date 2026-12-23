package com.stockregister.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.stockregister.app.R
import com.stockregister.app.core.Units
import java.util.UUID

@Database(
    version = AppDatabase.VERSION,
    exportSchema = true,
    entities = [
        Item::class, Location::class, UnitEntity::class, Receipt::class, Packet::class, StockOp::class,
        Movement::class, Balance::class, CountSession::class, CountLine::class, Label::class, Template::class,
        AuditLog::class, AlertState::class, ImportLog::class, Setting::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun master(): MasterDao
    abstract fun stock(): StockDao
    abstract fun counts(): CountDao
    abstract fun labels(): LabelDao

    companion object {
        const val VERSION = 2
        const val NAME = "stock.db"

        /** The ledger is append-only; corrections are new reversal entries. */
        val TRIGGERS = listOf("movement", "stock_op").flatMap { table ->
            listOf("UPDATE", "DELETE").map { verb ->
                "CREATE TRIGGER IF NOT EXISTS ${table}_no_${verb.lowercase()} BEFORE $verb ON $table " +
                    "BEGIN SELECT RAISE(ABORT, 'ledger is immutable'); END"
            }
        }

        private fun callback(context: Context) = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "INSERT INTO location (id, name, store, room, rack, shelf, bin, archived) VALUES (?, ?, '', '', '', '', '', 0)",
                    arrayOf(UNASSIGNED_LOCATION_ID, context.getString(R.string.unassigned)),
                )
                Units.builtins.forEach {
                    db.execSQL(
                        "INSERT INTO unit (id, code, dimension, allowsDecimal, builtIn) VALUES (?, ?, ?, ?, 1)",
                        arrayOf<Any>(UUID.nameUUIDFromBytes(it.code.toByteArray()).toString(), it.code, it.dimension.name, if (it.allowsDecimal) 1 else 0),
                    )
                }
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                TRIGGERS.forEach(db::execSQL)
            }
        }

        /** Every upgrade keeps all data. Used for the live database and for older backups alike. */
        val MIGRATIONS = arrayOf(object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE item ADD COLUMN boxMicro INTEGER")
        })

        // No destructive migration is ever configured: an upgrade without a migration must fail, not erase.
        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING).addMigrations(*MIGRATIONS).addCallback(callback(context)).build()

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).addCallback(callback(context)).build()
    }
}
