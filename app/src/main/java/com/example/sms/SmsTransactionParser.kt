package com.example.sms

import java.util.regex.Pattern

data class ParsedSmsTransaction(
    val rawSender: String,
    val rawMessage: String,
    val amount: Double,
    val currency: String,
    val merchantOrPayee: String,
    val accountOrCard: String,
    val inferredCategory: String,
    val isDebit: Boolean
)

object SmsTransactionParser {

    private val OTP_PATTERNS = listOf(
        Pattern.compile("(?i)\\b(otp|one[- ]time password|verification code|security code|secret code|auth code|do not share|never share)\\b"),
        Pattern.compile("(?i)\\b(login alert|password reset|temporary password|code is \\d{4,8})\\b"),
        Pattern.compile("(?i)\\b(pre-approved|apply now|congratulations|exclusive offer|claim your)\\b")
    )

    private val DEBIT_KEYWORDS = listOf(
        "debited", "charged", "spent", "purchase", "payment", "paid",
        "authorized", "sent", "transferred", "withdrawn", "dr", "txn of", "declined"
    )

    // Supports Indian (1,50,000, 33,000, 33000, 33000.00, 33,000/-) and Western formats
    // Greedy digit matching ensures 33000 is NEVER truncated to 330
    private val DEBIT_AMOUNT_PATTERN = Pattern.compile(
        "(?i)(?:debited\\s+(?:by|for|with)?|spent|purchase\\s+of|payment\\s+of|paid|transferred|txn\\s+of)\\s*(?:INR|Rs\\.?|Rs|₹|\\$|USD|EUR|GBP)?\\s*([0-9]+(?:,[0-9]+)*(?:\\.[0-9]{1,2})?)"
    )

    private val AMOUNT_PATTERN = Pattern.compile(
        "(?i)(?:(USD|INR|EUR|GBP|CAD|AUD|SGD|AED|Rs\\.?|Rs|₹|\\$|£|€)\\s*([0-9]+(?:,[0-9]+)*(?:\\.[0-9]{1,2})?))|" +
        "(?:([0-9]+(?:,[0-9]+)*(?:\\.[0-9]{1,2})?)\\s*(USD|INR|EUR|GBP|CAD|AUD|SGD|AED|Rs\\.?|Rs|₹|\\$|£|€))"
    )

    private val MERCHANT_PATTERNS = listOf(
        // "at PACIFIC GAS & ELECTRIC" or "at TRADER JOE'S"
        Pattern.compile("(?i)(?:\\bat\\s+)([A-Za-z0-9&'.* -]{2,30})(?:\\s+(?:on|dated|ref|avl|bal|using|via|through|with|card|for|at|\\.)|$)"),
        // "towards SWIGGY" or "towards Car Cleaner" or "to NETFLIX"
        Pattern.compile("(?i)(?:\\b(?:towards|to|for|vpa|paid to)\\s+)([A-Za-z0-9&'.* -]{2,30})(?:\\s+(?:on|dated|ref|avl|bal|using|via|through|with|card|\\.|upi)|$)"),
        // "purchase of $xx at YYY"
        Pattern.compile("(?i)(?:purchase\\s+at\\s+)([A-Za-z0-9&'.* -]{2,30})"),
        // "payment to YYY"
        Pattern.compile("(?i)(?:payment\\s+to\\s+)([A-Za-z0-9&'.* -]{2,30})")
    )

    private val CARD_ACCOUNT_PATTERNS = listOf(
        Pattern.compile("(?i)(?:card|acct|a/c|account)\\s*(?:ending\\s*(?:in)?)?\\s*(?:no\\.?)?\\s*[xX*]*([0-9]{4})"),
        Pattern.compile("(?i)(?:ending\\s+in)\\s*([0-9]{4})"),
        Pattern.compile("(?i)\\b[xX*]{2,}([0-9]{4})\\b")
    )

    private val DIGIT_PATTERN = Pattern.compile("\\d")

    /**
     * Fast in-memory pre-filter (<1ms) to reject OTPs, spam, and non-financial personal SMS
     * before triggering database queries or Gemini API calls inside BroadcastReceiver.
     */
    fun isPotentialFinancialSms(sender: String, messageText: String): Boolean {
        val trimmed = messageText.trim()
        if (trimmed.length < 10) return false

        // Must contain at least one digit (an amount)
        if (!DIGIT_PATTERN.matcher(trimmed).find()) return false

        // Reject OTPs, verification codes, and promotional spam immediately
        for (pattern in OTP_PATTERNS) {
            if (pattern.matcher(trimmed).find()) {
                return false
            }
        }

        val lower = trimmed.lowercase()
        val hasDebitSignal = DEBIT_KEYWORDS.any { lower.contains(it) }
        val hasCurrencyOrAccountSignal = lower.contains("inr") ||
            lower.contains("rs") ||
            lower.contains("₹") ||
            lower.contains("$") ||
            lower.contains("usd") ||
            lower.contains("eur") ||
            lower.contains("gbp") ||
            lower.contains("upi") ||
            lower.contains("a/c") ||
            lower.contains("acct") ||
            lower.contains("card") ||
            lower.contains("bank")

        return hasDebitSignal && hasCurrencyOrAccountSignal
    }

