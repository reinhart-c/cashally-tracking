package com.tracking.cashally.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Wallet::class, Category::class, Tx::class,
        DepositoItem::class, DepositoEntry::class, Preset::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, AppDatabase::class.java, "cashally.db",
            ).addCallback(Seed).addMigrations(MIGRATION_1_2).build().also { instance = it }
        }

        /** Version 2 gave wallets a colour. Existing wallets each get a different one. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE wallets ADD COLUMN color INTEGER NOT NULL DEFAULT ${PALETTE[0]}")
                PALETTE.forEachIndexed { i, color ->
                    db.execSQL("UPDATE wallets SET color = $color WHERE sortIndex % ${PALETTE.size} = $i")
                }
            }
        }
    }

    /** First-run data: the wallets and categories of the Excel file this app replaces. */
    private object Seed : Callback() {
        private val wallets = listOf(
            "Blu (Tabungan)", "Debit", "Panin", "Binus Flazz Mahasiswa", "Binus Flazz Alumni",
            "Other Flazz", "OVO", "GoPay", "Dompet (cash)", "ShopeePay",
        )
        private val categories = listOf(
            "Tuition" to 0xFFC792EA, "Food" to 0xFFFFD60A, "Utility" to 0xFF29B6F6,
            "Transportation" to 0xFFFF9F43, "Entertainment" to 0xFFFF6FB5, "Gift" to 0xFF2DD4BF,
            "Medical" to 0xFF4DD0E1, "Other" to 0xFF9E9E9E,
        )

        override fun onCreate(db: SupportSQLiteDatabase) {
            wallets.forEachIndexed { i, name ->
                db.execSQL(
                    "INSERT INTO wallets (name, isAsset, initialBalance, sortIndex, color) VALUES (?, 0, 0, ?, ?)",
                    arrayOf<Any>(name, i, paletteColor(i)),
                )
            }
            categories.forEachIndexed { i, (name, color) ->
                db.execSQL(
                    "INSERT INTO categories (name, color, sortIndex) VALUES (?, ?, ?)",
                    arrayOf<Any>(name, color.toInt(), i),
                )
            }
        }
    }
}
