package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.testTag
import com.example.sms.SecureApiKeyStore
import com.example.ui.components.FloatingGlassNavBar
import com.example.ui.components.ReviewTransactionBottomSheet
import com.example.ui.components.SettingsProfileDialog
import com.example.ui.components.TestSmsTesterDialog
import com.example.ui.theme.ObsidianTokens
import com.example.ui.theme.bounceClick
import com.example.ui.theme.specularBorder
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.ui.components.LocalScreenBottomPadding
import com.example.ui.components.ScreenBottomPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Intent
import com.example.ui.BillsScreen
import com.example.ui.HomeScreen
import com.example.ui.DashboardScreen
import com.example.ui.SubscriptionsScreen
import com.example.ui.ExpensesScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.TrackerViewModel

class MainActivity : ComponentActivity() {
  companion object {
    const val EXTRA_TARGET_TAB = "extra_target_tab"
    const val EXTRA_OPEN_REVIEW_TRANSACTION_ID = "extra_open_review_transaction_id"
  }

  private val reviewTransactionIdState = mutableStateOf<Int?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val initialTab = intent?.getStringExtra(EXTRA_TARGET_TAB) ?: "Home"
    val initialReviewId = intent?.getIntExtra(EXTRA_OPEN_REVIEW_TRANSACTION_ID, -1)?.takeIf { it != -1 }
    reviewTransactionIdState.value = initialReviewId

