package com.example.sms

import com.example.data.model.Bill
import com.example.data.model.Subscription
import org.junit.Assert.*
import org.junit.Test

class SmsTransactionParserTest {

    @Test
    fun testParseChaseBankSms() {
        val sms = "Chase: You made a $84.50 transaction at PACIFIC GAS & ELECTRIC on card ending 4128."
        val result = SmsTransactionParser.parse("CHASE", sms)

        assertNotNull(result)
        assertEquals(84.50, result!!.amount, 0.001)
        assertEquals("$", result.currency)
        assertTrue(result.merchantOrPayee.contains("PACIFIC GAS & ELECTRIC", ignoreCase = true))
        assertEquals("4128", result.accountOrCard)
        assertEquals("Utilities", result.inferredCategory)
    }

    @Test
    fun testParseNetflixSubscriptionSms() {
        val sms = "Your Citi Card ending in 9876 was charged $14.99 at NETFLIX.COM on 10/01/2026."
        val result = SmsTransactionParser.parse("CITI", sms)

        assertNotNull(result)
        assertEquals(14.99, result!!.amount, 0.001)
        assertTrue(result.merchantOrPayee.contains("NETFLIX", ignoreCase = true))
        assertEquals("9876", result.accountOrCard)
        assertEquals("Entertainment", result.inferredCategory)
    }

    @Test
    fun testParseTraderJoesGroceriesSms() {
        val sms = "Bank of America Alert: Debit card purchase of $42.10 at TRADER JOE'S on 10/01/2026."
        val result = SmsTransactionParser.parse("BOFA", sms)

        assertNotNull(result)
        assertEquals(42.10, result!!.amount, 0.001)
        assertTrue(result.merchantOrPayee.contains("TRADER JOE", ignoreCase = true))
        assertEquals("Groceries", result.inferredCategory)
    }

    @Test
    fun testFilterOutOtpSms() {
        val otpMessage = "Your verification code is 492102. Do not share this OTP with anyone, including bank staff."
        val result = SmsTransactionParser.parse("BANK-OTP", otpMessage)

        assertNull("OTP messages must be filtered out and never parsed as a debit transaction", result)
    }

    @Test
    fun testFilterOutPromotionalSms() {
        val promoMessage = "Congratulations! You are pre-approved for a personal loan of $50,000. Apply now."
        val result = SmsTransactionParser.parse("PROMO", promoMessage)

        assertNull("Promotional alerts must be ignored", result)
    }

    @Test
    fun testMatchAgainstBillsAndSubscriptions() {
        val activeBills = listOf(
            Bill(
                id = 1,
                name = "PG&E Electric Bill",
                amount = 84.50,
                category = "Utilities",
                dueDay = 5
            )
        )
        val activeSubs = listOf(
            Subscription(
                id = 2,
                name = "Netflix",
                amount = 14.99,
                billingCycle = "Monthly",
                paymentSource = "Citi Card",
                platform = "Direct",
                category = "Entertainment",
                renewalDate = System.currentTimeMillis()
            )
        )

        // 1. Match Bill
        val parsedBillSms = SmsTransactionParser.parse("CHASE", "You spent $84.50 at PG&E on 10/01/2026")!!
        val billMatch = SmsTransactionMatcher.match(parsedBillSms, activeBills, activeSubs)
        assertEquals("BILL", billMatch.matchedType)
        assertEquals(1, billMatch.matchedTargetId)

        // 2. Match Subscription
        val parsedSubSms = SmsTransactionParser.parse("CITI", "Charged $14.99 at Netflix on card 9876")!!
        val subMatch = SmsTransactionMatcher.match(parsedSubSms, activeBills, activeSubs)
        assertEquals("SUBSCRIPTION", subMatch.matchedType)
        assertEquals(2, subMatch.matchedTargetId)

        // 3. One-Time Expense
        val parsedExpenseSms = SmsTransactionParser.parse("BOFA", "Purchase of $25.00 at Starbucks")!!
        val expenseMatch = SmsTransactionMatcher.match(parsedExpenseSms, activeBills, activeSubs)
        assertEquals("EXPENSE", expenseMatch.matchedType)
    }
}