    /**
     * Parses an incoming SMS message. Returns null if message is an OTP, spam,
     * or not a financial debit/credit transaction.
     */
    fun parse(sender: String, messageText: String): ParsedSmsTransaction? {
        val trimmed = messageText.trim()
        if (trimmed.isBlank()) return null

        // 1. Guard check: filter out OTPs & spam
        for (pattern in OTP_PATTERNS) {
            if (pattern.matcher(trimmed).find()) {
                return null
            }
        }

        // 2. Check for financial transaction signals
        val lowerText = trimmed.lowercase()
        val hasDebitKeyword = DEBIT_KEYWORDS.any { lowerText.contains(it) }
        if (!hasDebitKeyword && !lowerText.contains("card") && !lowerText.contains("a/c")) {
            return null
        }

        // 3. Extract Amount & Currency
        var parsedAmount = 0.0
        var parsedCurrency = if (lowerText.contains("inr") || lowerText.contains("rs") || lowerText.contains("₹") ||
            lowerText.contains("sbi") || lowerText.contains("hdfc") || lowerText.contains("axis") ||
            lowerText.contains("icici") || lowerText.contains("kotak") || lowerText.contains("upi")) "₹" else "$"

        // First attempt: match amount directly connected to debit action keywords
        val debitMatcher = DEBIT_AMOUNT_PATTERN.matcher(trimmed)
        if (debitMatcher.find()) {
            val rawAmt = debitMatcher.group(1)?.replace(",", "")?.removeSuffix("/-") ?: ""
            parsedAmount = rawAmt.toDoubleOrNull() ?: 0.0
        }

        // Second attempt: scan general amount pattern, excluding amounts appearing after "Avl Bal" or "Bal:"
        if (parsedAmount <= 0.0) {
            val amountMatcher = AMOUNT_PATTERN.matcher(trimmed)
            val balIdx = lowerText.indexOf("avl bal").let { if (it >= 0) it else lowerText.indexOf("bal:") }
            while (amountMatcher.find()) {
                if (balIdx > 0 && amountMatcher.start() > balIdx) {
                    continue // Skip available balance number
                }
                val curr1 = amountMatcher.group(1)
                val amt1 = amountMatcher.group(2)
                val amt2 = amountMatcher.group(3)
                val curr2 = amountMatcher.group(4)

                val rawAmt = (amt1 ?: amt2)?.replace(",", "")?.removeSuffix("/-") ?: ""
                val rawCurr = curr1 ?: curr2
                if (rawCurr != null) {
                    parsedCurrency = normalizeCurrency(rawCurr)
                }

                val cand = rawAmt.toDoubleOrNull() ?: 0.0
                if (cand > 0.0) {
                    parsedAmount = cand
                    break
                }
            }
        }

        if (parsedAmount <= 0.0) {
            return null
        }

        // 4. Extract Merchant / Payee
        var extractedMerchant = ""
        for (mPattern in MERCHANT_PATTERNS) {
            val matcher = mPattern.matcher(trimmed)
            if (matcher.find()) {
                val candidate = matcher.group(1)?.trim() ?: ""
                val cleaned = cleanMerchantName(candidate)
                if (cleaned.isNotBlank() && cleaned.length >= 2) {
                    extractedMerchant = cleaned
                    break
                }
            }
        }

        if (extractedMerchant.isBlank()) {
            // Fallback: Check sender if sender is descriptive (e.g., "NETFLIX", "AMAZON")
            // NEVER use sender as merchant if the sender is a bank name!
            val candidateSender = cleanSenderFallback(sender)
            val bankNames = listOf("bank", "axis", "hdfc", "icici", "sbi", "chase", "wells", "citi", "bofa", "pnb", "bob")
            if (!bankNames.any { candidateSender.lowercase().contains(it) }) {
                extractedMerchant = candidateSender
            }
        }

        if (extractedMerchant.isBlank()) {
            extractedMerchant = "Store / Merchant"
        }

        // 5. Extract Card / Account ending digits
        var accountOrCard = ""
        for (cPattern in CARD_ACCOUNT_PATTERNS) {
            val matcher = cPattern.matcher(trimmed)
            if (matcher.find()) {
                accountOrCard = matcher.group(1) ?: ""
                if (accountOrCard.isNotBlank()) break
            }
        }

        // 6. Infer Category
        val inferredCategory = inferCategory(extractedMerchant, trimmed)

        return ParsedSmsTransaction(
            rawSender = sender,
            rawMessage = trimmed,
            amount = parsedAmount,
            currency = parsedCurrency,
            merchantOrPayee = extractedMerchant,
            accountOrCard = accountOrCard,
            inferredCategory = inferredCategory,
            isDebit = true
        )
    }

