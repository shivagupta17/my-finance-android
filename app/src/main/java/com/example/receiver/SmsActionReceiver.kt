package com.example.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.data.db.AppDatabase
import com.example.sms.SmsTransactionProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SmsActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_CONFIRM_TRANSACTION = "com.example.action.CONFIRM_TRANSACTION"
        const val ACTION_DISMISS_TRANSACTION = "com.example.action.DISMISS_TRANSACTION"

        const val EXTRA_TRANSACTION_ID = "extra_transaction_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val transactionId = intent.getIntExtra(EXTRA_TRANSACTION_ID, -1)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (notificationId != -1) {
            notificationManager?.cancel(notificationId)
        }

        if (transactionId == -1) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                withTimeoutOrNull(7_500L) {
                    val db = AppDatabase.getDatabase(appContext)
                    val transaction = db.detectedTransactionDao().getTransactionById(transactionId)

                    if (action == ACTION_CONFIRM_TRANSACTION && transaction != null) {
                        val feedbackMessage = SmsTransactionProcessor.recordAndCommitTransaction(
                            context = appContext,
                            transaction = transaction
                        )
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(appContext, "✅ $feedbackMessage", Toast.LENGTH_SHORT).show()
                        }
                    } else if (action == ACTION_DISMISS_TRANSACTION) {
                        db.detectedTransactionDao().updateTransactionStatus(transactionId, "DISMISSED")
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }
}
