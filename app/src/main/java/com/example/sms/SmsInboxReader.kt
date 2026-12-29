package com.example.sms

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat

data class InboxSmsMessage(
    val id: String,
    val sender: String,
    val body: String,
    val dateEpoch: Long,
    val isFinancial: Boolean
)

object SmsInboxReader {
    private const val TAG = "SmsInboxReader"

    private val FINANCIAL_KEYWORDS = listOf(
        "debited", "charged", "spent", "purchase", "payment", "paid",
        "transferred", "withdrawn", "dr", "txn", "inr", "rs", "₹", "acct", "a/c", "card", "upi"
    )

    fun hasPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun readInboxMessages(context: Context, limit: Int = 150): List<InboxSmsMessage> {
        if (!hasPermission(context)) {
            Log.w(TAG, "READ_SMS permission not granted")
            return emptyList()
        }

        val messages = mutableListOf<InboxSmsMessage>()
        try {
            val uri = Uri.parse("content://sms/inbox")
            val projection = arrayOf("_id", "address", "body", "date")
            val sortOrder = "date DESC"

            context.contentResolver.query(uri, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndex("_id")
                val addressCol = cursor.getColumnIndex("address")
                val bodyCol = cursor.getColumnIndex("body")
                val dateCol = cursor.getColumnIndex("date")

                var scanned = 0
                while (cursor.moveToNext() && scanned < limit) {
                    scanned++
                    val id = if (idCol >= 0) cursor.getString(idCol) ?: "" else ""
                    val sender = if (addressCol >= 0) cursor.getString(addressCol) ?: "Unknown" else "Unknown"
                    val body = if (bodyCol >= 0) cursor.getString(bodyCol) ?: "" else ""
                    val dateEpoch = if (dateCol >= 0) cursor.getLong(dateCol) else System.currentTimeMillis()

                    if (body.isNotBlank()) {
                        val lowerBody = body.lowercase()
                        val isFinancial = FINANCIAL_KEYWORDS.any { lowerBody.contains(it) }
                        messages.add(
                            InboxSmsMessage(
                                id = id,
                                sender = sender,
                                body = body,
                                dateEpoch = dateEpoch,
                                isFinancial = isFinancial
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read SMS inbox", e)
        }
        return messages
    }
}