    private fun normalizeCurrency(raw: String): String {
        val upper = raw.trim().uppercase()
        return when {
            upper.contains("INR") || upper.contains("RS") || upper.contains("₹") -> "₹"
            upper.contains("GBP") || upper.contains("£") -> "£"
            upper.contains("EUR") || upper.contains("€") -> "€"
            upper.contains("CAD") -> "CAD"
            upper.contains("AUD") -> "AUD"
            else -> "$"
        }
    }

    private fun cleanMerchantName(raw: String): String {
        var clean = raw.trim()
        val unwantedSuffixes = listOf(
            " on", " dated", " ref", " avl", " bal", " using", " via",
            " through", " card", " with", " a/c", " acct", " available", " info"
        )
        for (suffix in unwantedSuffixes) {
            val idx = clean.lowercase().indexOf(suffix)
            if (idx > 0) {
                clean = clean.substring(0, idx).trim()
            }
        }
        // Remove trailing punctuation
        clean = clean.replace(Regex("^[\\s,.:;'-]+|[\\s,.:;'-]+$"), "")
        return clean
    }

    private fun cleanSenderFallback(sender: String): String {
        val s = sender.trim().replace(Regex("[^A-Za-z0-9]"), "")
        if (s.length in 3..15 && !s.matches(Regex("^[0-9]+$"))) {
            // Remove common telecom sender prefixes like "VM-", "AD-", "BW-"
            return s.replace(Regex("^[A-Z]{2}-"), "")
        }
        return ""
    }

    fun inferCategory(merchant: String, message: String): String {
        val lower = "$merchant $message".lowercase()
        return when {
            lower.contains("trader joe") || lower.contains("whole foods") || lower.contains("walmart") ||
            lower.contains("costco") || lower.contains("safeway") || lower.contains("kroger") ||
            lower.contains("grocery") || lower.contains("supermarket") || lower.contains("market") ||
            lower.contains("tesco") || lower.contains("carrefour") || lower.contains("swiggy instamart") ||
            lower.contains("blinkit") || lower.contains("zepto") -> "Groceries"

            lower.contains("starbucks") || lower.contains("mcdonald") || lower.contains("uber eats") ||
            lower.contains("doordash") || lower.contains("grubhub") || lower.contains("restaurant") ||
            lower.contains("cafe") || lower.contains("coffee") || lower.contains("diner") ||
            lower.contains("swiggy") || lower.contains("zomato") || lower.contains("burger") ||
            lower.contains("pizza") || lower.contains("chipotle") -> "Dining"

            lower.contains("netflix") || lower.contains("spotify") || lower.contains("apple music") ||
            lower.contains("hulu") || lower.contains("disney") || lower.contains("youtube") ||
            lower.contains("cinema") || lower.contains("amc") || lower.contains("playstation") ||
            lower.contains("xbox") || lower.contains("steam") || lower.contains("prime video") -> "Entertainment"

            lower.contains("electric") || lower.contains("power") || lower.contains("water") ||
            lower.contains("gas & electric") || lower.contains("pg&e") || lower.contains("coned") ||
            lower.contains("pge") || lower.contains("utility") || lower.contains("airtel") ||
            lower.contains("comcast") || lower.contains("xfinity") || lower.contains("verizon") ||
            lower.contains("at&t") || lower.contains("broadband") || lower.contains("internet") -> "Utilities"

            lower.contains("uber") || lower.contains("lyft") || lower.contains("chevron") ||
            lower.contains("shell") || lower.contains("bp ") || lower.contains("exxon") ||
            lower.contains("fuel") || lower.contains("petrol") || lower.contains("gas station") ||
            lower.contains("train") || lower.contains("transit") || lower.contains("subway") ||
            lower.contains("metro") || lower.contains("parking") || lower.contains("toll") -> "Transport"

            lower.contains("amazon") || lower.contains("target") || lower.contains("apple store") ||
            lower.contains("best buy") || lower.contains("ebay") || lower.contains("zara") ||
            lower.contains("clothing") || lower.contains("store") -> "Shopping"

            lower.contains("pharmacy") || lower.contains("cvs") || lower.contains("walgreens") ||
            lower.contains("hospital") || lower.contains("clinic") || lower.contains("doctor") ||
            lower.contains("dentist") || lower.contains("health") || lower.contains("gym") ||
            lower.contains("fitness") -> "Health"

            else -> "Other"
        }
    }
}
