package com.example.sms

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.db.AppDatabase
import com.example.data.model.DetectedTransaction
import com.example.receiver.ReminderScheduler
import com.example.receiver.SmsActionReceiver
import com.example.widget.AddExpenseWidgetProvider
import com.example.widget.GlanceBillWidgetProvider

object SmsTransactionProcessor {

    const val CHANNEL_ID = "smart_sms_transactions"
    const val CHANNEL_NAME = "Smart Transaction Alerts"

    suspend fun processIncomingSms(
        context: Context,
        sender: String,
        messageText: String,
        fastTimeoutForBackground: Boolean = false,
        skipDedup: Boolean = false
    ): DetectedTransaction? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val trimmedMessage = messageText.trim()
        if (fastTimeoutForBackground && !SmsTransactionParser.isPotentialFinancialSms(sender, trimmedMessage)) {
            return@withContext null
        }

        val db = AppDatabase.getDatabase(context)
        if (!skipDedup) {
            val dedupWindowStart = System.currentTimeMillis() - 10 * 60 * 1000L
            val existingDuplicate = try {
                db.detectedTransactionDao().findRecentDuplicate(sender, trimmedMessage, dedupWindowStart)
            } catch (_: Exception) {
                null
            }
            if (existingDuplicate != null) {
                return@withContext null
            }
        }
        val activeBills = try {
            db.billDao().getAllBillsList().filter { it.isActive }
        } catch (e: Exception) {
            emptyList()
        }
        val activeSubs = try {
            db.subscriptionDao().getAllSubscriptionsList().filter { it.isActive }
        } catch (e: Exception) {
            emptyList()
        }
        val recentBillPayments = try {
            db.billPaymentDao().getAllBillPaymentsList().takeLast(15)
        } catch (e: Exception) {
            emptyList()
        }
        val recentSubPayments = try {
            db.subscriptionPaymentDao().getAllPaymentsList().takeLast(15)
        } catch (e: Exception) {
            emptyList()
        }
        val recentExpenses = try {
            db.expenseDao().getAllExpensesList().takeLast(20)
        } catch (e: Exception) {
            emptyList()
        }

        // Call Gemini AI parser with bills, subscriptions & past payment history context
        val aiResult = GeminiSmsParser.parseWithGemini(
            context = context,
            sender = sender,
            messageText = messageText,
            activeBills = activeBills,
            activeSubs = activeSubs,
            recentBillPayments = recentBillPayments,
            recentSubPayments = recentSubPayments,
            recentExpenses = recentExpenses,
            fastTimeoutForBackground = fastTimeoutForBackground
        ) ?: return@withContext null

        val transaction = DetectedTransaction(
            rawSender = sender,
            rawMessage = trimmedMessage,
            amount = aiResult.amount,
            currency = aiResult.currency,
            merchantOrPayee = aiResult.merchantOrPayee,
            accountOrCard = aiResult.accountOrCard,
            timestamp = System.currentTimeMillis(),
            transactionType = if (aiResult.isDebit) "DEBIT" else "CREDIT",
            matchedType = aiResult.matchedType,
            matchedTargetId = aiResult.matchedTargetId,
            matchedTargetName = aiResult.matchedTargetName,
            inferredCategory = aiResult.inferredCategory.ifBlank { "Other" },
            confidence = 1.0f,
            status = "PENDING"
        )

        val insertedId = db.detectedTransactionDao().insertTransaction(transaction).toInt()
        val savedTransaction = transaction.copy(id = insertedId)

        // Post the clear, non-truncating interactive notification
        postNotification(context, savedTransaction, aiResult)

