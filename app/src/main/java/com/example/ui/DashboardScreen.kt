package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.viewmodel.TrackerViewModel
import com.example.viewmodel.UpcomingPaymentItem
import com.example.ui.components.ObsidianSpendHero
import com.example.ui.components.TactileBillItem
import com.example.ui.components.ScreenLayoutDefaults
import com.example.ui.components.ReviewTransactionBottomSheet
import com.example.ui.theme.ObsidianTokens
import com.example.ui.theme.bounceClick
import com.example.ui.theme.specularBorder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: TrackerViewModel,
    onNavigateToBills: () -> Unit,
    onNavigateToSubs: () -> Unit,
    onNavigateToExpenses: () -> Unit = {},
    onNavigateToDashboard: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val upcomingPayments by viewModel.upcomingPayments.collectAsStateWithLifecycle()
    val completedPayments by viewModel.completedPayments.collectAsStateWithLifecycle()
    val selectedMonthYear by viewModel.selectedMonthYear.collectAsStateWithLifecycle()
    val billPayments by viewModel.billPayments.collectAsStateWithLifecycle()
    val subPayments by viewModel.payments.collectAsStateWithLifecycle()
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    
    val totalSpentBill = remember(billPayments, selectedMonthYear) {
        billPayments.filter { it.monthYear == selectedMonthYear }.sumOf { it.amount }
    }
    val totalSpentSub = remember(subPayments, selectedMonthYear) {
        val sdfMY = SimpleDateFormat("yyyy-MM", Locale.getDefault())
        subPayments.filter {
            try {
                sdfMY.format(Date(it.paymentDate)) == selectedMonthYear
            } catch (e: Exception) {
                false
            }
        }.sumOf { it.amount }
    }
    val totalSpentExpense = remember(expenses, selectedMonthYear) {
        expenses.filter { it.monthYear == selectedMonthYear }.sumOf { it.amount }
    }
    val totalSpentOverall = totalSpentBill + totalSpentSub + totalSpentExpense

    var dashboardListTab by remember { mutableStateOf("Pending") } // "Pending", "Paid"
    var billToPayInput by remember { mutableStateOf<com.example.data.model.Bill?>(null) }
    val pendingTransactions by viewModel.pendingDetectedTransactions.collectAsStateWithLifecycle()
    var transactionToReview by remember { mutableStateOf<com.example.data.model.DetectedTransaction?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dashboard_screen"),
            contentPadding = PaddingValues(
                start = ScreenLayoutDefaults.HorizontalPadding,
                end = ScreenLayoutDefaults.HorizontalPadding,
                top = ScreenLayoutDefaults.TopPadding,
                bottom = ScreenLayoutDefaults.ContentBottomPaddingNoFab
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
        // Welcome and Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Financial Cockpit",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.5).sp
                        ),
                        color = ObsidianTokens.TextPrimary
                    )
                    Text(
                        text = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date()),
                        style = ObsidianTokens.MicroLabel.copy(
                            color = ObsidianTokens.TextSecondary,
                            letterSpacing = 0.5.sp,
                            fontWeight = FontWeight.Normal
                        )
                    )
                }
                
                MonthSelector(viewModel = viewModel)
            }
        }

        // SMART SMS DETECTED TRANSACTIONS BANNER
        if (pendingTransactions.isNotEmpty()) {
            item {
                UnreviewedTransactionsBanner(
                    transactions = pendingTransactions,
                    onClick = { transactionToReview = pendingTransactions.first() }
                )
            }
        }

        // OBSIDIAN SPEND HERO
        item {
            var showMonthPicker by remember { mutableStateOf(false) }

            ObsidianSpendHero(
                selectedMonthYear = selectedMonthYear,
                totalSpentOverall = totalSpentOverall,
                totalSpentBill = totalSpentBill,
                totalSpentSub = totalSpentSub,
                totalSpentExpense = totalSpentExpense,
                onMonthSelectorClick = { showMonthPicker = true },
                onViewAnalyticsClick = onNavigateToDashboard
            )

            if (showMonthPicker) {
                MonthYearPickerDialog(
                    initialMonthYear = selectedMonthYear,
                    onDismissRequest = { showMonthPicker = false },
                    onMonthYearSelected = { newMonthYear, _ ->
                        viewModel.selectMonthYear(newMonthYear)
                    }
                )
            }
        }

        // Upcoming Payments Section Title and Tab Filter
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("Pending", "Paid").forEach { tab ->
                        val isSelected = dashboardListTab == tab
                        val count = if (tab == "Pending") upcomingPayments.size else completedPayments.size
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(
                                    if (isSelected) ObsidianTokens.AccentMint.copy(alpha = 0.15f)
                                    else ObsidianTokens.GlassSurface.copy(alpha = 0.85f)
                                )
                                .specularBorder(
                                    shape = RoundedCornerShape(100.dp),
                                    borderWidth = 1.dp,
                                    alphaTop = if (isSelected) 0.35f else 0.18f,
                                    alphaBottom = 0.04f
                                )
                                .bounceClick(scaleDown = 0.94f) { dashboardListTab = tab }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                .testTag("dashboard_tab_$tab"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$tab ($count)",
                                style = ObsidianTokens.MicroLabel.copy(
                                    fontSize = 11.sp,
                                    letterSpacing = 0.6.sp,
                                    color = if (isSelected) ObsidianTokens.AccentMint else ObsidianTokens.TextSecondary
                                )
                            )
                        }
                    }
                }

                Text(
                    text = "SCHEDULES",
                    style = ObsidianTokens.MicroLabel.copy(
                        fontSize = 11.sp,
                        letterSpacing = 1.8.sp,
                        color = ObsidianTokens.TextMuted
                    )
                )
            }
        }

        // List representation of filter
        val selectedList = if (dashboardListTab == "Pending") upcomingPayments else completedPayments

        if (selectedList.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (dashboardListTab == "Pending") Icons.Default.CheckCircle else Icons.Default.Info,
                            contentDescription = "No payments",
                            tint = if (dashboardListTab == "Pending") Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = if (dashboardListTab == "Pending") "You are all caught up!" else "No completed payments",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (dashboardListTab == "Pending") {
                                "No pending bills or subscription payments in this cycle."
                            } else {
                                "No registered items have been marked paid for this month."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(
                items = selectedList,
                key = { "${dashboardListTab}_${it.itemType}_${it.id}" }
            ) { scheduleItem ->
                UpcomingPaymentRow(
                    item = scheduleItem,
                    isPaidMode = dashboardListTab == "Paid",
                    onPayToggle = {
                        val parent = scheduleItem.parentItem
                        if (scheduleItem.itemType == "BILL" && parent is com.example.data.model.Bill) {
                            if (dashboardListTab == "Pending" && parent.isVariable) {
                                billToPayInput = parent
                            } else {
                                viewModel.toggleBillPaid(parent, selectedMonthYear)
                            }
                        } else if (parent is com.example.data.model.Subscription) {
                            if (dashboardListTab == "Pending") {
                                viewModel.renewSubscription(parent, selectedMonthYear)
                            }
                        }
                    },
                    onSkipToggle = {
                        val parent = scheduleItem.parentItem
                        if (scheduleItem.itemType == "BILL" && parent is com.example.data.model.Bill) {
                            viewModel.toggleBillSkipped(parent, selectedMonthYear)
                        }
                    }
                )
            }
        }
    }

    if (billToPayInput != null) {
        RecordVariablePaymentDialog(
            bill = billToPayInput!!,
            onDismiss = { billToPayInput = null },
            onConfirm = { amt ->
                viewModel.toggleBillPaid(billToPayInput!!, selectedMonthYear, amt)
                billToPayInput = null
            }
        )
    }

    if (transactionToReview != null) {
        ReviewTransactionBottomSheet(
            transaction = transactionToReview!!,
            viewModel = viewModel,
            onDismiss = { transactionToReview = null }
        )
    }
}
}

