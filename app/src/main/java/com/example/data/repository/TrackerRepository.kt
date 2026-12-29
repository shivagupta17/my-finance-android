package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.db.AppDatabase
import com.example.data.db.BillDao
import com.example.data.db.SubscriptionDao
import com.example.data.db.SubscriptionPaymentDao
import com.example.data.db.BillPaymentDao
import com.example.data.db.ExpenseDao
import com.example.data.db.DetectedTransactionDao
import com.example.data.model.Bill
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionPayment
import com.example.data.model.BillPayment
import com.example.data.model.Expense
import com.example.data.model.DetectedTransaction
import kotlinx.coroutines.flow.Flow

data class BackupSnapshot(
    val bills: List<Bill>,
    val subscriptions: List<Subscription>,
    val billPayments: List<BillPayment>,
    val subscriptionPayments: List<SubscriptionPayment>,
    val expenses: List<Expense>
)

class TrackerRepository(
    private val billDao: BillDao,
    private val subscriptionDao: SubscriptionDao,
    private val subscriptionPaymentDao: SubscriptionPaymentDao,
    private val billPaymentDao: BillPaymentDao,
    private val expenseDao: ExpenseDao,
    private val detectedTransactionDao: DetectedTransactionDao,
    private val database: AppDatabase? = null
) {
    // Bills API
    val allBills: Flow<List<Bill>> = billDao.getAllBills()

    suspend fun getBillById(id: Int): Bill? = billDao.getBillById(id)

    suspend fun insertBill(bill: Bill): Long = billDao.insertBill(bill)

    suspend fun updateBill(bill: Bill) = billDao.updateBill(bill)

    suspend fun deleteBill(bill: Bill) {
        billDao.deleteBill(bill)
        // Clean up from bill payment history too
        billPaymentDao.deletePaymentsByBillId(bill.id)
    }

    // Subscriptions API
    val allSubscriptions: Flow<List<Subscription>> = subscriptionDao.getAllSubscriptions()
    val activeSubscriptions: Flow<List<Subscription>> = subscriptionDao.getActiveSubscriptions()

    suspend fun getSubscriptionById(id: Int): Subscription? = subscriptionDao.getSubscriptionById(id)

    suspend fun insertSubscription(subscription: Subscription): Long = subscriptionDao.insertSubscription(subscription)

    suspend fun updateSubscription(subscription: Subscription) = subscriptionDao.updateSubscription(subscription)

    suspend fun deleteSubscription(subscription: Subscription) {
        subscriptionDao.deleteSubscription(subscription)
        // Clean up from payment history too
        subscriptionPaymentDao.deletePaymentsBySubscriptionId(subscription.id)
    }

    // Payments API
    val allPayments: Flow<List<SubscriptionPayment>> = subscriptionPaymentDao.getAllPayments()

    suspend fun insertPayment(payment: SubscriptionPayment): Long = subscriptionPaymentDao.insertPayment(payment)

    suspend fun deletePaymentById(id: Int) = subscriptionPaymentDao.deletePaymentById(id)

    // Bill Payments API
    val allBillPayments: Flow<List<BillPayment>> = billPaymentDao.getAllBillPayments()

    suspend fun insertBillPayment(payment: BillPayment): Long = billPaymentDao.insertBillPayment(payment)

    suspend fun deleteBillPaymentById(id: Int) = billPaymentDao.deleteBillPaymentById(id)

    suspend fun deleteSubscriptionPaymentBySubIdAndMonth(subId: Int, monthYear: String) =
        subscriptionPaymentDao.deletePaymentsBySubIdAndMonth(subId, monthYear)

    suspend fun deleteBillPaymentByBillIdAndMonth(billId: Int, monthYear: String) =
        billPaymentDao.deletePaymentsByBillIdAndMonth(billId, monthYear)

    // Expenses API
    val allExpenses: Flow<List<Expense>> = expenseDao.getAllExpenses()

    fun getExpensesByMonth(monthYear: String): Flow<List<Expense>> = expenseDao.getExpensesByMonth(monthYear)

    suspend fun getExpenseById(id: Int): Expense? = expenseDao.getExpenseById(id)

    suspend fun insertExpense(expense: Expense): Long = expenseDao.insertExpense(expense)

    suspend fun updateExpense(expense: Expense) = expenseDao.updateExpense(expense)

    suspend fun deleteExpense(expense: Expense) = expenseDao.deleteExpense(expense)

    suspend fun deleteExpenseById(id: Int) = expenseDao.deleteExpenseById(id)

    // Detected Transactions API
    val pendingDetectedTransactions: Flow<List<DetectedTransaction>> = detectedTransactionDao.getPendingTransactions()
    val allDetectedTransactions: Flow<List<DetectedTransaction>> = detectedTransactionDao.getAllTransactions()

    suspend fun getDetectedTransactionById(id: Int): DetectedTransaction? = detectedTransactionDao.getTransactionById(id)
    suspend fun insertDetectedTransaction(transaction: DetectedTransaction): Long = detectedTransactionDao.insertTransaction(transaction)
    suspend fun updateDetectedTransaction(transaction: DetectedTransaction) = detectedTransactionDao.updateTransaction(transaction)
    suspend fun updateDetectedTransactionStatus(id: Int, status: String) = detectedTransactionDao.updateTransactionStatus(id, status)
    suspend fun markDetectedTransactionProcessedIfPending(id: Int): Boolean = detectedTransactionDao.markProcessedIfPending(id) > 0
    suspend fun deleteDetectedTransaction(transaction: DetectedTransaction) = detectedTransactionDao.deleteTransaction(transaction)
    suspend fun deleteDetectedTransactionById(id: Int) = detectedTransactionDao.deleteTransactionById(id)

    suspend fun getBackupSnapshot(): BackupSnapshot {
        return BackupSnapshot(
            bills = billDao.getAllBillsList(),
            subscriptions = subscriptionDao.getAllSubscriptionsList(),
            billPayments = billPaymentDao.getAllBillPaymentsList(),
            subscriptionPayments = subscriptionPaymentDao.getAllPaymentsList(),
            expenses = expenseDao.getAllExpensesList()
        )
    }

    suspend fun replaceAllDataAtomic(snapshot: BackupSnapshot) {
        val block: suspend () -> Unit = {
            clearAllData()
            if (snapshot.bills.isNotEmpty()) billDao.insertBills(snapshot.bills)
            if (snapshot.subscriptions.isNotEmpty()) subscriptionDao.insertSubscriptions(snapshot.subscriptions)
            if (snapshot.billPayments.isNotEmpty()) billPaymentDao.insertBillPayments(snapshot.billPayments)
            if (snapshot.subscriptionPayments.isNotEmpty()) subscriptionPaymentDao.insertPayments(snapshot.subscriptionPayments)
            if (snapshot.expenses.isNotEmpty()) expenseDao.insertExpenses(snapshot.expenses)
        }
        if (database != null) {
            database.withTransaction { block() }
        } else {
            block()
        }
    }

    suspend fun clearAllData() {
        billDao.deleteAllBills()
        subscriptionDao.deleteAllSubscriptions()
        subscriptionPaymentDao.deleteAllPayments()
        billPaymentDao.deleteAllBillPayments()
        expenseDao.deleteAllExpenses()
        detectedTransactionDao.deleteAllTransactions()
    }
}
