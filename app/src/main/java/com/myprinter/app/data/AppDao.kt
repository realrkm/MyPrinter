package com.myprinter.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PrinterDao {
    @Query("SELECT * FROM saved_printers ORDER BY isDefault DESC, lastConnectedAt DESC")
    fun observeAllPrinters(): Flow<List<SavedPrinterEntity>>

    @Query("SELECT * FROM saved_printers ORDER BY isDefault DESC, lastConnectedAt DESC")
    suspend fun getAllPrinters(): List<SavedPrinterEntity>

    @Query("SELECT * FROM saved_printers WHERE id = :id LIMIT 1")
    suspend fun getPrinterById(id: Long): SavedPrinterEntity?

    @Query("SELECT * FROM saved_printers ORDER BY isDefault DESC, lastConnectedAt DESC LIMIT 1")
    suspend fun getActivePrinter(): SavedPrinterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrinter(printer: SavedPrinterEntity): Long

    @Update
    suspend fun updatePrinter(printer: SavedPrinterEntity)

    @Query("UPDATE saved_printers SET isDefault = 0")
    suspend fun clearDefaultFlags()

    @Query("UPDATE saved_printers SET isDefault = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setActivePrinter(id: Long)

    @Delete
    suspend fun deletePrinter(printer: SavedPrinterEntity)
}

@Dao
interface ScannedDocumentDao {
    @Query("SELECT * FROM scanned_documents ORDER BY createdAt DESC")
    fun observeAllDocuments(): Flow<List<ScannedDocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: ScannedDocumentEntity): Long

    @Delete
    suspend fun deleteDocument(doc: ScannedDocumentEntity)
}

@Dao
interface JobDao {
    @Query("SELECT * FROM print_scan_jobs ORDER BY createdAt DESC LIMIT 100")
    fun observeRecentJobs(): Flow<List<PrintScanJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJob(job: PrintScanJobEntity): Long

    @Update
    suspend fun updateJob(job: PrintScanJobEntity)

    @Query("DELETE FROM print_scan_jobs WHERE status != 'RUNNING'")
    suspend fun clearCompletedJobs()
}

@Dao
interface ShortcutDao {
    @Query("SELECT * FROM shortcuts ORDER BY sortOrder ASC, id ASC")
    fun observeShortcuts(): Flow<List<ShortcutEntity>>

    @Query("SELECT COUNT(*) FROM shortcuts")
    suspend fun countShortcuts(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShortcuts(items: List<ShortcutEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShortcut(item: ShortcutEntity): Long

    @Delete
    suspend fun deleteShortcut(item: ShortcutEntity)
}
