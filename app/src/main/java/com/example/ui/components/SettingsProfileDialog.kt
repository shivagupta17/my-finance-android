package com.example.ui.components

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.sms.GeminiSmsParser
import com.example.sms.SecureApiKeyStore
import com.example.ui.theme.ObsidianTokens
import kotlinx.coroutines.launch

@Composable
fun SettingsProfileDialog(
    userName: String,
    themeMode: String,
    sharedPrefs: SharedPreferences,
    isSmsDetectionEnabled: Boolean,
    hasSmsPermission: Boolean,
    onThemeModeChanged: (String) -> Unit,
    onSmsDetectionToggled: (Boolean) -> Unit,
    onRequestSmsPermission: () -> Unit,
    onOpenScanSms: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onRequestClearAllData: () -> Unit,
    onSaveProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var tempName by remember { mutableStateOf(userName) }
    var tempSnooze by remember { mutableStateOf(sharedPrefs.getInt("snooze_hours", 1).toString()) }
    var tempApiKey by remember { mutableStateOf(SecureApiKeyStore.getApiKey(context)) }
    var tempParsingMode by remember {
        mutableStateOf(sharedPrefs.getString("sms_parsing_mode", "HYBRID") ?: "HYBRID")
    }
    var isApiKeyVisible by remember { mutableStateOf(false) }
    var apiKeyValidationStatus by remember { mutableStateOf<String?>(null) }
    var isValidatingApiKey by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .testTag("edit_dialog")
            .fillMaxWidth(0.94f)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(vertical = 12.dp),
        title = {
            Text(
                text = "Settings & Profile",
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
                    text = "Update your profile name and alert snooze settings below.",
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

                OutlinedTextField(
                    value = tempSnooze,
                    onValueChange = {
                        tempSnooze = it
                        if (errorText != null && it.isNotBlank()) {
                            errorText = null
                        }
                    },
                    label = { Text("Notification Snooze (Hours)") },
                    placeholder = { Text("e.g. 1") },
                    singleLine = true,
                    isError = errorText != null && (tempSnooze.toIntOrNull() == null || (tempSnooze.toIntOrNull() ?: 1) <= 0),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .testTag("profile_snooze_input")
                )

                if (errorText != null) {
                    Text(
                        text = errorText ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Appearance & Theme",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple("dark", "Dark", Icons.Default.DarkMode),
                        Triple("light", "Light", Icons.Default.LightMode),
                        Triple("system", "System", Icons.Default.BrightnessAuto)
                    ).forEach { (mode, label, icon) ->
                        val isSelected = themeMode == mode
                        FilterChip(
                            selected = isSelected,
                            onClick = { onThemeModeChanged(mode) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("theme_chip_$mode")
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Backup & Restore",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onExportBackup,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_data_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Upload,
                            contentDescription = "Export backup",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export", maxLines = 1)
                    }

                    Button(
                        onClick = onImportBackup,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_data_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Import backup",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import", maxLines = 1)
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Smart SMS Transaction Detection",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )

                Text(
                    text = "Parses bank debit SMS to match upcoming bills, subscriptions, or log expenses with 1-tap approval.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Auto-detect from SMS",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Switch(
                        checked = isSmsDetectionEnabled,
                        onCheckedChange = onSmsDetectionToggled,
                        modifier = Modifier.testTag("sms_detection_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (!hasSmsPermission) {
                                onRequestSmsPermission()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasSmsPermission) MaterialTheme.colorScheme.surfaceVariant else ObsidianTokens.AccentMint,
                            contentColor = if (hasSmsPermission) ObsidianTokens.AccentMint else Color.Black
                        ),
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("grant_sms_permission_button")
                    ) {
                        Icon(
                            imageVector = if (hasSmsPermission) Icons.Default.CheckCircle else Icons.Default.Security,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (hasSmsPermission) "Access Active" else "Grant Access",
                            maxLines = 1,
                            fontSize = 12.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenScanSms,
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("open_scan_sms_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inbox,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Scan & Import SMS", maxLines = 1, fontSize = 12.sp)
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SMS Parsing Engine",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    val isConfigured = tempApiKey.trim().isNotBlank()
                    val badgeText = when (tempParsingMode) {
                        "RULE_BASED" -> "⚪ Offline Mode"
                        "GEMINI_AI" -> if (isConfigured) "🟢 Gemini AI" else "⚠️ Key Required"
                        else -> if (isConfigured) "🟢 Hybrid (AI + Offline)" else "🟡 Hybrid (Local Active)"
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(
                                if (tempParsingMode == "GEMINI_AI" && !isConfigured) MaterialTheme.colorScheme.errorContainer
                                else if (isConfigured || tempParsingMode == "RULE_BASED") ObsidianTokens.AccentMint.copy(alpha = 0.2f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = ObsidianTokens.MicroLabel.copy(
                                color = if (tempParsingMode == "GEMINI_AI" && !isConfigured) MaterialTheme.colorScheme.error
                                else if (isConfigured || tempParsingMode == "RULE_BASED") ObsidianTokens.AccentMint
                                else ObsidianTokens.TextMuted,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple("HYBRID", "Hybrid", "AI + Local"),
                        Triple("GEMINI_AI", "Gemini AI", "Cloud AI"),
                        Triple("RULE_BASED", "Rule-Based", "100% Offline")
                    ).forEach { (mode, title, subtitle) ->
                        val isSelected = tempParsingMode == mode
                        FilterChip(
                            selected = isSelected,
                            onClick = { tempParsingMode = mode },
                            label = {
                                Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        ),
                                        maxLines = 1
                                    )
                                    Text(
                                        text = subtitle,
                                        style = ObsidianTokens.MicroLabel.copy(fontSize = 9.sp),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else ObsidianTokens.TextMuted,
                                        maxLines = 1
                                    )
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("parsing_mode_$mode")
                        )
                    }
                }

                val modeDescription = when (tempParsingMode) {
                    "RULE_BASED" -> "Uses on-device regex patterns & local heuristics only. Zero network requests, 100% private and offline."
                    "GEMINI_AI" -> "Uses Google Gemini AI exclusively for deep contextual parsing and payee recognition. Requires an active API key."
                    else -> "Recommended: Uses Gemini AI first for highest precision, with automatic offline heuristic fallback if disconnected."
                }

                Text(
                    text = modeDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)
                )

                OutlinedTextField(
                    value = tempApiKey,
                    onValueChange = {
                        tempApiKey = it
                        apiKeyValidationStatus = null
                    },
                    label = { Text("Gemini API Key") },
                    placeholder = { Text("AIzaSy...") },
                    singleLine = true,
                    visualTransformation = if (isApiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = ObsidianTokens.AccentMint,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (tempApiKey.isNotEmpty()) {
                                IconButton(onClick = {
                                    tempApiKey = ""
                                    apiKeyValidationStatus = null
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Clear API key",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(onClick = { isApiKeyVisible = !isApiKeyVisible }) {
                                Icon(
                                    imageVector = if (isApiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (isApiKeyVisible) "Hide API key" else "Show API key",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gemini_api_key_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (tempApiKey.isNotBlank() && !isValidatingApiKey) {
                                isValidatingApiKey = true
                                apiKeyValidationStatus = "Testing connection to Gemini AI..."
                                coroutineScope.launch {
                                    val result = GeminiSmsParser.validateApiKey(tempApiKey)
                                    isValidatingApiKey = false
                                    apiKeyValidationStatus = if (result.isSuccess) {
                                        "SUCCESS: ${result.getOrNull()}"
                                    } else {
                                        "ERROR: ${result.exceptionOrNull()?.message ?: "Unknown error"}"
                                    }
                                }
                            }
                        },
                        enabled = tempApiKey.isNotBlank() && !isValidatingApiKey,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_gemini_key_button")
                    ) {
                        if (isValidatingApiKey) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Testing...", fontSize = 12.sp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Test Key", fontSize = 12.sp)
                        }
                    }

                    if (tempApiKey.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                tempApiKey = ""
                                apiKeyValidationStatus = null
                                SecureApiKeyStore.clearApiKey(context)
                                Toast.makeText(
                                    context,
                                    "API Key removed. Switched to offline parser.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("clear_gemini_key_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remove Key", fontSize = 12.sp)
                        }
                    }
                }

                if (apiKeyValidationStatus != null) {
                    val isSuccess = apiKeyValidationStatus!!.startsWith("SUCCESS")
                    Text(
                        text = apiKeyValidationStatus!!,
                        color = if (isSuccess) ObsidianTokens.AccentMint else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                Text(
                    text = "Get your free API key at aistudio.google.com. Stored encrypted on this device and excluded from cloud backups.",
                    style = ObsidianTokens.MicroLabel.copy(
                        color = ObsidianTokens.TextMuted,
                        fontSize = 10.sp
                    ),
                    modifier = Modifier.padding(top = 4.dp)
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Danger Zone",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Button(
                    onClick = onRequestClearAllData,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clear_all_data_button")
                ) {
                    Text("Clear All Data")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val snoozeInt = tempSnooze.toIntOrNull()
                    if (tempName.trim().isBlank()) {
                        errorText = "Name cannot be empty!"
                    } else if (snoozeInt == null || snoozeInt <= 0) {
                        errorText = "Snooze hours must be a positive integer!"
                    } else {
                        val savedName = tempName.trim()
                        val savedKey = tempApiKey.trim()
                        sharedPrefs.edit()
                            .putString("user_name", savedName)
                            .putInt("snooze_hours", snoozeInt)
                            .putString("sms_parsing_mode", tempParsingMode)
                            .remove("gemini_api_key")
                            .apply()
                        if (savedKey.isBlank()) {
                            SecureApiKeyStore.clearApiKey(context)
                        } else {
                            SecureApiKeyStore.saveApiKey(context, savedKey)
                        }
                        onSaveProfile(savedName)
                    }
                },
                modifier = Modifier.testTag("edit_save_button")
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("edit_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
