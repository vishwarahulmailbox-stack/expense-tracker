@file:OptIn(ExperimentalMaterial3Api::class)

package com.expensetracker.sms.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expensetracker.sms.Account
import com.expensetracker.sms.AcctType
import com.expensetracker.sms.Goal
import com.expensetracker.sms.Insights
import com.expensetracker.sms.RecurringSuggestion
import com.expensetracker.sms.Txn
import com.expensetracker.sms.fmt
import com.expensetracker.sms.toLocalDate
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// ------------------------------------------------------------ budget rollover

@Composable
fun RolloverCard(on: Boolean, carry: Double, onChange: (Boolean) -> Unit) {
    AppCard(padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Autorenew, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Carry over what's left", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (on && carry > 0) "${fmt(carry)} from last month added to this month's budget"
                    else "Unspent budget from last month is added to this month",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = on, onCheckedChange = onChange)
        }
    }
}

// ------------------------------------------------------------ saving goals

@Composable
fun GoalsSection(goals: List<Goal>, onSave: (Goal) -> Unit, onAdd: (Goal, Double) -> Unit, onDelete: (Goal) -> Unit) {
    var editing by remember { mutableStateOf<Goal?>(null) }
    var adding by remember { mutableStateOf<Goal?>(null) }
    Column {
        SectionHeader("Saving goals", "+ New", { editing = Goal(name = "", target = 0.0) })
        if (goals.isEmpty()) {
            AppCard(onClick = { editing = Goal(name = "", target = 0.0) }, padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadgeIcon(Icons.Rounded.Flag)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Save for something", style = MaterialTheme.typography.titleSmall)
                        Text("A trip, a phone, an emergency fund. Add money as you put it aside.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            AppCard(padding = PaddingValues(vertical = 4.dp)) {
                goals.forEachIndexed { i, g ->
                    Column(Modifier.fillMaxWidth().clickable { editing = g }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(g.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${fmt(g.saved)} / ${fmt(g.target)}", style = MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.height(6.dp))
                        ThinProgress(g.progress, if (g.progress >= 1.0) AppColors.income else MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(goalHint(g), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            TextButton(onClick = { adding = g }) { Text("Add money") }
                        }
                    }
                    if (i < goals.lastIndex) RowDivider()
                }
            }
        }
    }
    editing?.let { g ->
        GoalDialog(g, onDismiss = { editing = null }, onDelete = if (g.id != 0L) ({ editing = null; onDelete(g) }) else null) { onSave(it); editing = null }
    }
    adding?.let { g ->
        AmountDialog("Add to ${g.name}", "Money you put aside for this goal. Use a minus to take some out.", allowNegative = true, onDismiss = { adding = null }) {
            onAdd(g, it); adding = null
        }
    }
}

private fun goalHint(g: Goal): String {
    val left = (g.target - g.saved).coerceAtLeast(0.0)
    if (left <= 0) return "Reached!"
    val d = g.deadline ?: return "${fmt(left)} to go"
    val months = ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), d.withDayOfMonth(1)).coerceAtLeast(1)
    return "${fmt(left)} to go · ${fmt(Math.ceil(left / months))}/month till ${d.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)} ${d.year}"
}

@Composable
private fun IconBadgeIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun GoalDialog(g: Goal, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Goal) -> Unit) {
    var name by remember { mutableStateOf(g.name) }
    var target by remember { mutableStateOf(if (g.target > 0) g.target.toLong().toString() else "") }
    var months by remember { mutableStateOf(g.deadline?.let { ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), it.withDayOfMonth(1)).toString() } ?: "") }
    val t = target.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (g.id == 0L) "New saving goal" else "Edit goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Goal") }, placeholder = { Text("Goa trip") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(target, { v -> target = v.filter { it.isDigit() } }, label = { Text("Target amount") }, prefix = { Text("₹ ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(months, { v -> months = v.filter { it.isDigit() }.take(3) }, label = { Text("In how many months? (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && (t ?: 0.0) > 0, onClick = {
                onSave(g.copy(name = name.trim(), target = t ?: 0.0, deadline = months.toLongOrNull()?.takeIf { it > 0 }?.let { LocalDate.now().plusMonths(it) }))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun AmountDialog(title: String, text: String, allowNegative: Boolean = false, initial: Double? = null, onDismiss: () -> Unit, onOk: (Double) -> Unit) {
    var v by remember { mutableStateOf(initial?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: "") }
    val num = v.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    v, { s -> v = s.filter { it.isDigit() || it == '.' || (allowNegative && it == '-') } },
                    prefix = { Text("₹ ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (allowNegative) KeyboardType.Text else KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(enabled = num != null, onClick = { onOk(num ?: 0.0) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ------------------------------------------------------------ net worth + cash

/** Money in banks and cash, minus what you owe on cards and loans (amounts you entered). */
@Composable
fun NetWorthCard(accounts: List<Account>, cash: Double?) {
    val shown = accounts.filter { !it.hidden }
    val assets = shown.filter { it.type == AcctType.BANK || it.type == AcctType.WALLET }.sumOf { it.manualBalance ?: it.balance ?: 0.0 } + (cash ?: 0.0)
    val owed = shown.filter { it.type == AcctType.CREDIT_CARD || it.type == AcctType.LOAN }.sumOf { it.manualBalance ?: 0.0 }
    val missing = shown.count { (it.type == AcctType.CREDIT_CARD || it.type == AcctType.LOAN) && it.manualBalance == null }
    AppCard(padding = PaddingValues(14.dp)) {
        Text("Net worth", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(incomeAmount(assets - owed), style = MoneyStyle)
        Spacer(Modifier.height(6.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Text("You have", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(incomeAmount(assets), style = MaterialTheme.typography.titleSmall, color = AppColors.income)
            }
            Column(Modifier.weight(1f)) {
                Text("You owe", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(fmt(owed), style = MaterialTheme.typography.titleSmall, color = AppColors.danger)
            }
        }
        if (missing > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Add what you owe on $missing card${if (missing == 1) "" else "s"}/loan${if (missing == 1) "" else "s"}: tap it below → Amount owed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun CashCard(cash: Double, onSet: (Double) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    AppCard(onClick = { editing = true }, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AccountBalanceWallet, null, tint = AppColors.income)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Cash in hand", style = MaterialTheme.typography.titleSmall)
                Text("ATM withdrawals in, cash spends out · tap to correct", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(fmt(cash), style = MaterialTheme.typography.titleMedium, color = if (cash < 0) AppColors.danger else MaterialTheme.colorScheme.onSurface)
        }
    }
    if (editing) {
        AmountDialog("Cash in hand", "How much cash do you have right now?", initial = cash.coerceAtLeast(0.0), onDismiss = { editing = false }) { onSet(it); editing = false }
    }
}

// ------------------------------------------------------------ subscriptions

@Composable
fun SubscriptionsCard(subs: List<RecurringSuggestion>, onOpen: () -> Unit) {
    if (subs.isEmpty()) return
    val monthly = subs.sumOf { it.amount }
    AppCard(onClick = onOpen, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Subscriptions, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Subscriptions & regular payments", style = MaterialTheme.typography.titleSmall)
                Text("${subs.size} found · ${fmt(monthly)}/month · ${fmt(monthly * 12)}/year", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SubscriptionsScreen(subs: List<RecurringSuggestion>, all: List<Txn>, onTxn: (Txn) -> Unit) {
    val monthly = subs.sumOf { it.amount }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AppCard(padding = PaddingValues(14.dp)) {
                Text("Every month", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(fmt(monthly), style = MoneyStyle)
                Text("That's ${fmt(monthly * 12)} a year. Not using one? Cancel it in its own app or website.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (subs.isEmpty()) {
            item { AppCard { EmptyState(Icons.Rounded.Subscriptions, "Nothing regular yet", "Payments that repeat every month show up here after 2–3 months.") } }
        } else {
            item {
                AppCard(padding = PaddingValues(vertical = 4.dp)) {
                    subs.sortedByDescending { it.amount }.forEachIndexed { i, r ->
                        val last = all.filter { it.isDebit && Insights.merchantKey(it.merchant) == r.key }.maxByOrNull { it.timestamp }
                        val ago = last?.let { ChronoUnit.DAYS.between(toLocalDate(it.timestamp), LocalDate.now()) }
                        Row(
                            Modifier.fillMaxWidth().clickable { last?.let(onTxn) }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CategoryBadge(r.category, 38.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${r.months} months in a row" + (ago?.let { " · last paid $it day${if (it == 1L) "" else "s"} ago" } ?: "") + if (r.autopay) " · autopay" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(fmt(r.amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("${fmt(r.amount * 12)}/yr", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (i < subs.lastIndex) RowDivider()
                    }
                }
            }
        }
    }
}
