package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Strictly metadata-only processing history.
 * Never stores extracted text, PII values, URIs, file contents, or passwords.
 */
@Entity(tableName = "processing_history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val processedAtMillis: Long,
    val pageCount: Int,
    val detectedCount: Int,
    val redactedCount: Int,
    val verificationStatus: String,
    val redactedCategoriesCsv: String
)
