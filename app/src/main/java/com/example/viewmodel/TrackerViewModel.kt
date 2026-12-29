package com.example.viewmodel

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.model.Bill
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionPayment
import com.example.data.model.BillPayment
import com.example.data.model.Expense
import com.example.data.model.DetectedTransaction
import com.example.data.repository.BackupSnapshot
import com.example.data.repository.TrackerRepository
import com.example.receiver.ReminderScheduler
import com.example.widget.AddExpenseWidgetProvider
import com.example.widget.GlanceBillWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Custom combined item for chronological upcoming payments list
data class UpcomingPaymentItem(
    val id: Int,
    val name: String,
    val amount: Double,
    val daysRemaining: Int,
    val isOverdue: Boolean,
    val itemType: String, // "BILL" or "SUBSCRIPTION"
    val extraInfo: String, // Bill category or Subscription payment source
    val parentItem: Any, // Reference to original object
    val isSkipped: Boolean = false
)

data class MonthlyScheduleItem(
    val id: Int,
    val name: String,
    val amount: Double,
    val isPaid: Boolean,
    val dueText: String, // e.g., "Due in 3 days", "Paid on 15 May"
    val itemType: String, // "BILL" or "SUBSCRIPTION"
    val category: String,
    val extraInfo: String,
    val parentItem: Any
)

class TrackerViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: TrackerRepository
    val context = application.applicationContext

    private val _selectedMonthYear = MutableStateFlow(
        SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())
    )
    val selectedMonthYear = _selectedMonthYear.asStateFlow()

    fun getMonthYearOptions(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        val cal = Calendar.getInstance()
        cal.add(Calendar.MONTH, -24) // Allow going back up to 2 years (24 months)
        val valueSdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
        val displaySdf = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
        for (i in 0..36) { // 24 months past + current + 12 months future
            list.add(Pair(valueSdf.format(cal.time), displaySdf.format(cal.time)))
            cal.add(Calendar.MONTH, 1)
        }
        return list
    }

    fun selectMonthYear(monthYear: String) {
        _selectedMonthYear.value = monthYear
    }

    init {
        val database = AppDatabase.getDatabase(application)
        repository = TrackerRepository(
            database.billDao(),
            database.subscriptionDao(),
            database.subscriptionPaymentDao(),
            database.billPaymentDao(),
            database.expenseDao(),
            database.detectedTransactionDao(),
            database
        )

        // Automatically update home screen widgets with debouncing to prevent broadcast storms
        @OptIn(FlowPreview::class)
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                repository.allBills,
                repository.allSubscriptions,
                repository.allBillPayments,
                repository.allExpenses
            ) { _, _, _, _ -> Unit }
                .debounce(800L)
                .collect {
                    try {
                        GlanceBillWidgetProvider.triggerUpdate(application)
                        AddExpenseWidgetProvider.triggerUpdate(application)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
        }
    }

    // Raw database flows
    val bills: StateFlow<List<Bill>> = repository.allBills
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val subscriptions: StateFlow<List<Subscription>> = repository.allSubscriptions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val payments: StateFlow<List<SubscriptionPayment>> = repository.allPayments
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val billPayments: StateFlow<List<BillPayment>> = repository.allBillPayments
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val expenses: StateFlow<List<Expense>> = repository.allExpenses
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val pendingDetectedTransactions: StateFlow<List<DetectedTransaction>> = repository.pendingDetectedTransactions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val allDetectedTransactions: StateFlow<List<DetectedTransaction>> = repository.allDetectedTransactions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Combined Flow for upcoming/overdue payments in selectedMonthYear
    val upcomingPayments: StateFlow<List<UpcomingPaymentItem>> = combine(
        bills,
        subscriptions,
        payments,
        selectedMonthYear
    ) { billList, subList, paymentList, monthYear ->
        val items = mutableListOf<UpcomingPaymentItem>()

        // Map Bills (only unpaid and due in the selected month, not skipped)
        billList.forEach { bill ->
            if (bill.isDueInMonthYear(monthYear) && !bill.isPaidForMonthYear(monthYear) && !bill.isSkippedForMonthYear(monthYear)) {
                val days = bill.daysRemainingForMonthYear(monthYear)
                items.add(
                    UpcomingPaymentItem(
                        id = bill.id,
                        name = bill.name,
                        amount = bill.amount,
                        daysRemaining = days,
                        isOverdue = days < 0,
                        itemType = "BILL",
                        extraInfo = bill.category,
                        parentItem = bill,
                        isSkipped = false
                    )
                )
            }
        }

        // Pre-index paid subscription IDs for selected monthYear (avoids O(S*P) SimpleDateFormat calls)
        val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
        val paidSubIdsThisMonth = paymentList
            .filter { sdf.format(Date(it.paymentDate)) == monthYear }
            .mapTo(HashSet()) { it.subscriptionId }

        // Map Subscriptions (only those that are due/renewing in the selected month, and not yet paid for this cycle)
        subList.forEach { sub ->
            if (sub.isActive && sub.isDueInMonthYear(monthYear) && !paidSubIdsThisMonth.contains(sub.id)) {
                val days = sub.daysRemainingForMonthYear(monthYear)
                items.add(
                    UpcomingPaymentItem(
                        id = sub.id,
                        name = sub.name,
                        amount = sub.amount,
                        daysRemaining = days,
                        isOverdue = days < 0,
                        itemType = "SUBS_RENEWAL",
                        extraInfo = sub.paymentSource,
                        parentItem = sub,
                        isSkipped = false
                    )
                )
            }
        }

        // Sort: overdue first, then soonest remaining due days
        items.sortedWith(compareBy<UpcomingPaymentItem> { if (it.isOverdue) -1000 + it.daysRemaining else it.daysRemaining })
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Combined Flow for completed payments in selectedMonthYear
    val completedPayments: StateFlow<List<UpcomingPaymentItem>> = combine(
        bills,
        subscriptions,
        payments,
        billPayments,
        selectedMonthYear
    ) { billList, subList, paymentList, billPaymentList, monthYear ->
        val items = mutableListOf<UpcomingPaymentItem>()
        val billPaymentsByBillId = billPaymentList
            .filter { it.monthYear == monthYear }
            .associateBy { it.billId }

        // Map Paid and Skipped Bills
        billList.forEach { bill ->
            if (bill.isPaidForMonthYear(monthYear)) {
                val actualPayment = billPaymentsByBillId[bill.id]
                val finalAmount = actualPayment?.amount ?: bill.amount
                items.add(
                    UpcomingPaymentItem(
                        id = bill.id,
                        name = bill.name,
                        amount = finalAmount,
                        daysRemaining = 0,
                        isOverdue = false,
                        itemType = "BILL",
                        extraInfo = bill.category,
                        parentItem = bill,
                        isSkipped = false
                    )
                )
            } else if (bill.isSkippedForMonthYear(monthYear)) {
                items.add(
                    UpcomingPaymentItem(
                        id = bill.id,
                        name = bill.name,
                        amount = 0.0,
                        daysRemaining = 0,
                        isOverdue = false,
                        itemType = "BILL",
                        extraInfo = "${bill.category} (Skipped)",
                        parentItem = bill,
                        isSkipped = true
                    )
                )
            }
        }

        // Map Renewed Subscriptions using pre-indexed lookup
        val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
        val subPaymentsBySubId = paymentList
            .filter { sdf.format(Date(it.paymentDate)) == monthYear }
            .associateBy { it.subscriptionId }

        subList.forEach { sub ->
            val correspondingPayment = subPaymentsBySubId[sub.id]
            if (correspondingPayment != null) {
                items.add(
                    UpcomingPaymentItem(
                        id = sub.id,
                        name = sub.name,
                        amount = correspondingPayment.amount,
                        daysRemaining = 0,
                        isOverdue = false,
                        itemType = "SUBS_RENEWAL",
                        extraInfo = sub.paymentSource,
                        parentItem = sub,
                        isSkipped = false
                    )
                )
            }
        }

        items.sortedBy { it.name }
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Stats flows
    val monthlyBillsTotal: StateFlow<Double> = combine(
        bills,
        billPayments,
        selectedMonthYear
    ) { billList, billPaymentList, monthYear ->
        val billPaymentsByBillId = billPaymentList
            .filter { it.monthYear == monthYear }
            .associateBy { it.billId }
        billList.filter { it.isActive && (it.isDueInMonthYear(monthYear) || it.isPaidForMonthYear(monthYear)) }.sumOf { bill ->
            if (bill.isPaidForMonthYear(monthYear)) {
                billPaymentsByBillId[bill.id]?.amount ?: bill.amount
            } else if (bill.isSkippedForMonthYear(monthYear)) {
                0.0
            } else {
                bill.amount
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val monthlySubscriptionsTotal: StateFlow<Double> = combine(
        subscriptions,
        payments,
        selectedMonthYear
    ) { subList, paymentList, monthYear ->
        val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
        val paidSubIdsThisMonth = paymentList
            .filter { sdf.format(Date(it.paymentDate)) == monthYear }
            .mapTo(HashSet()) { it.subscriptionId }
        subList.filter { sub ->
            sub.isActive && (sub.isDueInMonthYear(monthYear) || paidSubIdsThisMonth.contains(sub.id))
        }.sumOf {
            when (it.billingCycle) {
                "Yearly" -> it.amount / 12.0
                "Quarterly" -> it.amount / 3.0
                else -> it.amount
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val outstandingBillsTotal: StateFlow<Double> = combine(bills, selectedMonthYear) { billList, monthYear ->
        billList.filter { it.isActive && (it.isDueInMonthYear(monthYear) || it.isPaidForMonthYear(monthYear)) && !it.isPaidForMonthYear(monthYear) && !it.isSkippedForMonthYear(monthYear) }.sumOf { it.amount }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    // Grouping stats
    val subscriptionsBySource: StateFlow<Map<String, Double>> = subscriptions.map { subList ->
        subList.filter { it.isActive }
            .groupBy { it.paymentSource.ifBlank { "Unspecified Source" } }
            .mapValues { entry ->
                entry.value.sumOf {
                    when (it.billingCycle) {
                        "Yearly" -> it.amount / 12.0
                        "Quarterly" -> it.amount / 3.0
                        else -> it.amount
                    }
                }
            }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val subscriptionsByPlatform: StateFlow<Map<String, Double>> = subscriptions.map { subList ->
        subList.filter { it.isActive }
            .groupBy { it.platform.ifBlank { "Direct" } }
            .mapValues { entry ->
                entry.value.sumOf {
                    when (it.billingCycle) {
                        "Yearly" -> it.amount / 12.0
                        "Quarterly" -> it.amount / 3.0
                        else -> it.amount
                    }
                }
            }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val billsByMockCategory: StateFlow<Map<String, Double>> = bills.map { billList ->
        billList.filter { it.isActive }
            .groupBy { it.category }
            .mapValues { entry ->
                entry.value.sumOf { it.amount }
            }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())


    // BILL EVENTS
    fun addBill(name: String, amount: Double, category: String, dueDay: Int, reminderDays: Int, notes: String, billingCycle: String = "Monthly", startMonthYear: String = "", isVariable: Boolean = false, status: String = "Active") {
        viewModelScope.launch(Dispatchers.IO) {
            val actualStart = startMonthYear.ifBlank { _selectedMonthYear.value }
            val bill = Bill(
                name = name,
                amount = amount,
                category = category,
                dueDay = dueDay,
                customReminderDaysBefore = reminderDays,
                notes = notes,
                billingCycle = billingCycle,
                startMonthYear = actualStart,
                isVariable = isVariable,
                status = status
            )
            val id = repository.insertBill(bill)
            // Schedule the alarm if active
            val createdBill = bill.copy(id = id.toInt())
            if (createdBill.isActive) {
                ReminderScheduler.scheduleBillReminder(context, createdBill)
            }
        }
    }

    fun setBillStatus(bill: Bill, newStatus: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updatedBill = bill.copy(status = newStatus)
            repository.updateBill(updatedBill)
            ReminderScheduler.cancelBillReminder(context, bill)
            if (updatedBill.isActive) {
                ReminderScheduler.scheduleBillReminder(context, updatedBill)
            }
        }
    }

    fun updateBill(bill: Bill) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateBill(bill)
            // Reschedule alarm
            ReminderScheduler.cancelBillReminder(context, bill)
            ReminderScheduler.scheduleBillReminder(context, bill)
        }
    }

    fun deleteBill(bill: Bill) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteBill(bill)
            ReminderScheduler.cancelBillReminder(context, bill)
        }
    }

    fun toggleBillPaid(bill: Bill, monthYear: String, customAmount: Double? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val isCurrentlyPaid = bill.isPaidForMonthYear(monthYear)
            
            val updatedPaidMonths = if (isCurrentlyPaid) {
                // Mark unpaid by removing current month
                val list = bill.paidMonths.split(",").toMutableList()
                list.remove(monthYear)
                list.filter { it.isNotEmpty() }.joinToString(",")
            } else {
                // Mark paid by adding current month
                if (bill.paidMonths.isEmpty()) monthYear else "${bill.paidMonths},$monthYear"
            }
            
            var updatedSkippedMonths = bill.skippedMonths
            if (!isCurrentlyPaid) {
                // Unskip if we are marking as paid
                val list = bill.skippedMonths.split(",").toMutableList()
                if (list.remove(monthYear)) {
                    updatedSkippedMonths = list.filter { it.isNotEmpty() }.joinToString(",")
                }
            }
            
            val updatedBill = bill.copy(
                paidMonths = updatedPaidMonths,
                skippedMonths = updatedSkippedMonths
            )
            repository.updateBill(updatedBill)
            
            if (isCurrentlyPaid) {
                repository.deleteBillPaymentByBillIdAndMonth(bill.id, monthYear)
            } else {
                val finalAmount = customAmount ?: bill.amount
                val payment = BillPayment(
                    billId = bill.id,
                    billName = bill.name,
                    amount = finalAmount,
                    paymentDate = System.currentTimeMillis(),
                    monthYear = monthYear,
                    category = bill.category
                )
                repository.insertBillPayment(payment)
            }
            
            // Reschedule reminders for upcoming cycle if paid
            ReminderScheduler.cancelBillReminder(context, updatedBill)
            ReminderScheduler.scheduleBillReminder(context, updatedBill)

            // Dismiss any existing notification for this bill
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            notificationManager?.cancel(bill.id * 2)
            notificationManager?.cancel(10000 + bill.id)
        }
    }

    fun markBillPaid(bill: Bill, monthYear: String, customAmount: Double? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val dbBill = repository.getBillById(bill.id) ?: bill
            val isCurrentlyPaid = dbBill.isPaidForMonthYear(monthYear)
            val finalAmount = customAmount ?: dbBill.amount

            if (!isCurrentlyPaid) {
                val updatedPaidMonths = if (dbBill.paidMonths.isEmpty()) monthYear else "${dbBill.paidMonths},$monthYear"
                val skippedList = dbBill.skippedMonths.split(",").toMutableList()
                skippedList.remove(monthYear)
                val updatedSkippedMonths = skippedList.filter { it.isNotEmpty() }.joinToString(",")

                val updatedBill = dbBill.copy(
                    paidMonths = updatedPaidMonths,
                    skippedMonths = updatedSkippedMonths
                )
                repository.updateBill(updatedBill)

                val payment = BillPayment(
                    billId = dbBill.id,
                    billName = dbBill.name,
                    amount = finalAmount,
                    paymentDate = System.currentTimeMillis(),
                    monthYear = monthYear,
                    category = dbBill.category
                )
                repository.insertBillPayment(payment)

                ReminderScheduler.cancelBillReminder(context, updatedBill)
                ReminderScheduler.scheduleBillReminder(context, updatedBill)
            } else if (customAmount != null) {
                repository.deleteBillPaymentByBillIdAndMonth(dbBill.id, monthYear)
                val payment = BillPayment(
                    billId = dbBill.id,
                    billName = dbBill.name,
                    amount = finalAmount,
                    paymentDate = System.currentTimeMillis(),
                    monthYear = monthYear,
                    category = dbBill.category
                )
                repository.insertBillPayment(payment)
            }

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.cancel(dbBill.id * 2)
            notificationManager?.cancel(10000 + dbBill.id)
        }
    }

    fun toggleBillSkipped(bill: Bill, monthYear: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val isCurrentlySkipped = bill.isSkippedForMonthYear(monthYear)
            
            val updatedSkippedMonths = if (isCurrentlySkipped) {
                val list = bill.skippedMonths.split(",").toMutableList()
                list.remove(monthYear)
                list.filter { it.isNotEmpty() }.joinToString(",")
            } else {
                if (bill.skippedMonths.isEmpty()) monthYear else "${bill.skippedMonths},$monthYear"
            }
            
            var updatedPaidMonths = bill.paidMonths
            if (!isCurrentlySkipped) {
                // Unpay if we are marking as skipped
                val list = bill.paidMonths.split(",").toMutableList()
                if (list.remove(monthYear)) {
                    updatedPaidMonths = list.filter { it.isNotEmpty() }.joinToString(",")
                    repository.deleteBillPaymentByBillIdAndMonth(bill.id, monthYear)
                }
            }
            
            val updatedBill = bill.copy(
                skippedMonths = updatedSkippedMonths,
                paidMonths = updatedPaidMonths
            )
            repository.updateBill(updatedBill)
            
            ReminderScheduler.cancelBillReminder(context, updatedBill)
            ReminderScheduler.scheduleBillReminder(context, updatedBill)
        }
    }


    // SUBSCRIPTION EVENTS
    fun addSubscription(
        name: String,
        amount: Double,
        billingCycle: String,
        source: String,
        platform: String,
        category: String,
        renewalDate: Long,
        isAutoNotify: Boolean,
        reminderDays: Int,
        notes: String,
        status: String = "Active"
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val subscription = Subscription(
                name = name,
                amount = amount,
                billingCycle = billingCycle,
                paymentSource = source,
                platform = platform,
                category = category,
                renewalDate = renewalDate,
                isAutoNotify = isAutoNotify,
                customReminderDaysBefore = reminderDays,
                notes = notes,
                status = status,
                isActive = (status == "Active")
            )
            val id = repository.insertSubscription(subscription)
            val createdSub = subscription.copy(id = id.toInt())
            if (createdSub.isActive && createdSub.isAutoNotify) {
                ReminderScheduler.scheduleSubscriptionReminder(context, createdSub)
            }
        }
    }

    fun updateSubscription(subscription: Subscription) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSubscription(subscription)
            ReminderScheduler.cancelSubscriptionReminder(context, subscription)
            if (subscription.isActive && subscription.isAutoNotify) {
                ReminderScheduler.scheduleSubscriptionReminder(context, subscription)
            }
        }
    }

    fun deleteSubscription(subscription: Subscription) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteSubscription(subscription)
            ReminderScheduler.cancelSubscriptionReminder(context, subscription)
        }
    }

    fun renewSubscription(subscription: Subscription, selectedMonthYear: String, customAmount: Double? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val dbSub = repository.getSubscriptionById(subscription.id) ?: subscription
            val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            val currentMonthYear = sdf.format(Date())
            val dueMonthYear = sdf.format(Date(dbSub.renewalDate))

            val paymentTimeMillis = if (dueMonthYear == currentMonthYear) {
                System.currentTimeMillis()
            } else {
                // If paying a past-due or different-due cycle, base the payment timestamp on the sub's renewal due date
                dbSub.renewalDate
            }
            val paymentMonthYear = sdf.format(Date(paymentTimeMillis))
            val finalAmount = customAmount ?: dbSub.amount

            val nextRenewal = dbSub.getNextRenewalDate()
            val updatedSub = dbSub.copy(renewalDate = nextRenewal)
            repository.updateSubscription(updatedSub)

            // Record this payment in the history with explicit monthYear
            val payment = SubscriptionPayment(
                subscriptionId = dbSub.id,
                subscriptionName = dbSub.name,
                amount = finalAmount,
                paymentDate = paymentTimeMillis,
                monthYear = paymentMonthYear,
                billingCycle = dbSub.billingCycle,
                paymentSource = dbSub.paymentSource,
                platform = dbSub.platform,
                category = dbSub.category
            )
            repository.insertPayment(payment)

            // Cancel old reminder, schedule for the next interval
            ReminderScheduler.cancelSubscriptionReminder(context, updatedSub)
            if (updatedSub.isActive && updatedSub.isAutoNotify) {
                ReminderScheduler.scheduleSubscriptionReminder(context, updatedSub)
            }

            // Dismiss any existing notification for this subscription
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.cancel(dbSub.id * 2 + 1)
            notificationManager?.cancel(20000 + dbSub.id)
        }
    }

    fun toggleSubscriptionActive(subscription: Subscription) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextActive = !subscription.isActive
            val nextStatus = if (nextActive) "Active" else "Paused"
            val updatedSub = subscription.copy(isActive = nextActive, status = nextStatus)
            repository.updateSubscription(updatedSub)
            
            if (updatedSub.isActive) {
                if (updatedSub.isAutoNotify) {
                    ReminderScheduler.scheduleSubscriptionReminder(context, updatedSub)
                }
            } else {
                ReminderScheduler.cancelSubscriptionReminder(context, subscription)
            }
        }
    }

    fun updateSubscriptionStatus(subscription: Subscription, status: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextActive = (status == "Active")
            val updatedSub = subscription.copy(status = status, isActive = nextActive)
            repository.updateSubscription(updatedSub)
            
            if (updatedSub.isActive) {
                if (updatedSub.isAutoNotify) {
                    ReminderScheduler.scheduleSubscriptionReminder(context, updatedSub)
                }
            } else {
                ReminderScheduler.cancelSubscriptionReminder(context, subscription)
            }
        }
    }

    fun deletePayment(payment: SubscriptionPayment) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deletePaymentById(payment.id)
            
            // Roll back subscription renewal date if applicable
            val sub = repository.getSubscriptionById(payment.subscriptionId)
            if (sub != null) {
                val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
                val paymentMonthYear = sdf.format(Date(payment.paymentDate))
                val currentRenewalCal = Calendar.getInstance().apply { timeInMillis = sub.renewalDate }
                
                // Roll back current renewal date by 1 billing cycle to check against payment month-year
                when (sub.billingCycle) {
                    "Yearly" -> currentRenewalCal.add(Calendar.YEAR, -1)
                    "Quarterly" -> currentRenewalCal.add(Calendar.MONTH, -3)
                    else -> currentRenewalCal.add(Calendar.MONTH, -1)
                }
                
                val previousRenewalMonthYear = sdf.format(Date(currentRenewalCal.timeInMillis))
                if (paymentMonthYear == previousRenewalMonthYear) {
                    val rolledBackSub = sub.copy(renewalDate = currentRenewalCal.timeInMillis)
                    repository.updateSubscription(rolledBackSub)
                    
                    // Reschedule reminders
                    ReminderScheduler.cancelSubscriptionReminder(context, rolledBackSub)
                    if (rolledBackSub.isActive && rolledBackSub.isAutoNotify) {
                        ReminderScheduler.scheduleSubscriptionReminder(context, rolledBackSub)
                    }
                }
            }
        }
    }

    fun deleteBillPayment(payment: BillPayment) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteBillPaymentById(payment.id)
            // Unmark it in parent Bill
            val bill = repository.getBillById(payment.billId)
            if (bill != null && bill.isPaidForMonthYear(payment.monthYear)) {
                val list = bill.paidMonths.split(",").toMutableList()
                list.remove(payment.monthYear)
                val updatedMonths = list.filter { it.isNotEmpty() }.joinToString(",")
                repository.updateBill(bill.copy(paidMonths = updatedMonths))
            }
        }
    }

    fun addHistoricalBillPayment(bill: Bill, monthYear: String, amount: Double, paymentDate: Long, overwrite: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val dbBill = repository.getBillById(bill.id) ?: bill
            
            if (overwrite) {
                repository.deleteBillPaymentByBillIdAndMonth(dbBill.id, monthYear)
            }

            val isCurrentlyPaid = dbBill.isPaidForMonthYear(monthYear)
            if (!isCurrentlyPaid) {
                val updatedPaidMonths = if (dbBill.paidMonths.isEmpty()) monthYear else "${dbBill.paidMonths},$monthYear"
                
                // Clear from skipped if marked paid
                val skippedList = dbBill.skippedMonths.split(",").toMutableList()
                skippedList.remove(monthYear)
                val updatedSkippedMonths = skippedList.filter { it.isNotEmpty() }.joinToString(",")

                val updatedBill = dbBill.copy(
                    paidMonths = updatedPaidMonths,
                    skippedMonths = updatedSkippedMonths
                )
                repository.updateBill(updatedBill)
                ReminderScheduler.cancelBillReminder(context, updatedBill)
                ReminderScheduler.scheduleBillReminder(context, updatedBill)
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                notificationManager?.cancel(dbBill.id * 2)
                notificationManager?.cancel(10000 + dbBill.id)
            }
            val payment = BillPayment(
                billId = dbBill.id,
                billName = dbBill.name,
                amount = amount,
                paymentDate = paymentDate,
                monthYear = monthYear,
                category = dbBill.category
            )
            repository.insertBillPayment(payment)
        }
    }

    fun addHistoricalSubscriptionPayment(subscription: Subscription, monthYear: String, amount: Double, paymentDate: Long, overwrite: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val dbSub = repository.getSubscriptionById(subscription.id) ?: subscription
            
            if (overwrite) {
                repository.deleteSubscriptionPaymentBySubIdAndMonth(dbSub.id, monthYear)
            }

            // Dismiss any existing notification for this subscription
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.cancel(dbSub.id * 2 + 1)
            notificationManager?.cancel(20000 + dbSub.id)

            // If historical payment date corresponds to current renewal month-year or later, advance the due cycle
            var currentRenewal = dbSub.renewalDate
            val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            
            val paymentMonthYear = monthYear
            val currentDueMonthYear = sdf.format(Date(currentRenewal))
            
            if (paymentDate >= currentRenewal || paymentMonthYear >= currentDueMonthYear) {
                val nextRenewal = dbSub.getNextRenewalDate()
                val updatedSub = dbSub.copy(renewalDate = nextRenewal)
                repository.updateSubscription(updatedSub)
                
                // Reschedule reminders
                ReminderScheduler.cancelSubscriptionReminder(context, updatedSub)
                if (updatedSub.isActive && updatedSub.isAutoNotify) {
                    ReminderScheduler.scheduleSubscriptionReminder(context, updatedSub)
                }
            }
            
            val payment = SubscriptionPayment(
                subscriptionId = dbSub.id,
                subscriptionName = dbSub.name,
                amount = amount,
                paymentDate = paymentDate,
                monthYear = monthYear,
                billingCycle = dbSub.billingCycle,
                paymentSource = dbSub.paymentSource,
                platform = dbSub.platform,
                category = dbSub.category
            )
            repository.insertPayment(payment)
        }
    }

    // Expense CRUD APIs
    fun addExpense(
        title: String,
        amount: Double,
        date: Long,
        category: String,
        notes: String = ""
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val sdfMY = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            val monthYear = sdfMY.format(Date(date))
            val expense = Expense(
                title = title.trim(),
                amount = amount,
                date = date,
                monthYear = monthYear,
                category = category.trim(),
                notes = notes.trim()
            )
            repository.insertExpense(expense)
            AddExpenseWidgetProvider.triggerUpdate(context)
            GlanceBillWidgetProvider.triggerUpdate(context)
        }
    }

    fun updateExpense(expense: Expense) {
        viewModelScope.launch(Dispatchers.IO) {
            val sdfMY = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            val updated = expense.copy(
                title = expense.title.trim(),
                monthYear = sdfMY.format(Date(expense.date)),
                category = expense.category.trim(),
                notes = expense.notes.trim()
            )
            repository.updateExpense(updated)
            AddExpenseWidgetProvider.triggerUpdate(context)
            GlanceBillWidgetProvider.triggerUpdate(context)
        }
    }

    fun deleteExpense(expense: Expense) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteExpense(expense)
            AddExpenseWidgetProvider.triggerUpdate(context)
            GlanceBillWidgetProvider.triggerUpdate(context)
        }
    }

    suspend fun exportDataToJson(): String = withContext(Dispatchers.IO) {
        val snapshot = repository.getBackupSnapshot()
        val backupObj = JSONObject()
        backupObj.put("version", 2)

        // Bills
        val billsArray = JSONArray()
        snapshot.bills.forEach { bill ->
            val obj = JSONObject().apply {
                put("id", bill.id)
                put("name", bill.name)
                put("amount", bill.amount)
                put("category", bill.category)
                put("dueDay", bill.dueDay)
                put("customReminderDaysBefore", bill.customReminderDaysBefore)
                put("paidMonths", bill.paidMonths)
                put("skippedMonths", bill.skippedMonths)
                put("notes", bill.notes)
                put("billingCycle", bill.billingCycle)
                put("startMonthYear", bill.startMonthYear)
                put("isVariable", bill.isVariable)
                put("status", bill.status)
            }
            billsArray.put(obj)
        }
        backupObj.put("bills", billsArray)

        // Subscriptions
        val subsArray = JSONArray()
        snapshot.subscriptions.forEach { sub ->
            val obj = JSONObject().apply {
                put("id", sub.id)
                put("name", sub.name)
                put("amount", sub.amount)
                put("billingCycle", sub.billingCycle)
                put("paymentSource", sub.paymentSource)
                put("platform", sub.platform)
                put("category", sub.category)
                put("renewalDate", sub.renewalDate)
                put("isAutoNotify", sub.isAutoNotify)
                put("customReminderDaysBefore", sub.customReminderDaysBefore)
                put("isActive", sub.isActive)
                put("notes", sub.notes)
                put("status", sub.status)
            }
            subsArray.put(obj)
        }
        backupObj.put("subscriptions", subsArray)

        // Bill Payments
        val billPaymentsArray = JSONArray()
        snapshot.billPayments.forEach { bp ->
            val obj = JSONObject().apply {
                put("id", bp.id)
                put("billId", bp.billId)
                put("billName", bp.billName)
                put("amount", bp.amount)
                put("paymentDate", bp.paymentDate)
                put("monthYear", bp.monthYear)
                put("category", bp.category)
            }
            billPaymentsArray.put(obj)
        }
        backupObj.put("billPayments", billPaymentsArray)

        // Subscription Payments
        val subPaymentsArray = JSONArray()
        snapshot.subscriptionPayments.forEach { sp ->
            val obj = JSONObject().apply {
                put("id", sp.id)
                put("subscriptionId", sp.subscriptionId)
                put("subscriptionName", sp.subscriptionName)
                put("amount", sp.amount)
                put("paymentDate", sp.paymentDate)
                put("monthYear", sp.monthYear)
                put("billingCycle", sp.billingCycle)
                put("paymentSource", sp.paymentSource)
                put("platform", sp.platform)
                put("category", sp.category)
            }
            subPaymentsArray.put(obj)
        }
        backupObj.put("subscriptionPayments", subPaymentsArray)

        // Expenses
        val expensesArray = JSONArray()
        snapshot.expenses.forEach { exp ->
            val obj = JSONObject().apply {
                put("id", exp.id)
                put("title", exp.title)
                put("amount", exp.amount)
                put("date", exp.date)
                put("monthYear", exp.monthYear)
                put("category", exp.category)
                put("notes", exp.notes)
            }
            expensesArray.put(obj)
        }
        backupObj.put("expenses", expensesArray)

        backupObj.toString(4)
    }

    fun importDataFromJson(jsonString: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val backupObj = JSONObject(jsonString)
                if (!backupObj.has("version")) {
                    withContext(Dispatchers.Main) {
                        onError("Invalid backup file: Missing version indicator.")
                    }
                    return@launch
                }

                val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
                val defaultMonthYear = sdf.format(Date())

                // 1. Parse and validate all records in memory BEFORE modifying existing database state
                val parsedBills = mutableListOf<Bill>()
                val billsArray = backupObj.optJSONArray("bills")
                if (billsArray != null) {
                    for (i in 0 until billsArray.length()) {
                        val obj = billsArray.getJSONObject(i)
                        parsedBills.add(
                            Bill(
                                id = obj.getInt("id"),
                                name = obj.getString("name"),
                                amount = obj.getDouble("amount"),
                                category = obj.getString("category"),
                                dueDay = obj.getInt("dueDay"),
                                customReminderDaysBefore = obj.optInt("customReminderDaysBefore", 1),
                                paidMonths = obj.optString("paidMonths", ""),
                                skippedMonths = obj.optString("skippedMonths", ""),
                                notes = obj.optString("notes", ""),
                                billingCycle = obj.optString("billingCycle", "Monthly"),
                                startMonthYear = obj.optString("startMonthYear", defaultMonthYear).ifBlank { defaultMonthYear },
                                isVariable = obj.optBoolean("isVariable", false),
                                status = obj.optString("status", "Active").ifBlank { "Active" }
                            )
                        )
                    }
                }

                val parsedSubs = mutableListOf<Subscription>()
                val subsArray = backupObj.optJSONArray("subscriptions")
                if (subsArray != null) {
                    for (i in 0 until subsArray.length()) {
                        val obj = subsArray.getJSONObject(i)
                        val isActive = obj.optBoolean("isActive", true)
                        parsedSubs.add(
                            Subscription(
                                id = obj.getInt("id"),
                                name = obj.getString("name"),
                                amount = obj.getDouble("amount"),
                                billingCycle = obj.getString("billingCycle"),
                                paymentSource = obj.getString("paymentSource"),
                                platform = obj.getString("platform"),
                                category = obj.getString("category"),
                                renewalDate = obj.getLong("renewalDate"),
                                isAutoNotify = obj.optBoolean("isAutoNotify", true),
                                customReminderDaysBefore = obj.optInt("customReminderDaysBefore", 2),
                                isActive = isActive,
                                notes = obj.optString("notes", ""),
                                status = obj.optString("status", if (isActive) "Active" else "Paused")
                            )
                        )
                    }
                }

                val parsedBillPayments = mutableListOf<BillPayment>()
                val billPaymentsArray = backupObj.optJSONArray("billPayments")
                if (billPaymentsArray != null) {
                    for (i in 0 until billPaymentsArray.length()) {
                        val obj = billPaymentsArray.getJSONObject(i)
                        parsedBillPayments.add(
                            BillPayment(
                                id = obj.getInt("id"),
                                billId = obj.getInt("billId"),
                                billName = obj.getString("billName"),
                                amount = obj.getDouble("amount"),
                                paymentDate = obj.getLong("paymentDate"),
                                monthYear = obj.getString("monthYear"),
                                category = obj.getString("category")
                            )
                        )
                    }
                }

                val parsedSubPayments = mutableListOf<SubscriptionPayment>()
                val subPaymentsArray = backupObj.optJSONArray("subscriptionPayments")
                if (subPaymentsArray != null) {
                    for (i in 0 until subPaymentsArray.length()) {
                        val obj = subPaymentsArray.getJSONObject(i)
                        val paymentDate = obj.getLong("paymentDate")
                        val fallbackMonthYear = sdf.format(Date(paymentDate))
                        parsedSubPayments.add(
                            SubscriptionPayment(
                                id = obj.getInt("id"),
                                subscriptionId = obj.getInt("subscriptionId"),
                                subscriptionName = obj.getString("subscriptionName"),
                                amount = obj.getDouble("amount"),
                                paymentDate = paymentDate,
                                monthYear = obj.optString("monthYear", fallbackMonthYear).ifBlank { fallbackMonthYear },
                                billingCycle = obj.getString("billingCycle"),
                                paymentSource = obj.getString("paymentSource"),
                                platform = obj.getString("platform"),
                                category = obj.getString("category")
                            )
                        )
                    }
                }

                val parsedExpenses = mutableListOf<Expense>()
                val expensesArray = backupObj.optJSONArray("expenses")
                if (expensesArray != null) {
                    for (i in 0 until expensesArray.length()) {
                        val obj = expensesArray.getJSONObject(i)
                        parsedExpenses.add(
                            Expense(
                                id = obj.getInt("id"),
                                title = obj.getString("title"),
                                amount = obj.getDouble("amount"),
                                date = obj.getLong("date"),
                                monthYear = obj.getString("monthYear"),
                                category = obj.getString("category"),
                                notes = obj.optString("notes", "")
                            )
                        )
                    }
                }

                val newSnapshot = BackupSnapshot(
                    bills = parsedBills,
                    subscriptions = parsedSubs,
                    billPayments = parsedBillPayments,
                    subscriptionPayments = parsedSubPayments,
                    expenses = parsedExpenses
                )

                // 2. Capture existing records to cancel stale alarms, then replace atomically in one transaction
                val existingSnapshot = repository.getBackupSnapshot()
                repository.replaceAllDataAtomic(newSnapshot)

                // 3. Cancel old reminders and schedule reminders for newly restored items
                existingSnapshot.bills.forEach { bill ->
                    ReminderScheduler.cancelBillReminder(context, bill)
                }
                existingSnapshot.subscriptions.forEach { sub ->
                    ReminderScheduler.cancelSubscriptionReminder(context, sub)
                }
                parsedBills.forEach { bill ->
                    if (bill.isActive) {
                        ReminderScheduler.scheduleBillReminder(context, bill)
                    }
                }
                parsedSubs.forEach { sub ->
                    if (sub.isActive && sub.isAutoNotify) {
                        ReminderScheduler.scheduleSubscriptionReminder(context, sub)
                    }
                }

                try {
                    GlanceBillWidgetProvider.triggerUpdate(context)
                    AddExpenseWidgetProvider.triggerUpdate(context)
                } catch (_: Exception) {
                }

                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Failed to parse JSON backup.")
                }
            }
        }
    }

    fun dismissDetectedTransaction(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateDetectedTransactionStatus(id, "DISMISSED")
        }
    }

    fun deleteDetectedTransaction(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteDetectedTransactionById(id)
        }
    }

    fun confirmDetectedTransaction(transaction: DetectedTransaction) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateDetectedTransactionStatus(transaction.id, "PROCESSED")
        }
    }

    fun clearAllData() {
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = repository.getBackupSnapshot()
            // Cancel reminders for all stored bills
            snapshot.bills.forEach { bill ->
                ReminderScheduler.cancelBillReminder(context, bill)
            }
            // Cancel reminders for all stored subscriptions
            snapshot.subscriptions.forEach { sub ->
                ReminderScheduler.cancelSubscriptionReminder(context, sub)
            }
            // Delete all tables from database
            repository.clearAllData()
        }
    }
}