        savedTransaction
    }

    fun postNotification(
        context: Context,
        transaction: DetectedTransaction,
        aiResult: GeminiSmsResult
    ) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

        // Create Channel for Android 8.0+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Instant 1-tap alerts for incoming debit messages & bill matching"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val notificationId = 30000 + transaction.id
        val formattedAmount = "${transaction.currency}${String.format("%.2f", transaction.amount)}"

        // 1. Crystal-clear Title identifying the matched target or expense
        val title = when (transaction.matchedType) {
            "BILL" -> "💳 Bill: \"${transaction.matchedTargetName ?: transaction.merchantOrPayee}\" ($formattedAmount)"
            "SUBSCRIPTION" -> "🔁 Sub: \"${transaction.matchedTargetName ?: transaction.merchantOrPayee}\" ($formattedAmount)"
            "EXPENSE" -> "🛍️ Spent $formattedAmount at ${transaction.merchantOrPayee}"
            else -> "❓ Payment: $formattedAmount"
        }

        // 2. Unambiguous 1-line subtitle telling user WHERE this logs
        val collapsedSubtitle = when (transaction.matchedType) {
            "BILL" -> "🎯 Target: Bill ➔ \"${transaction.matchedTargetName}\""
            "SUBSCRIPTION" -> "🎯 Target: Subscription ➔ \"${transaction.matchedTargetName}\""
            "EXPENSE" -> "🎯 Target: Daily Expense (${aiResult.inferredCategory})"
            else -> "🎯 Target: Needs Review"
        }

        // 3. Clear, structured BigTextStyle showing exact destination and details
        val destinationText = when (transaction.matchedType) {
            "BILL" -> "👉 Bill: \"${transaction.matchedTargetName}\"\n✅ Will mark your upcoming bill as PAID."
            "SUBSCRIPTION" -> "👉 Subscription: \"${transaction.matchedTargetName}\"\n✅ Will renew your subscription for next cycle."
            "EXPENSE" -> "👉 Daily Expense (Category: ${aiResult.inferredCategory})\n⚠️ Not linked to any bill. Logs to your expenses."
            else -> "👉 Review Required\nTap to assign to a bill, subscription, or expense."
        }

        val expandedBody = buildString {
            appendLine("📋 LOGGING DESTINATION:")
            appendLine(destinationText)
            appendLine()
            appendLine("💰 Amount: $formattedAmount")
            appendLine("🏢 Payee: ${transaction.merchantOrPayee}")
            if (aiResult.paymentSource.isNotBlank()) {
                appendLine("💳 Source: ${aiResult.paymentSource}")
            }
            if (aiResult.explanation.isNotBlank()) {
                appendLine("💡 Insight: ${aiResult.explanation}")
            }
            appendLine()
            append("📩 SMS: \"${transaction.rawMessage}\"")
        }

        // Action 1: 1-Tap Quick Action (Mark as Paid or Log Expense)
        val confirmIntent = Intent(context, SmsActionReceiver::class.java).apply {
            action = SmsActionReceiver.ACTION_CONFIRM_TRANSACTION
            putExtra(SmsActionReceiver.EXTRA_TRANSACTION_ID, transaction.id)
            putExtra(SmsActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val confirmPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 1,
            confirmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action 2: Review & Edit (Opens MainActivity in Review mode)
        val reviewIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_REVIEW_TRANSACTION_ID, transaction.id)
        }
        val reviewPendingIntent = PendingIntent.getActivity(
            context,
            notificationId * 10 + 2,
            reviewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 4. Concise action buttons: ONLY 2 BUTTONS TO PREVENT ELLIPSIS TRUNCATION (...)
        val confirmLabel = when (transaction.matchedType) {
            "BILL" -> "✅ Pay Bill"
            "SUBSCRIPTION" -> "✅ Renew Sub"
            "EXPENSE" -> "✅ Log Expense"
            else -> "✅ Quick Save"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(collapsedSubtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(reviewPendingIntent)
            .setAutoCancel(true)
            .addAction(android.R.drawable.checkbox_on_background, confirmLabel, confirmPendingIntent)
            .addAction(android.R.drawable.ic_menu_edit, "✏️ Edit", reviewPendingIntent)

        notificationManager.notify(notificationId, builder.build())
    }

    suspend fun recordAndCommitTransaction(
        context: Context,
        transaction: DetectedTransaction
    ): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val db = AppDatabase.getDatabase(context)

        // Atomically claim persisted transactions so double-tapping notification actions cannot duplicate entries
        if (transaction.id > 0) {
            val claimed = db.detectedTransactionDao().markProcessedIfPending(transaction.id)
            if (claimed == 0) {
                return@withContext "Transaction already recorded!"
            }
        }

        val currentMonthYear = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.getDefault()).format(java.util.Date())
        val currencySymbol = transaction.currency.ifBlank { "₹" }
        val formattedAmount = "$currencySymbol${String.format(java.util.Locale.US, "%.2f", transaction.amount)}"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val feedbackMessage: String

        try {
            when (transaction.matchedType) {
                "BILL" -> {
                    val targetBill = transaction.matchedTargetId?.let { db.billDao().getBillById(it) }
                    if (targetBill != null) {
                        val updatedPaid = if (targetBill.isPaidForMonthYear(currentMonthYear)) {
                            targetBill.paidMonths
                        } else if (targetBill.paidMonths.isEmpty()) {
                            currentMonthYear
                        } else {
                            "${targetBill.paidMonths},$currentMonthYear"
                        }
                        val skippedList = targetBill.skippedMonths.split(",").toMutableList()
                        skippedList.remove(currentMonthYear)
                        val updatedSkipped = skippedList.filter { it.isNotEmpty() }.joinToString(",")

                        val updatedBill = targetBill.copy(
                            paidMonths = updatedPaid,
                            skippedMonths = updatedSkipped
                        )
                        db.billDao().updateBill(updatedBill)

                        if (targetBill.isPaidForMonthYear(currentMonthYear)) {
                            db.billPaymentDao().deletePaymentsByBillIdAndMonth(targetBill.id, currentMonthYear)
                        }
                        val payment = com.example.data.model.BillPayment(
                            billId = targetBill.id,
                            billName = targetBill.name,
                            amount = transaction.amount,
                            paymentDate = System.currentTimeMillis(),
                            monthYear = currentMonthYear,
                            category = targetBill.category
                        )
                        db.billPaymentDao().insertBillPayment(payment)

                        ReminderScheduler.cancelBillReminder(context, updatedBill)
                        ReminderScheduler.scheduleBillReminder(context, updatedBill)
                        notificationManager?.cancel(targetBill.id * 2)
                        notificationManager?.cancel(10000 + targetBill.id)
                        feedbackMessage = "Bill \"${targetBill.name}\" marked as paid ($formattedAmount)!"
                    } else {
                        val expense = com.example.data.model.Expense(
                            title = transaction.merchantOrPayee,
                            amount = transaction.amount,
                            date = System.currentTimeMillis(),
                            monthYear = currentMonthYear,
                            category = transaction.inferredCategory.ifBlank { "Bills" },
                            notes = "Logged from SMS: ${transaction.rawSender}"
                        )
                        db.expenseDao().insertExpense(expense)
                        feedbackMessage = "Expense \"${transaction.merchantOrPayee}\" ($formattedAmount) logged!"
                    }
                }

                "SUBSCRIPTION" -> {
                    val targetSub = transaction.matchedTargetId?.let { db.subscriptionDao().getSubscriptionById(it) }
                    if (targetSub != null) {
                        val nextRenewal = targetSub.getNextRenewalDate()
                        val updatedSub = targetSub.copy(renewalDate = nextRenewal)
                        db.subscriptionDao().updateSubscription(updatedSub)

                        val payment = com.example.data.model.SubscriptionPayment(
                            subscriptionId = targetSub.id,
                            subscriptionName = targetSub.name,
                            amount = transaction.amount,
                            paymentDate = System.currentTimeMillis(),
                            monthYear = currentMonthYear,
                            billingCycle = targetSub.billingCycle,
                            paymentSource = targetSub.paymentSource,
                            platform = targetSub.platform,
                            category = targetSub.category
                        )
                        db.subscriptionPaymentDao().insertPayment(payment)

                        ReminderScheduler.cancelSubscriptionReminder(context, updatedSub)
                        if (updatedSub.isActive && updatedSub.isAutoNotify) {
                            ReminderScheduler.scheduleSubscriptionReminder(context, updatedSub)
                        }
                        notificationManager?.cancel(targetSub.id * 2 + 1)
                        notificationManager?.cancel(20000 + targetSub.id)
                        feedbackMessage = "Subscription \"${targetSub.name}\" renewed ($formattedAmount)!"
                    } else {
                        val expense = com.example.data.model.Expense(
                            title = transaction.merchantOrPayee,
                            amount = transaction.amount,
                            date = System.currentTimeMillis(),
                            monthYear = currentMonthYear,
                            category = transaction.inferredCategory.ifBlank { "Entertainment" },
                            notes = "Logged from SMS: ${transaction.rawSender}"
                        )
                        db.expenseDao().insertExpense(expense)
                        feedbackMessage = "Expense \"${transaction.merchantOrPayee}\" ($formattedAmount) logged!"
                    }
                }

                else -> {
                    val expense = com.example.data.model.Expense(
                        title = transaction.merchantOrPayee,
                        amount = transaction.amount,
                        date = System.currentTimeMillis(),
                        monthYear = currentMonthYear,
                        category = transaction.inferredCategory.ifBlank { "Other" },
                        notes = "Logged from SMS: ${transaction.rawSender}"
                    )
                    db.expenseDao().insertExpense(expense)
                    feedbackMessage = "Expense \"${transaction.merchantOrPayee}\" ($formattedAmount) logged!"
                }
            }
        } catch (e: Exception) {
            if (transaction.id > 0) {
                try {
                    db.detectedTransactionDao().updateTransactionStatus(transaction.id, "PENDING")
                } catch (_: Exception) {
                }
            }
            throw e
        }

        try {
            GlanceBillWidgetProvider.triggerUpdate(context)
            AddExpenseWidgetProvider.triggerUpdate(context)
        } catch (_: Exception) {
        }

        feedbackMessage
    }
}
