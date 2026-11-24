package com.myprinter.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SavedPrinterEntity::class,
        ScannedDocumentEntity::class,
        PrintScanJobEntity::class,
        ShortcutEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun printerDao(): PrinterDao
    abstract fun scannedDocumentDao(): ScannedDocumentDao
    abstract fun jobDao(): JobDao
    abstract fun shortcutDao(): ShortcutDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE saved_printers SET defaultScanDpi = 150 WHERE defaultScanDpi = 300")
                db.execSQL("UPDATE shortcuts SET scanDpi = 150, enableOcr = 0 WHERE actionType IN ('BW_PDF', 'SCAN_SHARE', 'QUICK_COPY')")
                db.execSQL("UPDATE shortcuts SET scanDpi = 200, enableOcr = 0 WHERE actionType = 'ID_CARD_2SIDE'")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE saved_printers SET defaultPaperSize = 'iso_a4_210x297mm', defaultPrintQuality = 5, defaultScanDpi = 600"
                )
                db.execSQL(
                    "UPDATE shortcuts SET scanDpi = 600 WHERE actionType IN ('BW_PDF', 'SCAN_SHARE', 'ID_CARD_2SIDE', 'QUICK_COPY')"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE saved_printers ADD COLUMN ewsUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE saved_printers SET ewsUrl = 'https://' || ipAddress || '/' WHERE ipAddress != ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "myprinter_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun defaultShortcuts(): List<ShortcutEntity> = listOf(
            ShortcutEntity(
                title = "1-Tap B&W PDF",
                subtitle = "High-contrast 600 DPI B&W document scan to PDF",
                actionType = "BW_PDF",
                scanColorMode = "GRAYSCALE",
                scanDpi = 600,
                autoShare = false,
                autoPrint = false,
                enableOcr = false,
                sortOrder = 1
            ),
            ShortcutEntity(
                title = "Scan & Share",
                subtitle = "600 DPI scan to PDF and open Share sheet",
                actionType = "SCAN_SHARE",
                scanColorMode = "COLOR",
                scanDpi = 600,
                autoShare = true,
                autoPrint = false,
                enableOcr = false,
                sortOrder = 2
            ),
            ShortcutEntity(
                title = "2-Sided ID Card on 1 Page",
                subtitle = "Scan front & back of ID onto a single A4 page",
                actionType = "ID_CARD_2SIDE",
                scanColorMode = "COLOR",
                scanDpi = 600,
                autoShare = false,
                autoPrint = false,
                enableOcr = false,
                sortOrder = 3
            ),
            ShortcutEntity(
                title = "Quick Copy",
                subtitle = "Flatbed scan and immediately print 1 Best-quality A4 copy",
                actionType = "QUICK_COPY",
                scanColorMode = "COLOR",
                scanDpi = 600,
                autoShare = false,
                autoPrint = true,
                enableOcr = false,
                sortOrder = 4
            )
        )
    }
}
