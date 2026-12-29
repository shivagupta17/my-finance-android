package com.example.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.AppDatabase
import com.example.data.model.DetectedTransaction
import com.example.sms.GeminiSmsParser
import com.example.sms.GeminiSmsResult
import com.example.sms.InboxSmsMessage
import com.example.sms.SmsInboxReader
import com.example.sms.SmsTransactionProcessor
import com.example.ui.theme.ObsidianTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TestSmsTesterDialog(
    onDismiss: () -> Unit,
    onSuccess: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedTab by remember { mutableStateOf(0) } // 0: Phone Inbox, 1: Presets
    var hasReadPermission by remember { mutableStateOf(SmsInboxReader.hasPermission(context)) }
    var financialOnlyFilter by remember { mutableStateOf(true) }

    var inboxMessages by remember { mutableStateOf<List<InboxSmsMessage>>(emptyList()) }
    var isLoadingInbox by remember { mutableStateOf(false) }

    var senderText by remember { mutableStateOf("HDFC-BANK") }
    var messageText by remember {
        mutableStateOf("Dear Customer, INR 33,000.00 debited from HDFC Bank A/c **4582 on 01-Oct-26 to Landlord Rent via UPI. Avl Bal Rs 52,330.00 Ref 330987.")
    }

    var isAnalyzing by remember { mutableStateOf(false) }
    var isLoggingPayment by remember { mutableStateOf(false) }
    var analysisResult by remember { mutableStateOf<GeminiSmsResult?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasReadPermission = granted
        if (granted) {
            isLoadingInbox = true
            coroutineScope.launch {
                val msgs = withContext(Dispatchers.IO) {
                    SmsInboxReader.readInboxMessages(context, 150)
                }
                inboxMessages = msgs
                isLoadingInbox = false
            }
        }
    }

    // Load inbox messages initially if permission is granted
    LaunchedEffect(hasReadPermission) {
        if (hasReadPermission) {
            isLoadingInbox = true
            val msgs = withContext(Dispatchers.IO) {
                SmsInboxReader.readInboxMessages(context, 150)
            }
            inboxMessages = msgs
            isLoadingInbox = false
        }
    }

    val presetTemplates = listOf(
        Pair("🇮🇳 ₹33,000 Rent / High-Value", Pair("HDFC-BANK", "Dear Customer, INR 33,000.00 debited from HDFC Bank A/c **4582 on 01-Oct-26 to Landlord Rent via UPI. Avl Bal Rs 52,330.00 Ref 330987.")),
        Pair("🚗 Axis Bank -> Car Cleaner (₹50)", Pair("AXIS-BANK", "Dear Customer, INR 50.00 debited from Axis Bank A/c XX4321 on 01-Oct-26 towards Car Cleaner. UPI Ref 928374.")),
        Pair("🍛 Swiggy Dining (₹850)", Pair("SBI-UPI", "Dear SBI User, your A/c XX1234 is debited by INR 850.00 on 01-Oct-26 towards SWIGGY. Avl Bal: Rs 15,200.00")),
        Pair("🎬 Netflix Subscription (₹649)", Pair("ICICI-ALERT", "Your ICICI Bank Card ending 9876 was charged INR 649.00 at NETFLIX on 01-Oct-26. Avl Lmt Rs 1,45,000.")),
        Pair("⚡ PG&E Utility Bill ($84.50)", Pair("CHASE-BANK", "Chase: You made a $84.50 transaction at PACIFIC GAS & ELECTRIC on card ending 4128.")),
        Pair("🛒 Trader Joe's Groceries ($42.10)", Pair("BOFA-ALERT", "Bank of America Alert: Debit card purchase of $42.10 at TRADER JOE'S on 10/01/2026."))
    )

    fun runAnalysis() {
        if (messageText.isBlank()) return
        isAnalyzing = true
        analysisResult = null
        statusMessage = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                val db = AppDatabase.getDatabase(context)
                val activeBills = try { db.billDao().getAllBillsList().filter { it.isActive } } catch (e: Exception) { emptyList() }
                val activeSubs = try { db.subscriptionDao().getAllSubscriptionsList().filter { it.isActive } } catch (e: Exception) { emptyList() }
                val recentBillPayments = try { db.billPaymentDao().getAllBillPaymentsList().takeLast(15) } catch (e: Exception) { emptyList() }
                val recentSubPayments = try { db.subscriptionPaymentDao().getAllPaymentsList().takeLast(15) } catch (e: Exception) { emptyList() }
                val recentExpenses = try { db.expenseDao().getAllExpensesList().takeLast(20) } catch (e: Exception) { emptyList() }

                GeminiSmsParser.parseWithGemini(
                    context = context,
                    sender = senderText.trim(),
                    messageText = messageText.trim(),
                    activeBills = activeBills,
                    activeSubs = activeSubs,
                    recentBillPayments = recentBillPayments,
                    recentSubPayments = recentSubPayments,
                    recentExpenses = recentExpenses
                )
            }
            isAnalyzing = false
            analysisResult = result
            if (result == null) {
                statusMessage = "Message could not be recognized as a debit transaction (may be OTP, promotional, or invalid)."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.96f)
            .padding(vertical = 16.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Inbox,
                        contentDescription = null,
                        tint = ObsidianTokens.AccentMint,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Scan & Import from SMS",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = ObsidianTokens.TextPrimary
                        )
                        Text(
                            text = "Analyze live phone messages & log payments",
                            style = ObsidianTokens.MicroLabel.copy(color = ObsidianTokens.TextMuted)
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Tab Selection: Real Inbox vs. Preset Templates
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = ObsidianTokens.TextPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.MarkEmailRead, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Phone Inbox", maxLines = 1)
                            }
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.FormatListBulleted, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Templates", maxLines = 1)
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (selectedTab == 0) {
                    // TAB 0: Real Phone Inbox
                    if (!hasReadPermission) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Security,
                                        contentDescription = null,
                                        tint = ObsidianTokens.AccentMint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "SMS Access Required",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = ObsidianTokens.TextPrimary
                                    )
                                }
                                Text(
                                    text = "To select and import from your actual bank & UPI SMS alerts, allow Bill Tracker to read received messages.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ObsidianTokens.TextSecondary,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.READ_SMS) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianTokens.AccentMint, contentColor = Color.Black),
                                    modifier = Modifier.fillMaxWidth().testTag("grant_read_sms_button")
                                ) {
                                    Text("Grant SMS Access")
                                }
                            }
                        }
                    } else {
                        // Permission active: list inbox messages
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = financialOnlyFilter,
                                onClick = { financialOnlyFilter = !financialOnlyFilter },
                                label = { Text(if (financialOnlyFilter) "Financial SMS Only" else "All SMS") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (financialOnlyFilter) Icons.Default.FilterAlt else Icons.Default.FilterAltOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )

                            IconButton(
                                onClick = {
                                    isLoadingInbox = true
                                    coroutineScope.launch {
                                        val msgs = withContext(Dispatchers.IO) {
                                            SmsInboxReader.readInboxMessages(context, 150)
                                        }
                                        inboxMessages = msgs
                                        isLoadingInbox = false
                                    }
                                }
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Inbox")
                            }
                        }

                        if (isLoadingInbox) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(120.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = ObsidianTokens.AccentMint, modifier = Modifier.size(32.dp))
                            }
                        } else {
                            val displayedList = if (financialOnlyFilter) {
                                inboxMessages.filter { it.isFinancial }
                            } else {
                                inboxMessages
                            }

                            if (displayedList.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (financialOnlyFilter) "No financial SMS detected. Tap 'All SMS' or switch to Test Templates." else "No SMS found in phone inbox.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ObsidianTokens.TextMuted
                                    )
                                }
                            } else {
                                Text(
                                    text = "SELECT MESSAGE TO ANALYZE (${displayedList.size}):",
                                    style = ObsidianTokens.MicroLabel.copy(color = ObsidianTokens.TextMuted),
                                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                                )

                                val dateFormatter = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 200.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                        .padding(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(displayedList, key = { it.id.ifBlank { "${it.sender}_${it.dateEpoch}" } }) { item ->
                                        val isCurrentSelected = messageText == item.body
                                        val dateStr = remember(item.dateEpoch) {
                                            try {
                                                dateFormatter.format(Date(item.dateEpoch))
                                            } catch (e: Exception) { "" }
                                        }

                                        OutlinedCard(
                                            onClick = {
                                                senderText = item.sender
                                                messageText = item.body
                                                analysisResult = null
                                                statusMessage = null
                                            },
                                            colors = CardDefaults.outlinedCardColors(
                                                containerColor = if (isCurrentSelected) ObsidianTokens.AccentMint.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface
                                            ),
                                            border = if (isCurrentSelected) CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(ObsidianTokens.AccentMint)) else CardDefaults.outlinedCardBorder(),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = item.sender,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (isCurrentSelected) ObsidianTokens.AccentMint else ObsidianTokens.TextPrimary
                                                        )
                                                    )
                                                    Text(
                                                        text = dateStr,
                                                        style = ObsidianTokens.MicroLabel.copy(fontSize = 9.sp, color = ObsidianTokens.TextMuted)
                                                    )
                                                }
                                                Text(
                                                    text = item.body,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = ObsidianTokens.TextSecondary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(top = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // TAB 1: Preset Templates
                    Text(
                        text = "CHOOSE A PRESET TEMPLATE:",
                        style = ObsidianTokens.MicroLabel.copy(color = ObsidianTokens.TextMuted),
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    presetTemplates.forEach { (label, preset) ->
                        OutlinedCard(
                            onClick = {
                                senderText = preset.first
                                messageText = preset.second
                                analysisResult = null
                                statusMessage = null
                            },
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = if (messageText == preset.second) ObsidianTokens.AccentMint.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = ObsidianTokens.TextPrimary
                                )
                                Text(
                                    text = "Select",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = ObsidianTokens.AccentMint,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "SELECTED SMS DETAILS:",
                    style = ObsidianTokens.MicroLabel.copy(color = ObsidianTokens.TextMuted),
                    modifier = Modifier.padding(bottom = 4.dp)
                )

                OutlinedTextField(
                    value = senderText,
                    onValueChange = {
                        senderText = it
                        analysisResult = null
                    },
                    label = { Text("Sender ID / Bank") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = messageText,
                    onValueChange = {
                        messageText = it
                        analysisResult = null
                    },
                    label = { Text("Message Body") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("selected_sms_body_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Action to Analyze
                Button(
                    onClick = { runAnalysis() },
                    enabled = !isAnalyzing && messageText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("analyze_sms_button")
                ) {
                    if (isAnalyzing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Analyzing with Engine...")
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("⚡ Analyze SMS Details")
                    }
                }

                // Analysis Result Card
                if (analysisResult != null) {
                    val result = analysisResult!!
                    Spacer(modifier = Modifier.height(12.dp))

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = ObsidianTokens.AccentMint.copy(alpha = 0.12f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ObsidianTokens.AccentMint.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "PARSED RESULT",
                                    style = ObsidianTokens.MicroLabel.copy(
                                        color = ObsidianTokens.AccentMint,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(ObsidianTokens.AccentMint)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = result.matchedType,
                                        style = ObsidianTokens.MicroLabel.copy(
                                            color = Color.Black,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = result.merchantOrPayee,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = ObsidianTokens.TextPrimary
                                    )
                                    Text(
                                        text = "From: ${result.paymentSource}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ObsidianTokens.TextMuted
                                    )
                                }
                                Text(
                                    text = "${result.currency}${String.format("%.2f", result.amount)}",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = ObsidianTokens.AccentMint
                                    )
                                )
                            }

                            if (result.matchedTargetName != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = ObsidianTokens.AccentMint,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Matched ${result.matchedType}: ${result.matchedTargetName}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = ObsidianTokens.TextPrimary
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = result.explanation,
                                style = ObsidianTokens.MicroLabel.copy(color = ObsidianTokens.TextSecondary)
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // Action buttons: Direct Log Payment or Post Notification
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (!isLoggingPayment) {
                                            isLoggingPayment = true
                                            coroutineScope.launch {
                                                try {
                                                    val detected = DetectedTransaction(
                                                        rawSender = senderText.trim(),
                                                        rawMessage = messageText.trim(),
                                                        amount = result.amount,
                                                        currency = result.currency,
                                                        merchantOrPayee = result.merchantOrPayee,
                                                        accountOrCard = result.accountOrCard,
                                                        timestamp = System.currentTimeMillis(),
                                                        transactionType = "DEBIT",
                                                        matchedType = result.matchedType,
                                                        matchedTargetId = result.matchedTargetId,
                                                        matchedTargetName = result.matchedTargetName,
                                                        inferredCategory = result.inferredCategory.ifBlank { "Other" },
                                                        confidence = 1.0f,
                                                        status = "PENDING"
                                                    )
                                                    val feedback = SmsTransactionProcessor.recordAndCommitTransaction(context, detected)
                                                    isLoggingPayment = false
                                                    onSuccess("✅ $feedback")
                                                    onDismiss()
                                                } catch (e: Exception) {
                                                    isLoggingPayment = false
                                                    statusMessage = "Error recording: ${e.message}"
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isLoggingPayment,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ObsidianTokens.AccentMint,
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier.weight(1.3f).testTag("direct_log_payment_button")
                                ) {
                                    if (isLoggingPayment) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        val btnLabel = when (result.matchedType) {
                                            "BILL" -> "Pay Bill Now"
                                            "SUBSCRIPTION" -> "Renew Sub Now"
                                            else -> "Log Expense"
                                        }
                                        Text(btnLabel, maxLines = 1, fontWeight = FontWeight.Bold)
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            try {
                                                SmsTransactionProcessor.processIncomingSms(
                                                    context = context,
                                                    sender = senderText.trim(),
                                                    messageText = messageText.trim(),
                                                    skipDedup = true
                                                )
                                                onSuccess("1-Tap Notification posted to status bar!")
                                                onDismiss()
                                            } catch (e: Exception) {
                                                statusMessage = "Error: ${e.message}"
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Post Alert", maxLines = 1, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                if (statusMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = statusMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
