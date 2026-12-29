package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.sms.SmsTransactionParser
import com.example.sms.SmsTransactionProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SmsTransactionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val sharedPrefs = context.getSharedPreferences("user_profile_prefs", Context.MODE_PRIVATE)
        val isEnabled = sharedPrefs.getBoolean("sms_detection_enabled", true)
        if (!isEnabled) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val sender = messages[0].displayOriginatingAddress ?: "Bank"
        val bodyBuilder = StringBuilder()
        for (sms in messages) {
            bodyBuilder.append(sms.displayMessageBody)
        }
        val fullBody = bodyBuilder.toString()

        // Fast pre-filter (<1ms): immediately ignore OTPs, spam, and personal messages
        // so normal SMS never wakes Room or starts network calls.
        if (!SmsTransactionParser.isPotentialFinancialSms(sender, fullBody)) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                // Hard ceiling well below Android's 10-second BroadcastReceiver ANR timeout
                withTimeoutOrNull(7_500L) {
                    SmsTransactionProcessor.processIncomingSms(
                        context = appContext,
                        sender = sender,
                        messageText = fullBody,
                        fastTimeoutForBackground = true
                    )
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
