package com.screentracker.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.AppEntity
import com.screentracker.data.AppGroupEntity
import com.screentracker.data.PolicyEntity
import com.screentracker.data.PolicyTarget
import com.screentracker.policy.PolicyRepository
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Exclusions, groups and daily limits. */
@Composable
fun AppsScreen(onOpenApp: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tracker = remember { ScreenTracker.get(context) }
    val policies = remember { PolicyRepository(tracker.db, tracker.settings) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { tracker.catalog.syncKnownApps() }
    val apps by tracker.db.apps().all().collectAsStateWithLifecycle(initialValue = emptyList())
    val groups by tracker.db.groups().all().collectAsStateWithLifecycle(initialValue = emptyList())
    val allPolicies by policies.all.collectAsStateWithLifecycle(initialValue = emptyList())
    var showSystem by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var limitFor by remember { mutableStateOf<Pair<PolicyTarget, String>?>(null) }
    var newGroup by remember { mutableStateOf(false) }

    val today = LocalDate.now().toString()
    fun limitOf(type: PolicyTarget, id: String): Int? = allPolicies
        .filter { it.targetType == type && it.targetId == id && it.effectiveFromDay <= today }
        .maxByOrNull { it.effectiveFromDay }?.dailyLimitMinutes
    fun pendingOf(type: PolicyTarget, id: String): PolicyEntity? = allPolicies
        .filter { it.targetType == type && it.targetId == id && it.effectiveFromDay > today }
        .maxByOrNull { it.effectiveFromDay }

    val visible = apps
        .filter { showSystem || !it.isSystem }
        .filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
        .sortedBy { it.label.lowercase() }

    LazyColumn(modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item {
            Text("Groups", style = MaterialTheme.typography.titleMedium)
        }
        items(groups, key = { "g" + it.id }) { g ->
            GroupRow(
                group = g,
                limit = limitOf(PolicyTarget.GROUP, g.id.toString()),
                onExcluded = { scope.launch { tracker.db.groups().upsert(g.copy(excluded = it)) } },
                onLimit = { limitFor = PolicyTarget.GROUP to g.id.toString() },
                onDelete = { scope.launch { tracker.db.groups().delete(g.id) } },
            )
        }
        item {
            TextButton(onClick = { newGroup = true }) { Text("Add group") }
            Spacer(Modifier.padding(4.dp))
            Text("Apps", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = showSystem, onClick = { showSystem = !showSystem }, label = { Text("Show background system components") })
            }
        }
        items(visible, key = { it.packageName }) { app ->
            AppSettingsRow(
                app = app,
                groups = groups,
                limit = limitOf(PolicyTarget.APP, app.packageName),
                pending = pendingOf(PolicyTarget.APP, app.packageName),
                onExcluded = { scope.launch { tracker.db.apps().setExcluded(app.packageName, it) } },
                onGroup = { scope.launch { tracker.db.apps().setGroup(app.packageName, it) } },
                onLimit = { limitFor = PolicyTarget.APP to app.packageName },
                onOpen = { onOpenApp(app.packageName) },
            )
            HorizontalDivider()
        }
    }

    limitFor?.let { (type, id) ->
        LimitDialog(
            current = limitOf(type, id),
            onDismiss = { limitFor = null },
            onSave = { minutes ->
                scope.launch { policies.setDailyLimit(type, id, minutes) }
                limitFor = null
            },
        )
    }
    if (newGroup) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newGroup = false },
            title = { Text("New group") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. Social") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { tracker.db.groups().upsert(AppGroupEntity(name = name.trim())) }
                    newGroup = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { newGroup = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun GroupRow(group: AppGroupEntity, limit: Int?, onExcluded: (Boolean) -> Unit, onLimit: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(group.name, style = MaterialTheme.typography.bodyLarge)
            Text(if (limit != null) "Limit ${limit} min/day" else "No limit", style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clickable(onClick = onLimit))
        }
        TextButton(onClick = onDelete) { Text("Delete") }
        Text("Excluded", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(4.dp))
        Switch(checked = group.excluded, onCheckedChange = onExcluded)
    }
}

@Composable
private fun AppSettingsRow(
    app: AppEntity,
    groups: List<AppGroupEntity>,
    limit: Int?,
    pending: PolicyEntity?,
    onExcluded: (Boolean) -> Unit,
    onGroup: (Long?) -> Unit,
    onLimit: () -> Unit,
    onOpen: () -> Unit,
) {
    var groupMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).clickable(onClick = onOpen))
            Text("Excluded", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(4.dp))
            Switch(checked = app.excluded, onCheckedChange = onExcluded)
        }
        Row {
            AssistChip(onClick = { groupMenu = true }, label = { Text(groups.firstOrNull { it.id == app.groupId }?.name ?: "No group") })
            DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                DropdownMenuItem(text = { Text("No group") }, onClick = { onGroup(null); groupMenu = false })
                groups.forEach { g -> DropdownMenuItem(text = { Text(g.name) }, onClick = { onGroup(g.id); groupMenu = false }) }
            }
            Spacer(Modifier.width(8.dp))
            val label = buildString {
                append(if (limit != null) "Limit ${limit} min" else "Set limit")
                if (pending != null) append(" → ${pending.dailyLimitMinutes?.let { "$it min" } ?: "none"} tomorrow")
            }
            AssistChip(onClick = onLimit, label = { Text(label) })
        }
    }
}

@Composable
internal fun LimitDialog(current: Int?, onDismiss: () -> Unit, onSave: (Int?) -> Unit) {
    var text by remember { mutableStateOf(current?.toString().orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily limit (minutes)") },
        text = {
            Column {
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit) }, singleLine = true, label = { Text("Minutes per day") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text("Lower limits apply now. Raising or removing a limit applies from tomorrow.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.toIntOrNull()?.takeIf { it > 0 }) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
