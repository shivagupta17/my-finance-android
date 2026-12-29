package com.example.sms

import com.example.data.model.Bill
import com.example.data.model.Subscription
import java.util.Calendar
import kotlin.math.abs

data class TransactionMatchResult(
    val matchedType: String, // "BILL", "SUBSCRIPTION", "EXPENSE", "UNCERTAIN"
    val matchedTargetId: Int?,
    val matchedTargetName: String?,
    val confidence: Float,
    val suggestedActionLabel: String,
    val suggestedCategory: String
)

object SmsTransactionMatcher {

    fun match(
        parsed: ParsedSmsTransaction,
        activeBills: List<Bill>,
        activeSubscriptions: List<Subscription>
    ): TransactionMatchResult {
        val merchant = parsed.merchantOrPayee.trim().lowercase()
        val amount = parsed.amount
        val cal = Calendar.getInstance()
        val currentDay = cal.get(Calendar.DAY_OF_MONTH)

        // 1. Check Subscriptions first (Subscriptions often have exact recurring brand names like Netflix, Spotify, iCloud)
        var bestSubMatch: Subscription? = null
        var bestSubScore = 0.0

        for (sub in activeSubscriptions) {
            val subName = sub.name.trim().lowercase()
            var score = 0.0

            if (merchant.contains(subName) || subName.contains(merchant)) {
                score += 0.6
            } else {
                val tokenOverlap = computeTokenOverlap(merchant, subName)
                if (tokenOverlap > 0.5) {
                    score += 0.4
                }
            }

            // Amount similarity
            if (abs(sub.amount - amount) < 0.05) {
                score += 0.3
            } else if (sub.amount > 0.0 && abs(sub.amount - amount) / sub.amount < 0.15) {
                score += 0.15
            }

            // Renewal proximity (within 10 days of renewal date)
            val diffDays = abs(sub.renewalDate - System.currentTimeMillis()) / (1000L * 60 * 60 * 24)
            if (diffDays <= 7) {
                score += 0.2
            }

            if (score > bestSubScore) {
                bestSubScore = score
                bestSubMatch = sub
            }
        }

        // 2. Check Bills
        var bestBillMatch: Bill? = null
        var bestBillScore = 0.0

        val bankKeywords = listOf("axis", "hdfc", "icici", "sbi", "chase", "wells", "citi", "bank", "bofa")
        val isMerchantBankName = bankKeywords.any { merchant.contains(it) }

        for (bill in activeBills) {
            val billName = bill.name.trim().lowercase()
            val billNotes = bill.notes.trim().lowercase()
            var score = 0.0

            // Safeguard: Never match a bill like "Axis Bank Credit Card" if the merchant word is just "Axis Bank"
            val isBillCreditCardOrBank = bankKeywords.any { billName.contains(it) } && (billName.contains("card") || billName.contains("loan") || billName.contains("bill"))
            if (isMerchantBankName && isBillCreditCardOrBank) {
                // Skip naive matching to prevent mistaking payment source bank for a credit card bill!
                continue
            }

            if (merchant.contains(billName) || billName.contains(merchant)) {
                score += 0.6
            } else if (billNotes.isNotBlank() && (merchant.contains(billNotes) || billNotes.contains(merchant))) {
                score += 0.5
            } else {
                val tokenOverlap = computeTokenOverlap(merchant, billName)
                if (tokenOverlap > 0.5) {
                    score += 0.4
                }
            }

            // Category match (e.g. Utilities, Electricity)
            if (bill.category.equals(parsed.inferredCategory, ignoreCase = true)) {
                score += 0.15
            }

            // Amount match
            if (abs(bill.amount - amount) < 0.05) {
                score += 0.3
            } else if (bill.isVariable) {
                score += 0.15 // variable bill allows amount flexibility
            }

            // Due day proximity (within 7 days)
            val dayDiff = abs(bill.dueDay - currentDay)
            if (dayDiff <= 7 || dayDiff >= 24) { // handle month boundary
                score += 0.2
            }

            if (score > bestBillScore) {
                bestBillScore = score
                bestBillMatch = bill
            }
        }

        // 3. Evaluate highest match
        if (bestSubMatch != null && bestSubScore >= 0.55 && bestSubScore >= bestBillScore) {
            return TransactionMatchResult(
                matchedType = "SUBSCRIPTION",
                matchedTargetId = bestSubMatch.id,
                matchedTargetName = bestSubMatch.name,
                confidence = bestSubScore.coerceIn(0.0, 1.0).toFloat(),
                suggestedActionLabel = "Renew \"${bestSubMatch.name}\"",
                suggestedCategory = bestSubMatch.category
            )
        }

        if (bestBillMatch != null && bestBillScore >= 0.55) {
            return TransactionMatchResult(
                matchedType = "BILL",
                matchedTargetId = bestBillMatch.id,
                matchedTargetName = bestBillMatch.name,
                confidence = bestBillScore.coerceIn(0.0, 1.0).toFloat(),
                suggestedActionLabel = "Mark \"${bestBillMatch.name}\" Paid",
                suggestedCategory = bestBillMatch.category
            )
        }

        // 4. Default to One-Time Expense or Uncertain
        if (parsed.merchantOrPayee != "Store / Merchant" && parsed.amount > 0) {
            return TransactionMatchResult(
                matchedType = "EXPENSE",
                matchedTargetId = null,
                matchedTargetName = null,
                confidence = 0.85f,
                suggestedActionLabel = "Log Expense (${parsed.currency}${String.format("%.2f", parsed.amount)})",
                suggestedCategory = parsed.inferredCategory
            )
        }

        return TransactionMatchResult(
            matchedType = "UNCERTAIN",
            matchedTargetId = null,
            matchedTargetName = null,
            confidence = 0.40f,
            suggestedActionLabel = "Review & Settle",
            suggestedCategory = parsed.inferredCategory
        )
    }

    private fun computeTokenOverlap(str1: String, str2: String): Double {
        val tokens1 = str1.split("\\s+|[.&/_-]+".toRegex()).filter { it.length >= 3 }
        val tokens2 = str2.split("\\s+|[.&/_-]+".toRegex()).filter { it.length >= 3 }
        if (tokens1.isEmpty() || tokens2.isEmpty()) return 0.0

        var overlapCount = 0
        for (t1 in tokens1) {
            if (tokens2.any { it.contains(t1) || t1.contains(it) }) {
                overlapCount++
            }
        }
        return overlapCount.toDouble() / minOf(tokens1.size, tokens2.size)
    }
}