@Composable
fun UnreviewedTransactionsBanner(
    transactions: List<com.example.data.model.DetectedTransaction>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latest = transactions.first()
    val formattedAmount = "${latest.currency}${String.format(Locale.US, "%.2f", latest.amount)}"

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .specularBorder(
                shape = RoundedCornerShape(16.dp),
                borderWidth = 1.dp,
                alphaTop = 0.35f,
                alphaBottom = 0.08f
            )
            .bounceClick(scaleDown = 0.98f) { onClick() }
            .testTag("unreviewed_transactions_banner"),
        color = ObsidianTokens.GlassCard,
        shape = RoundedCornerShape(16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            ObsidianTokens.AccentMint.copy(alpha = 0.14f),
                            ObsidianTokens.AccentViolet.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    )
                )
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianTokens.AccentMint.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sms,
                            contentDescription = null,
                            tint = ObsidianTokens.AccentMint,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (transactions.size == 1) "1 New Payment Detected" else "${transactions.size} New Payments Detected",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ObsidianTokens.TextPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(ObsidianTokens.AccentMint)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "SMS",
                                    style = ObsidianTokens.MicroLabel.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.Black
                                    )
                                )
                            }
                        }

                        Text(
                            text = "$formattedAmount at ${latest.merchantOrPayee} • Tap to review & assign",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = ObsidianTokens.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianTokens.AccentMint)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Review",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.Black
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthSelector(
    viewModel: TrackerViewModel,
    modifier: Modifier = Modifier
) {
    val selectedMonthYear by viewModel.selectedMonthYear.collectAsStateWithLifecycle()
    val options = viewModel.getMonthYearOptions()
    var showPicker by remember { mutableStateOf(false) }

    val currentLabel = options.find { it.first == selectedMonthYear }?.second ?: selectedMonthYear

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(ObsidianTokens.GlassSurface.copy(alpha = 0.85f))
                .specularBorder(
                    shape = RoundedCornerShape(100.dp),
                    borderWidth = 1.dp,
                    alphaTop = 0.20f,
                    alphaBottom = 0.04f
                )
                .bounceClick(scaleDown = 0.94f) { showPicker = true }
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("month_selector_button"),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = "Select Month",
                    tint = ObsidianTokens.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = currentLabel,
                    style = ObsidianTokens.MicroLabel.copy(
                        fontSize = 11.sp,
                        letterSpacing = 0.5.sp,
                        color = ObsidianTokens.TextPrimary
                    )
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = ObsidianTokens.TextSecondary
                )
            }
        }

        if (showPicker) {
            MonthYearPickerDialog(
                initialMonthYear = selectedMonthYear,
                onDismissRequest = { showPicker = false },
                onMonthYearSelected = { newMonthYear, _ ->
                    viewModel.selectMonthYear(newMonthYear)
                }
            )
        }
    }
}