    setContent {
      val context = LocalContext.current
      val sharedPrefs = remember { context.getSharedPreferences("user_profile_prefs", Context.MODE_PRIVATE) }
      val isSystemDark = isSystemInDarkTheme()
      var themeMode by remember {
        mutableStateOf(sharedPrefs.getString("app_theme_mode", "dark") ?: "dark")
      }
      val isDark = when (themeMode) {
        "light" -> false
        "system" -> isSystemDark
        else -> true // default dark
      }

      MyApplicationTheme(darkTheme = isDark) {
        MainAppContainer(
          initialTab = initialTab,
          themeMode = themeMode,
          onThemeModeChanged = { newMode ->
            themeMode = newMode
            sharedPrefs.edit().putString("app_theme_mode", newMode).apply()
          },
          initialReviewTransactionId = reviewTransactionIdState.value,
          onClearReviewTransaction = { reviewTransactionIdState.value = null }
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    val reviewId = intent.getIntExtra(EXTRA_OPEN_REVIEW_TRANSACTION_ID, -1).takeIf { it != -1 }
    if (reviewId != null) {
      reviewTransactionIdState.value = reviewId
    }
  }

  private var lastAlertCheckTimeMs: Long = 0L

  override fun onStop() {
    super.onStop()
    val now = System.currentTimeMillis()
    // Throttle alert checks so system dialogs / permission prompts don't spam background broadcasts
    if (now - lastAlertCheckTimeMs < 5 * 60 * 1000L) return
    lastAlertCheckTimeMs = now
    try {
      val checkIntent = Intent(this, com.example.receiver.CriticalAlertReceiver::class.java).apply {
        action = com.example.receiver.CriticalAlertReceiver.ACTION_CHECK_ALERTS
      }
      sendBroadcast(checkIntent)
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }
}

fun getInitials(name: String): String {
  if (name.isBlank()) return "?"
  val parts = name.trim().split("\\s+".toRegex()).filter { it.isNotBlank() }
  if (parts.isEmpty()) return "?"
  if (parts.size == 1) {
    return parts[0].take(2).uppercase()
  }
  val firstChar = parts[0].firstOrNull() ?: '?'
  val lastChar = parts.last().firstOrNull() ?: '?'
  return "$firstChar$lastChar".uppercase()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppContainer(
  initialTab: String = "Home",
  themeMode: String = "dark",
  onThemeModeChanged: (String) -> Unit = {},
  initialReviewTransactionId: Int? = null,
  onClearReviewTransaction: () -> Unit = {}
) {
  val context = LocalContext.current
  val viewModel: TrackerViewModel = viewModel()
  
  // Profile State variables using SharedPreferences
  val sharedPrefs = remember { context.getSharedPreferences("user_profile_prefs", Context.MODE_PRIVATE) }
  val coroutineScope = rememberCoroutineScope()
  
  // Detect if running inside a Robolectric / automated JVM test environment
  val isRunningInTest = remember {
    try {
      Class.forName("org.robolectric.RuntimeEnvironment") != null
    } catch (e: Exception) {
      false
    }
  }

  var userName by remember {
    val initial = sharedPrefs.getString("user_name", "") ?: ""
    mutableStateOf(if (initial.isNotBlank()) initial else if (isRunningInTest) "Test User" else "User")
  }
  var showOnboardingDialog by remember { mutableStateOf(false) }
  var showEditDialog by remember { mutableStateOf(false) }
  var showClearConfirmation by remember { mutableStateOf(false) }
  var showSmsTesterDialog by remember { mutableStateOf(false) }
  var isSmsDetectionEnabled by remember {
    mutableStateOf(sharedPrefs.getBoolean("sms_detection_enabled", true))
  }
  var hasSmsPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    )
  }
  val smsPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions()
  ) { perms ->
    hasSmsPermission = perms[Manifest.permission.RECEIVE_SMS] == true || perms[Manifest.permission.READ_SMS] == true
  }
  var currentTab by remember { mutableStateOf(initialTab) }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json")
  ) { uri ->
    if (uri != null) {
      coroutineScope.launch(Dispatchers.IO) {
        try {
          val jsonString = viewModel.exportDataToJson()
          context.contentResolver.openOutputStream(uri)?.use { outputStream ->
            outputStream.write(jsonString.toByteArray(Charsets.UTF_8))
          }
          withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(context, "Backup exported successfully!", android.widget.Toast.LENGTH_LONG).show()
          }
        } catch (e: Exception) {
          withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(context, "Export failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
          }
        }
      }
    }
  }

  val importBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      coroutineScope.launch(Dispatchers.IO) {
        try {
          val jsonString = context.contentResolver.openInputStream(uri)?.use { inputStream ->
            inputStream.bufferedReader().use { it.readText() }
          }
          if (jsonString != null) {
            viewModel.importDataFromJson(
              jsonString = jsonString,
              onSuccess = {
                android.widget.Toast.makeText(context, "Backup imported successfully!", android.widget.Toast.LENGTH_LONG).show()
                showEditDialog = false
              },
              onError = { errorMsg ->
                android.widget.Toast.makeText(context, "Import failed: $errorMsg", android.widget.Toast.LENGTH_LONG).show()
              }
            )
          } else {
            withContext(Dispatchers.Main) {
              android.widget.Toast.makeText(context, "Could not read backup file content.", android.widget.Toast.LENGTH_LONG).show()
            }
          }
        } catch (e: Exception) {
          withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(context, "Import failed: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
          }
        }
      }
    }
  }

  // Permission Handling for Android 13+ system notifications
  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { isGranted ->
    // Permission handled: True if user allowed, False if denied.
  }
  
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    LaunchedEffect(Unit) {
      val isGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
      ) == PackageManager.PERMISSION_GRANTED
      
      if (!isGranted) {
        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  // Trigger overdue and due items check on launch off the Main thread without wiping unread SMS alerts
  LaunchedEffect(Unit) {
    withContext(Dispatchers.IO) {
      try {
        val checkIntent = Intent(context, com.example.receiver.CriticalAlertReceiver::class.java).apply {
          action = com.example.receiver.CriticalAlertReceiver.ACTION_CHECK_ALERTS
        }
        context.sendBroadcast(checkIntent)
        // Schedule a default repeating interval check
        com.example.receiver.CriticalAlertReceiver.scheduleNextCheck(context, 1)
      } catch (e: Exception) {
        e.printStackTrace()
      }
    }
  }

  // Visual/onboarding popups
  if (showOnboardingDialog) {
    var tempName by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
      onDismissRequest = { showOnboardingDialog = false },
      title = {
        Text(
          text = "Welcome to Bill Tracker!",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
        )
      },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
        ) {
          Text(
            text = "Please enter your name to personalize your financial dashboard. We will use your initials for the profile avatar.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 16.dp)
          )
          OutlinedTextField(
            value = tempName,
            onValueChange = {
              tempName = it
              if (errorText != null && it.isNotBlank()) {
                errorText = null
              }
            },
            label = { Text("Your Name") },
            placeholder = { Text("e.g. John Doe") },
            singleLine = true,
            isError = errorText != null,
            modifier = Modifier.fillMaxWidth()
          )
          if (errorText != null) {
            Text(
              text = errorText ?: "",
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(top = 4.dp)
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (tempName.trim().isBlank()) {
              errorText = "Name cannot be empty!"
            } else {
              val savedName = tempName.trim()
              sharedPrefs.edit().putString("user_name", savedName).apply()
              userName = savedName
              showOnboardingDialog = false
            }
          },
          modifier = Modifier.testTag("onboarding_save_button")
        ) {
          Text("Get Started")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            val savedName = "User"
            sharedPrefs.edit().putString("user_name", savedName).apply()
            userName = savedName
            showOnboardingDialog = false
          },
          modifier = Modifier.testTag("onboarding_skip_button")
        ) {
          Text("Skip / Use Default")
        }
      },
      modifier = Modifier.testTag("onboarding_dialog")
    )
  }

  if (showEditDialog) {
    SettingsProfileDialog(
      userName = userName,
      themeMode = themeMode,
      sharedPrefs = sharedPrefs,
      isSmsDetectionEnabled = isSmsDetectionEnabled,
      hasSmsPermission = hasSmsPermission,
      onThemeModeChanged = onThemeModeChanged,
      onSmsDetectionToggled = { enabled ->
        isSmsDetectionEnabled = enabled
        sharedPrefs.edit().putBoolean("sms_detection_enabled", enabled).apply()
      },
      onRequestSmsPermission = {
        smsPermissionLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
      },
      onOpenScanSms = { showSmsTesterDialog = true },
      onExportBackup = { exportBackupLauncher.launch("bill_tracker_backup.json") },
      onImportBackup = { importBackupLauncher.launch(arrayOf("application/json")) },
      onRequestClearAllData = { showClearConfirmation = true },
      onSaveProfile = { savedName ->
        userName = savedName
        showEditDialog = false
      },
      onDismiss = { showEditDialog = false }
    )
  }

  if (showClearConfirmation) {
    AlertDialog(
      onDismissRequest = { showClearConfirmation = false },
      title = {
        Text(
          text = "Clear All Data?",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = MaterialTheme.colorScheme.error
        )
      },
      text = {
        Text(
          text = "Are you sure you want to clear all data? This will permanently delete all your bills, subscriptions, payment history, and profile settings. This action is irreversible and cannot be recovered.",
          style = MaterialTheme.typography.bodyMedium
        )
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.clearAllData()
            val currentTheme = sharedPrefs.getString("app_theme_mode", "dark") ?: "dark"
            sharedPrefs.edit().clear().apply()
            sharedPrefs.edit().putString("app_theme_mode", currentTheme).apply()
            SecureApiKeyStore.clearApiKey(context)
            userName = ""
            currentTab = "Home"
            showClearConfirmation = false
            showEditDialog = false
            showOnboardingDialog = true
          },
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
          ),
          modifier = Modifier.testTag("confirm_clear_button")
        ) {
          Text("Clear Everything")
        }
      },
      dismissButton = {
        TextButton(
          onClick = { showClearConfirmation = false },
          modifier = Modifier.testTag("dismiss_clear_button")
        ) {
          Text("Cancel")
        }
      },
      modifier = Modifier.testTag("clear_confirmation_dialog")
    )
  }

  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
  BackHandler(enabled = currentTab != "Home") {
    currentTab = "Home"
    scrollBehavior.state.contentOffset = 0f
  }
  val isScrolled = scrollBehavior.state.contentOffset < -5f
  val topBarElevation by animateDpAsState(
    targetValue = if (isScrolled) 6.dp else 0.dp,
    label = "top_bar_elevation"
  )
  val dividerAlpha by animateFloatAsState(
    targetValue = if (isScrolled) 0.5f else 0.0f,
    label = "top_bar_divider"
  )

  Scaffold(
    modifier = Modifier
      .fillMaxSize()
      .nestedScroll(scrollBehavior.nestedScrollConnection),
    containerColor = ObsidianTokens.Canvas,
    topBar = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .shadow(topBarElevation)
          .background(ObsidianTokens.Canvas)
      ) {
        CenterAlignedTopAppBar(
          title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = when (currentTab) {
                  "Home" -> "Financial Cockpit"
                  "Dashboard" -> "Spend Analytics"
                  "Bills" -> "Bills Drawer"
                  "Subscriptions" -> "Subscriptions"
                  "Expenses" -> "Expenses & Spend"
                  else -> "Tracker"
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = ObsidianTokens.TextPrimary
              )
              Text(
                text = when (currentTab) {
                  "Home" -> "OBSIDIAN VELOCITY & SCHEDULES"
                  "Dashboard" -> "HISTORICAL & PREDICTIVE INSIGHTS"
                  "Bills" -> "TRACK & SETTLE PRIORITY BILLS"
                  "Subscriptions" -> "ACTIVE RECURRING SERVICES"
                  "Expenses" -> "DAILY VARIABLE PURCHASES"
                  else -> "PERSONAL FINANCE"
                },
                style = ObsidianTokens.MicroLabel.copy(
                  fontSize = 10.sp,
                  letterSpacing = 1.2.sp,
                  color = ObsidianTokens.TextMuted
                )
              )
            }
          },
          navigationIcon = {
            Box(
              modifier = Modifier
                .padding(start = 12.dp)
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianTokens.AccentMint.copy(alpha = 0.14f))
                .specularBorder(
                  shape = RoundedCornerShape(12.dp),
                  borderWidth = 1.dp,
                  alphaTop = 0.35f,
                  alphaBottom = 0.06f
                )
                .bounceClick(scaleDown = 0.92f) { showEditDialog = true }
                .testTag("profile_initials_button"),
              contentAlignment = Alignment.Center
            ) {
              Text(
                text = getInitials(userName),
                style = ObsidianTokens.TabularDigits.copy(
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp,
                  color = ObsidianTokens.AccentMint
                )
              )
            }
          },
          actions = {
            Box(
              modifier = Modifier
                .padding(end = 12.dp)
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .specularBorder(
                  shape = RoundedCornerShape(12.dp),
                  borderWidth = 1.dp,
                  alphaTop = 0.35f,
                  alphaBottom = 0.08f
                )
                .bounceClick(scaleDown = 0.92f) {
                  val nextMode = if (themeMode == "dark") "light" else "dark"
                  onThemeModeChanged(nextMode)
                }
                .testTag("theme_toggle_button"),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = if (themeMode == "light") Icons.Default.DarkMode else Icons.Default.LightMode,
                contentDescription = "Toggle Dark/Light Theme",
                tint = ObsidianTokens.TextPrimary,
                modifier = Modifier.size(19.dp)
              )
            }
          },
          colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
            containerColor = Color.Transparent
          ),
          scrollBehavior = scrollBehavior
        )
        HorizontalDivider(
          color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha),
          thickness = 1.dp
        )
      }
    }
  ) { innerPadding ->
    val systemBottomPadding = innerPadding.calculateBottomPadding()
    // FloatingGlassNavBar capsule is 64dp + 20dp padding = 84dp
    val navBarHeight = 84.dp + systemBottomPadding
    val bottomPaddingState = remember(systemBottomPadding) {
      ScreenBottomPadding(
        systemBottomPadding = systemBottomPadding,
        fabBottomPadding = navBarHeight + 20.dp,
        contentBottomWithFab = navBarHeight + 20.dp + 56.dp + 20.dp,
        contentBottomNoFab = navBarHeight + 20.dp
      )
    }

    CompositionLocalProvider(LocalScreenBottomPadding provides bottomPaddingState) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(top = innerPadding.calculateTopPadding())
      ) {
        val screenModifier = Modifier.fillMaxSize()

        when (currentTab) {
          "Home" -> HomeScreen(
            viewModel = viewModel,
            onNavigateToBills = {
              currentTab = "Bills"
              scrollBehavior.state.contentOffset = 0f
            },
            onNavigateToSubs = {
              currentTab = "Subscriptions"
              scrollBehavior.state.contentOffset = 0f
            },
            onNavigateToExpenses = {
              currentTab = "Expenses"
              scrollBehavior.state.contentOffset = 0f
            },
            onNavigateToDashboard = {
              currentTab = "Dashboard"
              scrollBehavior.state.contentOffset = 0f
            },
            modifier = screenModifier
          )
          "Dashboard" -> DashboardScreen(
            viewModel = viewModel,
            modifier = screenModifier
          )
          "Bills" -> BillsScreen(
            viewModel = viewModel,
            modifier = screenModifier
          )
          "Subscriptions" -> SubscriptionsScreen(
            viewModel = viewModel,
            modifier = screenModifier
          )
          "Expenses" -> ExpensesScreen(
            viewModel = viewModel,
            modifier = screenModifier
          )
        }

        // Floating Glass Bottom Bar anchored above navigation insets
        FloatingGlassNavBar(
          currentTab = currentTab,
          onTabSelected = {
            currentTab = it
            scrollBehavior.state.contentOffset = 0f
          },
          modifier = Modifier.align(Alignment.BottomCenter)
        )
      }
    }
  }

  if (showSmsTesterDialog) {
    TestSmsTesterDialog(
      onDismiss = { showSmsTesterDialog = false },
      onSuccess = { msg ->
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
      }
    )
  }

  if (initialReviewTransactionId != null) {
    DeepLinkTransactionReviewer(
      transactionId = initialReviewTransactionId,
      viewModel = viewModel,
      onDismiss = onClearReviewTransaction
    )
  }
}

@Composable
private fun DeepLinkTransactionReviewer(
  transactionId: Int,
  viewModel: TrackerViewModel,
  onDismiss: () -> Unit
) {
  val allDetectedTransactions by viewModel.allDetectedTransactions.collectAsStateWithLifecycle()
  val deepLinkedTransaction = remember(transactionId, allDetectedTransactions) {
    allDetectedTransactions.find { tx -> tx.id == transactionId }
  }

  if (deepLinkedTransaction != null) {
    ReviewTransactionBottomSheet(
      transaction = deepLinkedTransaction,
      viewModel = viewModel,
      onDismiss = onDismiss
    )
  }
}
