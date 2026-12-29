package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "detected_transactions")
data class DetectedTransaction(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val rawSender: String, // Bank / SMS sender address (e.g., "CHASE", "AMEX", "HDFCBK")
    val rawMessage: String, // Full SMS text
    val amount: Double, // Parsed amount
    val currency: String = "USD", // e.g. "$", "USD", "INR", "EUR", "GBP"
    val merchantOrPayee: String, // e.g., "PG&E" or "Trader Joe's"
    val accountOrCard: String = "", // e.g., "4128"
    val timestamp: Long = System.currentTimeMillis(),
    val transactionType: String = "DEBIT", // "DEBIT" or "CREDIT"
    val matchedType: String = "EXPENSE", // "BILL", "SUBSCRIPTION", "EXPENSE", or "UNCERTAIN"
    val matchedTargetId: Int? = null, // ID of matched Bill or Subscription, if any
    val matchedTargetName: String? = null, // Name of matched Bill or Subscription
    val inferredCategory: String = "Other", // Category inferred by Gemini AI or local parser
    val confidence: Float = 1.0f, // 0.0 to 1.0
    val status: String = "PENDING" // "PENDING", "PROCESSED", "DISMISSED"
)
