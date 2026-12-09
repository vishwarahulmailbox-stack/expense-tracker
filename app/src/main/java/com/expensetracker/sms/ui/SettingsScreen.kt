@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.expensetracker.sms.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Switch
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.Surface
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.RadioButton
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.expensetracker.sms.BuildConfig

@Composable
fun SettingsScreen(
    onRescan: (days: Int) -> Unit,
    onExport: () -> Unit,
    onClearAll: () -> Unit,
    onPrivacy: () -> Unit,
    onOpenCategories: () -> Unit = {},
    myNames: String = "",
    onSaveNames: (String) -> Unit = {},
    onDetectSelf: () -> Unit = {},
    onOpenSkipped: () -> Unit = {},
    aiCorrections: Int = 0,
    onResetAi: () -> Unit = {},
    hideIncome: Boolean = true,
    onHideIncome: (Boolean) -> Unit = {},
    dailyOn: Boolean = true,
    dailyMinutes: Int = 21 * 60,
    onDailySummary: (Boolean, Int) -> Unit = { _, _ -> },
    onBackup: (android.net.Uri, String) -> Unit = { _, _ -> },
    onRestore: (android.net.Uri, String) -> Unit = { _, _ -> },
    cashWallet: Boolean = false,
    onCashWallet: (Boolean) -> Unit = {},
    hideInRecents: Boolean = false,
    onHideInRecents: (Boolean) -> Unit = {},
    appLock: Boolean = false,
    onAppLock: (Boolean) -> Unit = {},
    sample: Boolean = false,
    onRemoveSample: () -> Unit = {},
) {
    // Backup: password first, then where to save. Restore: pick the file, then its password.
    var backupPw by remember { mutableStateOf<String?>(null) }
    var askBackupPw by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> val pw = backupPw; backupPw = null; if (uri != null && pw != null) onBackup(uri, pw) }
    val openFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) restoreUri = uri }
    var pickTime by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var pickScan by remember { mutableStateOf(false) }
    var editNames by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { AiPrivacyCard(aiCorrections, onResetAi) }
        item {
            SettingsGroup("Privacy") {
                Row(
                    Modifier.fillMaxWidth().clickable { onHideIncome(!hideIncome) }.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Hide income", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Show income only after your phone's PIN, pattern or fingerprint. Locks again when you leave the app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = hideIncome, onCheckedChange = { onHideIncome(it) })
                }
            }
        }
        item {
            SettingsGroup("Categories & detection") {
                SettingsRow(Icons.Rounded.Category, "Categories", "Create your own, change icons and colours", onClick = onOpenCategories)
                Divider()
                SettingsRow(
                    Icons.Rounded.Badge, "Your name for self transfers",
                    myNames.ifBlank { "Add the name on your bank accounts" },
                    onClick = { editNames = true },
                )
                Divider()
                SettingsRow(Icons.Rounded.SyncAlt, "Find self transfers", "Mark money moved between your own accounts", onClick = onDetectSelf)
            }
        }
        item {
            SettingsGroup("Data") {
                SettingsRow(Icons.Rounded.Refresh, "Scan SMS again", "Look for missed transactions: last 3 months up to everything", onClick = { pickScan = true })
                Divider()
                SettingsRow(Icons.Rounded.MarkEmailUnread, "Skipped messages", "Money SMS that weren't counted, and why", onClick = onOpenSkipped)
                Divider()
                SettingsRow(Icons.Rounded.FileDownload, "Export data", "CSV of any period, with SMS text if you want", onClick = onExport)
                Divider()
                SettingsRow(Icons.Rounded.Save, "Back up everything", "Password-protected file: save it to Drive or Downloads", onClick = { askBackupPw = true })
                Divider()
                SettingsRow(Icons.Rounded.SettingsBackupRestore, "Restore from backup", "Bring back your data on a new phone or after reinstalling", onClick = { openFile.launch(arrayOf("*/*")) })
                Divider()
                SettingsRow(
                    Icons.Rounded.DeleteForever, "Delete all data", "Remove all transactions, budgets and rules",
                    tint = MaterialTheme.colorScheme.error, onClick = { confirmClear = true },
                )
            }
        }
        if (sample) item {
            SettingsGroup("Sample data") {
                SettingsRow(Icons.Rounded.DeleteForever, "Remove sample data", "You're looking at made-up transactions. Remove them and read your SMS", onClick = onRemoveSample)
            }
        }
        item {
            SettingsGroup("Security") {
                SwitchRow(Icons.Rounded.Lock, "App lock", if (appLock) "Asks for your phone's screen lock when you open the app" else "Off", appLock, onAppLock)
                SwitchRow(
                    Icons.Rounded.VisibilityOff, "Hide in recent apps",
                    if (hideInRecents) "Blank preview in the app switcher; screenshots are blocked" else "Off",
                    hideInRecents, onHideInRecents,
                )
            }
        }
        item {
            SettingsGroup("Tracking") {
                SwitchRow(
                    Icons.Rounded.Payments, "Track cash as a wallet",
                    if (cashWallet) "ATM withdrawals go to cash in hand; cash you add by hand is the spending" else "ATM withdrawals count as spending",
                    cashWallet, onCashWallet,
                )
            }
        }
        item {
            SettingsGroup("Notifications") {
                // Daily summary: on/off switch + the time it arrives.
                Row(
                    Modifier.fillMaxWidth().clickable { onDailySummary(!dailyOn, dailyMinutes) }.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Schedule, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Daily spending summary", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (dailyOn) "Every day at ${timeLabel(dailyMinutes)}: what you spent today" else "Off",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = dailyOn, onCheckedChange = { onDailySummary(it, dailyMinutes) })
                }
                if (dailyOn) {
                    SettingsRow(Icons.Rounded.AccessTime, "Summary time", timeLabel(dailyMinutes)) { pickTime = true }
                }
                SettingsRow(Icons.Rounded.Notifications, "Notification settings", "New transactions and budget alerts") {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
        item {
            SettingsGroup("About") {
                var pickLang by remember { mutableStateOf(false) }
                SettingsRow(Icons.Rounded.Translate, "Language", if (AppLang.code.value == "hi") "हिन्दी" else "English") { pickLang = true }
                if (pickLang) {
                    AlertDialog(
                        onDismissRequest = { pickLang = false },
                        title = { Text("Language") },
                        text = {
                            Column {
                                listOf("en" to "English", "hi" to "हिन्दी (Hindi)").forEach { (c, label) ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { AppLang.set(ctx, c); pickLang = false }.padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(selected = AppLang.code.value == c, onClick = { AppLang.set(ctx, c); pickLang = false })
                                        Spacer(Modifier.width(8.dp))
                                        Text(label)
                                    }
                                }
                            }
                        },
                        confirmButton = {},
                    )
                }
                Divider()
                SettingsRow(Icons.Rounded.Policy, "Privacy policy", null, onClick = onPrivacy)
                Divider()
                SettingsRow(Icons.Rounded.Info, "Version", BuildConfig.VERSION_NAME, showArrow = false, onClick = {})
            }
        }
    }

    if (editNames) {
        var text by remember { mutableStateOf(myNames) }
        AlertDialog(
            onDismissRequest = { editNames = false },
            icon = { Icon(Icons.Rounded.Badge, null) },
            title = { Text("Your name") },
            text = {
                Column {
                    Text(
                        "Transfers to or from this name (e.g. IMPS to your other bank) are marked as self transfers and not counted. " +
                            "Write it as banks show it. Separate multiple names with commas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text("e.g. Rahul Vishwa, R Vishwa") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { editNames = false; onSaveNames(text) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editNames = false }) { Text("Cancel") } },
        )
    }

    if (askBackupPw) {
        PasswordDialog(
            title = "Protect your backup",
            text = "Choose a password for the backup file. You'll need it to restore. It can't be recovered if you forget it.",
            confirmTwice = true,
            action = "Choose where to save",
            onDismiss = { askBackupPw = false },
        ) { pw ->
            askBackupPw = false
            backupPw = pw
            saveFile.launch("expense-tracker-backup-${java.time.LocalDate.now()}.etbackup")
        }
    }
    restoreUri?.let { uri ->
        PasswordDialog(
            title = "Restore backup",
            text = "This replaces all data in the app with the backup. Enter the backup's password.",
            confirmTwice = false,
            action = "Restore",
            onDismiss = { restoreUri = null },
        ) { pw -> restoreUri = null; onRestore(uri, pw) }
    }

    if (pickTime) {
        val state = rememberTimePickerState(initialHour = dailyMinutes / 60, initialMinute = dailyMinutes % 60, is24Hour = false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text("Daily summary time") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = { pickTime = false; onDailySummary(true, state.hour * 60 + state.minute) }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
        )
    }

    if (pickScan) {
        AlertDialog(
            onDismissRequest = { pickScan = false },
            icon = { Icon(Icons.Rounded.Refresh, null) },
            title = { Text("Scan how far back?") },
            text = {
                Column {
                    Text(
                        "Already saved transactions aren't added twice. Longer periods take a bit more time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    listOf("Last 3 months" to 92, "Last 6 months" to 183, "Last 12 months" to 366, "Everything on this phone" to 3650).forEach { (label, d) ->
                        TextButton(onClick = { pickScan = false; onRescan(d) }, modifier = Modifier.fillMaxWidth()) {
                            Text(label, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickScan = false }) { Text("Cancel") } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            icon = { Icon(Icons.Rounded.DeleteForever, null) },
            title = { Text("Delete all data?") },
            text = { Text("All transactions, budgets and category rules will be removed from this phone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClearAll() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        AppCard(padding = PaddingValues(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    showArrow: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showArrow) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    text: String,
    confirmTwice: Boolean,
    action: String,
    onDismiss: () -> Unit,
    onOk: (String) -> Unit,
) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val tooShort = pw.length < 6
    val mismatch = confirmTwice && pw2.isNotEmpty() && pw != pw2
    val ok = !tooShort && (!confirmTwice || pw == pw2)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, null) },
        title = { Text(title) },
        text = {
            Column {
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pw, onValueChange = { pw = it }, singleLine = true,
                    label = { Text("Password") },
                    supportingText = { if (pw.isNotEmpty() && tooShort) Text("At least 6 characters") },
                    isError = pw.isNotEmpty() && tooShort,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirmTwice) {
                    OutlinedTextField(
                        value = pw2, onValueChange = { pw2 = it }, singleLine = true,
                        label = { Text("Same password again") },
                        supportingText = { if (mismatch) Text("Passwords don't match") },
                        isError = mismatch,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(pw) }, enabled = ok) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun timeLabel(minutes: Int): String =
    java.time.LocalTime.of(minutes / 60, minutes % 60).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))

/** Full-screen, readable privacy policy: headings, normal-size text, scrolls. */
@Composable
fun PrivacyDialog(onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Close") }
                    Text("Privacy policy", style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    PRIVACY_POLICY.trim().split("\n\n").forEachIndexed { i, para ->
                        val lines = para.split("\n")
                        when {
                            i == 0 -> Text(para, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            lines.size > 1 && lines[0].length < 40 -> {
                                Text(lines[0], style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                                Text(lines.drop(1).joinToString(" "), style = MaterialTheme.typography.bodyMedium)
                            }
                            else -> Text(para, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
internal fun SwitchRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