@Composable
fun UpcomingPaymentRow(
    item: UpcomingPaymentItem,
    isPaidMode: Boolean,
    onPayToggle: () -> Unit,
    onSkipToggle: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    TactileBillItem(
        item = item,
        isPaidMode = isPaidMode,
        onPayClick = onPayToggle,
        onSkipClick = onSkipToggle,
        onCardClick = onPayToggle,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: TrackerViewModel,
    modifier: Modifier = Modifier
) {
    val bills by viewModel.bills.collectAsStateWithLifecycle()
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
    val billPayments by viewModel.billPayments.collectAsStateWithLifecycle()
    val subPayments by viewModel.payments.collectAsStateWithLifecycle()
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    val selectedMonthYear by viewModel.selectedMonthYear.collectAsStateWithLifecycle()

    var activePeriod by remember { mutableStateOf("Monthly") } // "Monthly", "Quarterly", "Yearly", "Lifetime", "Forecast"

    // Parse current selection
    val sdfMY = SimpleDateFormat("yyyy-MM", Locale.getDefault())
    val selectedDate = try { sdfMY.parse(selectedMonthYear) } catch (e: Exception) { Date() }
    val cal = Calendar.getInstance().apply { time = selectedDate }
    val selectedYear = cal.get(Calendar.YEAR)
    val selectedMonthRaw = cal.get(Calendar.MONTH) + 1 // 1-12

    val selectedQuarter = when (selectedMonthRaw) {
        in 1..3 -> 1
        in 4..6 -> 2
        in 7..9 -> 3
        else -> 4
    }

    var dashboardYear by remember { mutableStateOf(selectedYear) }
    var dashboardQuarter by remember { mutableStateOf(selectedQuarter) }

    LaunchedEffect(selectedMonthYear) {
        dashboardYear = selectedYear
        dashboardQuarter = selectedQuarter
    }

    // Filters for payments
    val targetMonthsForPeriod = remember(selectedMonthYear, activePeriod, dashboardYear, dashboardQuarter) {
        when (activePeriod) {
            "Monthly" -> listOf(selectedMonthYear)
            "Quarterly" -> {
                val qMonths = when (dashboardQuarter) {
                    1 -> listOf("01", "02", "03")
                    2 -> listOf("04", "05", "06")
                    3 -> listOf("07", "08", "09")
                    else -> listOf("10", "11", "12")
                }
                qMonths.map { "$dashboardYear-$it" }
            }
            "Yearly" -> {
                (1..12).map { 
                    val mStr = if (it < 10) "0$it" else "$it"
                    "$dashboardYear-$mStr"
                }
            }
            else -> emptyList()
        }
    }

    // Helper to format timestamps to yyyy-MM
    fun getMonthYearOfTimestamp(timestamp: Long): String {
        return sdfMY.format(Date(timestamp))
    }

    // Filter payments in selected period
    val periodBillPayments = remember(billPayments, targetMonthsForPeriod, activePeriod) {
        if (activePeriod == "Lifetime") {
            billPayments
        } else {
            billPayments.filter { targetMonthsForPeriod.contains(it.monthYear) }
        }
    }

    val periodSubPayments = remember(subPayments, targetMonthsForPeriod, activePeriod) {
        if (activePeriod == "Lifetime") {
            subPayments
        } else {
            subPayments.filter { 
                val pMY = getMonthYearOfTimestamp(it.paymentDate)
                targetMonthsForPeriod.contains(pMY)
            }
        }
    }

    val periodExpenses = remember(expenses, targetMonthsForPeriod, activePeriod) {
        if (activePeriod == "Lifetime") {
            expenses
        } else {
            expenses.filter { targetMonthsForPeriod.contains(it.monthYear) }
        }
    }

    val totalSpentBill = periodBillPayments.sumOf { it.amount }
    val totalSpentSub = periodSubPayments.sumOf { it.amount }
    val totalSpentExpense = periodExpenses.sumOf { it.amount }
    val totalSpentOverall = totalSpentBill + totalSpentSub + totalSpentExpense

    // Group expenses by category
    val expensesByCategory = remember(periodBillPayments, periodSubPayments, periodExpenses) {
        val groups = mutableMapOf<String, Double>()
        periodBillPayments.forEach { groups[it.category] = (groups[it.category] ?: 0.0) + it.amount }
        periodSubPayments.forEach { groups[it.category] = (groups[it.category] ?: 0.0) + it.amount }
        periodExpenses.forEach { groups[it.category] = (groups[it.category] ?: 0.0) + it.amount }
        groups.toList().sortedByDescending { it.second }
    }

    // Combine item descriptions for detailed maximum expense list
    val topExpensesList = remember(periodBillPayments, periodSubPayments, periodExpenses) {
        val list = mutableListOf<Pair<String, Double>>()
        periodBillPayments.forEach { list.add(Pair(it.billName + " (Bill)", it.amount)) }
        periodSubPayments.forEach { list.add(Pair(it.subscriptionName + " (Sub)", it.amount)) }
        periodExpenses.forEach { list.add(Pair(it.title + " (Expense)", it.amount)) }
        list.sortedByDescending { it.second }
    }

    // Shared vibrant colors for charts definition
    val chartColors = listOf(
        Color(0xFFFF6B6B), // Coral Red
        Color(0xFF4D96FF), // Neon Blue
        Color(0xFF6BCB77), // Emerald Green
        Color(0xFFFFD93D), // Sunny Yellow
        Color(0xFFB983FF), // Pastel Purple
        Color(0xFFFF8E53), // Warm Orange
        Color(0xFF2EC4B6), // Turquoise
        Color(0xFFE056FD), // Bright Magenta
        Color(0xFFF0932B), // Pumpkin Orange
        Color(0xFF70A1FF)  // Steel Blue
    )

    // Calculate monthly trend data (bills + subscriptions + expenses) depending on the active analytics period
    val periodTrendData = remember(billPayments, subPayments, expenses, activePeriod, targetMonthsForPeriod, dashboardYear, dashboardQuarter, selectedDate, selectedMonthYear) {
        val sdfMName = SimpleDateFormat("MMM", Locale.getDefault())
        when (activePeriod) {
            "Monthly" -> {
                val trend = mutableListOf<Pair<String, Double>>()
                val calTrend = Calendar.getInstance().apply { time = selectedDate }
                calTrend.add(Calendar.MONTH, -5)
                for (i in 0 until 6) {
                    val labelMY = sdfMY.format(calTrend.time)
                    val displayLabel = sdfMName.format(calTrend.time)
                    val billsTotal = billPayments.filter { it.monthYear == labelMY }.sumOf { it.amount }
                    val subsTotal = subPayments.filter {
                        val pMY = sdfMY.format(Date(it.paymentDate))
                        pMY == labelMY
                    }.sumOf { it.amount }
                    val expensesTotal = expenses.filter { it.monthYear == labelMY }.sumOf { it.amount }
                    trend.add(Pair(displayLabel, billsTotal + subsTotal + expensesTotal))
                    calTrend.add(Calendar.MONTH, 1)
                }
                trend
            }
            "Quarterly" -> {
                val trend = mutableListOf<Pair<String, Double>>()
                val calTrend = Calendar.getInstance()
                targetMonthsForPeriod.forEach { mY ->
                    val parts = mY.split("-")
                    if (parts.size == 2) {
                        val yr = parts[0].toIntOrNull() ?: dashboardYear
                        val mnStr = parts[1].toIntOrNull() ?: 1
                        calTrend.set(Calendar.YEAR, yr)
                        calTrend.set(Calendar.MONTH, mnStr - 1)
                        calTrend.set(Calendar.DAY_OF_MONTH, 1)
                        val displayLabel = sdfMName.format(calTrend.time)
                        
                        val billsTotal = billPayments.filter { it.monthYear == mY }.sumOf { it.amount }
                        val subsTotal = subPayments.filter {
                            val pMY = sdfMY.format(Date(it.paymentDate))
                            pMY == mY
                        }.sumOf { it.amount }
                        val expensesTotal = expenses.filter { it.monthYear == mY }.sumOf { it.amount }
                        trend.add(Pair(displayLabel, billsTotal + subsTotal + expensesTotal))
                    }
                }
                trend
            }
            "Yearly" -> {
                val trend = mutableListOf<Pair<String, Double>>()
                val calTrend = Calendar.getInstance()
                targetMonthsForPeriod.forEach { mY ->
                    val parts = mY.split("-")
                    if (parts.size == 2) {
                        val yr = parts[0].toIntOrNull() ?: dashboardYear
                        val mnStr = parts[1].toIntOrNull() ?: 1
                        calTrend.set(Calendar.YEAR, yr)
                        calTrend.set(Calendar.MONTH, mnStr - 1)
                        calTrend.set(Calendar.DAY_OF_MONTH, 1)
                        val displayLabel = sdfMName.format(calTrend.time)
                        
                        val billsTotal = billPayments.filter { it.monthYear == mY }.sumOf { it.amount }
                        val subsTotal = subPayments.filter {
                            val pMY = sdfMY.format(Date(it.paymentDate))
                            pMY == mY
                        }.sumOf { it.amount }
                        val expensesTotal = expenses.filter { it.monthYear == mY }.sumOf { it.amount }
                        trend.add(Pair(displayLabel, billsTotal + subsTotal + expensesTotal))
                    }
                }
                trend
            }
            "Lifetime" -> {
                val monthlyTotals = mutableMapOf<String, Double>()
                billPayments.forEach {
                    monthlyTotals[it.monthYear] = (monthlyTotals[it.monthYear] ?: 0.0) + it.amount
                }
                subPayments.forEach {
                    val pMY = sdfMY.format(Date(it.paymentDate))
                    monthlyTotals[pMY] = (monthlyTotals[pMY] ?: 0.0) + it.amount
                }
                expenses.forEach {
                    monthlyTotals[it.monthYear] = (monthlyTotals[it.monthYear] ?: 0.0) + it.amount
                }
                val sorted = monthlyTotals.keys.sorted().takeLast(6)
                val trend = mutableListOf<Pair<String, Double>>()
                val calTrend = Calendar.getInstance()
                sorted.forEach { mY ->
                    val parts = mY.split("-")
                    if (parts.size == 2) {
                        val yr = parts[0].toIntOrNull() ?: 2026
                        val mnStr = parts[1].toIntOrNull() ?: 1
                        calTrend.set(Calendar.YEAR, yr)
                        calTrend.set(Calendar.MONTH, mnStr - 1)
                        val displayLabel = sdfMName.format(calTrend.time) + " '" + (yr % 100)
                        trend.add(Pair(displayLabel, monthlyTotals[mY] ?: 0.0))
                    }
                }
                trend
            }
            else -> emptyList()
        }
    }

    // Average monthly spending for historical comparison
    val allPreviousMonthsSpending = remember(billPayments, subPayments, expenses, selectedMonthYear) {
        val monthlyTotals = mutableMapOf<String, Double>()
        billPayments.filter { it.monthYear != selectedMonthYear }.forEach {
            monthlyTotals[it.monthYear] = (monthlyTotals[it.monthYear] ?: 0.0) + it.amount
        }
        subPayments.forEach {
            val pMY = getMonthYearOfTimestamp(it.paymentDate)
            if (pMY != selectedMonthYear) {
                monthlyTotals[pMY] = (monthlyTotals[pMY] ?: 0.0) + it.amount
            }
        }
        expenses.filter { it.monthYear != selectedMonthYear }.forEach {
            monthlyTotals[it.monthYear] = (monthlyTotals[it.monthYear] ?: 0.0) + it.amount
        }
        if (monthlyTotals.isEmpty()) 0.0 else monthlyTotals.values.average()
    }

    // --- NEXT MONTH FORECAST CRADLE ---
    val nextMonthYearStr = remember(selectedMonthYear) {
        val nextCal = Calendar.getInstance().apply { time = selectedDate }
        nextCal.add(Calendar.MONTH, 1)
        sdfMY.format(nextCal.time)
    }

    val forecastedItems = remember(bills, subscriptions, billPayments, nextMonthYearStr) {
        val list = mutableListOf<Pair<String, Double>>()
        
        // Active Subscriptions due next month
        subscriptions.filter { it.isDueInMonthYear(nextMonthYearStr) }.forEach {
            list.add(Pair(it.name + " (Sub)", it.amount))
        }

        // Bills due next month
        bills.forEach { b ->
            if (b.isDueInMonthYear(nextMonthYearStr)) {
                val predictedAmount = if (b.isVariable) {
                    // Average of previous occurrences
                    val pastPays = billPayments.filter { it.billId == b.id }
                    if (pastPays.isNotEmpty()) {
                        pastPays.map { it.amount }.average()
                    } else {
                        b.amount // default estimate
                    }
                } else {
                    b.amount
                }
                list.add(Pair(b.name + " (Bill)", predictedAmount))
            }
        }

        // Include historical discretionary daily expense average
        val pastExpensesByMonth = expenses.groupBy { it.monthYear }
        if (pastExpensesByMonth.isNotEmpty()) {
            val avgPastExpense = pastExpensesByMonth.values.map { l -> l.sumOf { it.amount } }.average()
            if (avgPastExpense > 0) {
                list.add(Pair("Estimated Expenses (Avg)", avgPastExpense))
            }
        }
        list.sortedByDescending { it.second }
    }

    val forecastedTotal = forecastedItems.sumOf { it.second }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("dashboard_analytics_screen"),
        contentPadding = PaddingValues(
            start = ScreenLayoutDefaults.HorizontalPadding,
            end = ScreenLayoutDefaults.HorizontalPadding,
            top = ScreenLayoutDefaults.TopPadding,
            bottom = ScreenLayoutDefaults.ContentBottomPaddingNoFab
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Dashboard Header
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Analytics & Insights",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Gain visibility into your spending trends",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }
        }

        // Active Period Selector Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Monthly", "Quarterly", "Yearly", "Lifetime", "Forecast").forEach { period ->
                    val isSelected = activePeriod == period
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { activePeriod = period }
                            .padding(vertical = 8.dp)
                            .testTag("analytics_period_$period"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (period == "Forecast") "Forecast" else period,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Sub-selector row depending on the chosen period style
        if (activePeriod != "Forecast") {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        when (activePeriod) {
                            "Monthly" -> {
                                Text(
                                    text = "Viewing Month Analytics:",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                MonthSelector(viewModel = viewModel)
                            }
                            "Quarterly" -> {
                                Text(
                                    text = "Viewing Quarter:",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                
                                // Quarter Selection Dropdown
                                var qExpanded by remember { mutableStateOf(false) }
                                Box(modifier = Modifier.padding(end = 8.dp)) {
                                    Card(
                                        onClick = { qExpanded = true },
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Q$dashboardQuarter",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Icon(
                                                imageVector = Icons.Default.ArrowDropDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                    DropdownMenu(expanded = qExpanded, onDismissRequest = { qExpanded = false }) {
                                        (1..4).forEach { q ->
                                            DropdownMenuItem(
                                                text = { Text("Quarter $q (Q$q)", style = MaterialTheme.typography.bodyMedium) },
                                                onClick = {
                                                    dashboardQuarter = q
                                                    qExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }

                                // Year Selection Dropdown
                                var yExpanded by remember { mutableStateOf(false) }
                                Box {
                                    Card(
                                        onClick = { yExpanded = true },
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "$dashboardYear",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Icon(
                                                imageVector = Icons.Default.ArrowDropDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                    DropdownMenu(expanded = yExpanded, onDismissRequest = { yExpanded = false }) {
                                        listOf(2024, 2025, 2026, 2027, 2028).forEach { yr ->
                                            DropdownMenuItem(
                                                text = { Text("$yr", style = MaterialTheme.typography.bodyMedium) },
                                                onClick = {
                                                    dashboardYear = yr
                                                    yExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            "Yearly" -> {
                                Text(
                                    text = "Viewing Year:",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )

                                // Year Selection Dropdown
                                var yExpanded by remember { mutableStateOf(false) }
                                Box {
                                    Card(
                                        onClick = { yExpanded = true },
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "$dashboardYear",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Icon(
                                                imageVector = Icons.Default.ArrowDropDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                    DropdownMenu(expanded = yExpanded, onDismissRequest = { yExpanded = false }) {
                                        listOf(2024, 2025, 2026, 2027, 2028).forEach { yr ->
                                            DropdownMenuItem(
                                                text = { Text("$yr", style = MaterialTheme.typography.bodyMedium) },
                                                onClick = {
                                                    dashboardYear = yr
                                                    yExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            "Lifetime" -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Timeline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Entire Lifetime: Complete historical payments",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activePeriod != "Forecast") {
            // SPENT SUMMARY CARD
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = when (activePeriod) {
                                "Monthly" -> {
                                    val options = viewModel.getMonthYearOptions()
                                    val label = options.find { it.first == selectedMonthYear }?.second ?: selectedMonthYear
                                    "Total Spend (Actual) • $label"
                                }
                                "Quarterly" -> "Q$dashboardQuarter Spend (Actual) • $dashboardYear"
                                "Yearly" -> "Yearly Spend (Actual) • $dashboardYear"
                                else -> "Lifetime Spend (Actual)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "₹${String.format("%,.2f", totalSpentOverall)}",
                            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Bills Paid", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                                Text("₹${String.format("%,.2f", totalSpentBill)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Column {
                                Text("Subscriptions", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                                Text("₹${String.format("%,.2f", totalSpentSub)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Expenses", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                                Text("₹${String.format("%,.2f", totalSpentExpense)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                }
            }

            // SPENDING STRUCTURE & VELOCITY
            item {
                val recurringTotal = totalSpentBill + totalSpentSub
                val discretionaryTotal = totalSpentExpense
                val recurringPercent = if (totalSpentOverall > 0) ((recurringTotal / totalSpentOverall) * 100).toInt() else 0
                val discretionaryPercent = if (totalSpentOverall > 0) (100 - recurringPercent) else 0
                val currentDayOfMonth = Calendar.getInstance().get(Calendar.DAY_OF_MONTH).coerceAtLeast(1)
                val dailySpendVelocity = totalSpentOverall / currentDayOfMonth

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Spending Structure & Velocity",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                                Text(
                                    "₹${String.format(Locale.getDefault(), "%,.0f", dailySpendVelocity)}/day",
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Visual Split Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                        ) {
                            if (totalSpentOverall > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(recurringTotal.toFloat().coerceAtLeast(0.01f))
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(discretionaryTotal.toFloat().coerceAtLeast(0.01f))
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.secondary)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.outlineVariant)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Fixed Recurring ($recurringPercent%): ₹${String.format(Locale.getDefault(), "%,.2f", recurringTotal)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondary)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    "Discretionary ($discretionaryPercent%): ₹${String.format(Locale.getDefault(), "%,.2f", discretionaryTotal)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Total Activity:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                            Text(
                                "${periodBillPayments.size} Bills Paid • ${periodSubPayments.size} Subs Paid • ${periodExpenses.size} Expenses Logged",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // MONTHLY COMPARISON CARD
            if (activePeriod == "Monthly" && allPreviousMonthsSpending > 0) {
                item {
                    val diff = totalSpentOverall - allPreviousMonthsSpending
                    val percent = (diff / allPreviousMonthsSpending) * 100
                    val isOverspent = diff > 0

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isOverspent) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                            } else {
                                ObsidianTokens.AccentMint.copy(alpha = 0.12f)
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isOverspent) MaterialTheme.colorScheme.error.copy(alpha = 0.5f) else ObsidianTokens.AccentMint.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isOverspent) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                                contentDescription = null,
                                tint = if (isOverspent) MaterialTheme.colorScheme.error else ObsidianTokens.AccentMint,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text(
                                    text = if (isOverspent) "Spending is up!" else "Spending is down!",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isOverspent) MaterialTheme.colorScheme.onErrorContainer else ObsidianTokens.AccentMint
                                )
                                Text(
                                    text = "You spent ₹${String.format("%,.2f", Math.abs(diff))} (${String.format("%.1f", Math.abs(percent))}%) ${if (isOverspent) "more" else "less"} than your historical monthly average (₹${String.format("%,.0f", allPreviousMonthsSpending)}).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // TREND HISTORY CHART CARD
            if (activePeriod != "Forecast" && periodTrendData.isNotEmpty()) {
                item {
                    TrendBarChart(
                        trendData = periodTrendData
                    )
                }
            }

            // CATEGORY DISTRIBUTION CARD
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Spend by Category",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        if (expensesByCategory.isEmpty()) {
                            Text(
                                text = "No payments registered for this period. Mark items as paid in Home/Bills tabs to populate analytics.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        } else {
                            CategoryDonutChart(
                                expenses = expensesByCategory,
                                totalSpent = totalSpentOverall,
                                colors = chartColors
                            )

                            Spacer(modifier = Modifier.height(24.dp))

                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                expensesByCategory.forEachIndexed { index, (cat, amount) ->
                                    val percent = if (totalSpentOverall > 0) (amount / totalSpentOverall).toFloat() else 0f
                                    val barColor = chartColors[index % chartColors.size]
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = when (cat) {
                                                        "Rent", "Rent & Housing" -> Icons.Default.Home
                                                        "Electricity" -> Icons.Default.Bolt
                                                        "Water" -> Icons.Default.Opacity
                                                        "Gas & Fuel" -> Icons.Default.LocalGasStation
                                                        "Internet", "Internet & Wi-Fi" -> Icons.Default.Wifi
                                                        "Mobile & Phone" -> Icons.Default.PhoneAndroid
                                                        "DTH & Cable TV" -> Icons.Default.Tv
                                                        "Groceries & Milk" -> Icons.Default.ShoppingCart
                                                        "Credit Card" -> Icons.Default.CreditCard
                                                        "Loan & EMI" -> Icons.Default.AccountBalance
                                                        "Insurance" -> Icons.Default.Shield
                                                        "Maid & Services" -> Icons.Default.Person
                                                        "Health & Gym", "Fitness" -> Icons.Default.Favorite
                                                        "Education & School" -> Icons.Default.School
                                                        "Entertainment" -> Icons.Default.PlayArrow
                                                        "Gaming" -> Icons.Default.Gamepad
                                                        "Music" -> Icons.Default.MusicNote
                                                        "Productivity" -> Icons.Default.Work
                                                        "Utility" -> Icons.Default.Build
                                                        else -> Icons.Default.Receipt
                                                    },
                                                    contentDescription = null,
                                                    tint = barColor,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(cat, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                            }
                                            Text(
                                                text = "₹${String.format("%,.2f", amount)} (${String.format("%.1f", percent * 100)}%)",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.ExtraBold)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { percent },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(CircleShape),
                                            color = barColor,
                                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // TOP EXPENDITURE ITEMS CARD
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Highest Expense Items",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        if (topExpensesList.isEmpty()) {
                            Text(
                                "None recorded",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                topExpensesList.take(5).forEachIndexed { index, (name, amt) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "${index + 1}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(name, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Text(
                                            text = "₹${String.format("%,.2f", amt)}",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                    if (index < topExpensesList.size - 1 && index < 4) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            thickness = 1.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // --- FORECAST INSIGHTS SPLIT ---
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Timeline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Next-Month Projection",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Estimated spend for $nextMonthYearStr is calculated from active subscriptions and averages of previous bills (including variable inputs like electricity).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "₹${String.format("%,.2f", forecastedTotal)}",
                            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Breakdown of Planned Obligations",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        if (forecastedItems.isEmpty()) {
                            Text(
                                text = "No active monthly obligations declared. Create bills or subscriptions to trigger future-looking forecasting models.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                forecastedItems.forEach { (name, amt) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = if (name.contains("Bill")) Icons.Default.ReceiptLong else Icons.Default.Autorenew,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(name, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Text(
                                            text = "₹${String.format("%,.2f", amt)}",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CategoryDonutChart(
    expenses: List<Pair<String, Double>>,
    totalSpent: Double,
    colors: List<Color>,
    modifier: Modifier = Modifier
) {
    if (expenses.isEmpty() || totalSpent <= 0.0 || colors.isEmpty()) return

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Donut Chart Canvas
        Box(
            modifier = Modifier
                .size(130.dp)
                .weight(1.1f),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 14.dp.toPx()
                var startAngle = -90f
                
                expenses.forEachIndexed { index, (_, amount) ->
                    val sweepAngle = ((amount / totalSpent) * 360f).toFloat()
                    val color = colors[index % colors.size]
                    
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidth)
                    )
                    startAngle += sweepAngle
                }
            }
            
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Total Spent",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                Text(
                    text = if (totalSpent >= 100000) "₹${String.format("%.0f", totalSpent)}" else "₹${String.format("%,.0f", totalSpent)}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Legend list
        Column(
            modifier = Modifier.weight(1.3f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            expenses.take(4).forEachIndexed { index, (cat, amount) ->
                val color = colors[index % colors.size]
                val pct = (amount / totalSpent * 100)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(color)
                    )
                    Column {
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "₹${String.format("%,.0f", amount)} (${String.format("%.1f", pct)}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            }
            if (expenses.size > 4) {
                Text(
                    text = "+ ${expenses.size - 4} more",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp)
                )
            }
        }
    }
}

@Composable
fun TrendBarChart(
    trendData: List<Pair<String, Double>>,
    modifier: Modifier = Modifier
) {
    if (trendData.isEmpty()) return
    
    val maxVal = trendData.maxOfOrNull { it.second } ?: 1.0
    val displayMax = if (maxVal == 0.0) 1.0 else maxVal

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Spending Trend History",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Max: ₹${String.format("%,.0f", maxVal)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            
            Spacer(modifier = Modifier.height(20.dp))

            // Bars Container
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                trendData.forEach { (label, amount) ->
                    val ratio = (amount / displayMax).toFloat().coerceIn(0f, 1f)
                    
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // The actual animated bar
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            // Background guide line/track
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(14.dp)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.03f))
                            )
                            
                            // Accent filled bar
                            val animatedHeight by animateFloatAsState(
                                targetValue = ratio,
                                animationSpec = tween(durationMillis = 800)
                            )
                            
                            if (animatedHeight > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight(animatedHeight)
                                        .width(14.dp)
                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    MaterialTheme.colorScheme.primary,
                                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                                                )
                                            )
                                        )
                                )
                            }
                        }
                        
                        // Label
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        
                        // Small value indicator
                        Text(
                            text = if (amount > 0) "₹${String.format("%.0f", amount)}" else "₹0",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                            color = if (amount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
