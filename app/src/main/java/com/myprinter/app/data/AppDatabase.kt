package com.myprinter.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SavedPrinterEntity::class,
        ScannedDocumentEntity::class,
        PrintScanJobEntity::class,
        ShortcutEntity::class
    ],
    version = 1,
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

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "myprinter_local.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }

        fun defaultShortcuts(): List<ShortcutEntity> = listOf(
            ShortcutEntity(
                title = "1-Tap B&W PDF",
                subtitle = "Scan crisp high-contrast B&W document to PDF",
                actionType = "BW_PDF",
                scanColorMode = "BLACK_AND_WHITE",
                scanDpi = 300,
                autoShare = false,
                autoPrint = false,
                enableOcr = true,
                sortOrder = 1
            ),
            ShortcutEntity(
                title = "Scan & Share",
                subtitle = "Scan to searchable PDF and open Share sheet",
                actionType = "SCAN_SHARE",
                scanColorMode = "COLOR",
                scanDpi = 300,
                autoShare = true,
                autoPrint = false,
                enableOcr = true,
                sortOrder = 2
            ),
            ShortcutEntity(
                title = "2-Sided ID Card on 1 Page",
                subtitle = "Scan front & back of ID onto a single A4 page",
                actionType = "ID_CARD_2SIDE",
                scanColorMode = "COLOR",
                scanDpi = 300,
                autoShare = false,
                autoPrint = false,
                enableOcr = true,
                sortOrder = 3
            ),
            ShortcutEntity(
                title = "Quick Copy",
                subtitle = "Scan page on flatbed and immediately print 1 copy",
                actionType = "QUICK_COPY",
                scanColorMode = "COLOR",
                scanDpi = 300,
                autoShare = false,
                autoPrint = true,
                enableOcr = false,
                sortOrder = 4
            )
        )
    }
}
