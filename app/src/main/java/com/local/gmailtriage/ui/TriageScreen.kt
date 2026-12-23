package com.local.gmailtriage.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aihost.contract.AiHostContract
import com.aihost.contract.IpcRecordDto
import com.local.gmailtriage.data.TriageStore
import com.local.gmailtriage.gmail.GmailApiClient
import com.local.gmailtriage.gmail.GmailAuthSession
import com.local.gmailtriage.gmail.GmailPlayAuthManager
import com.local.gmailtriage.schema.GmailTriageSchemas
import com.local.gmailtriage.schema.TriageActionPayload
import com.local.gmailtriage.schema.TriageRulePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TriageScreen(
    store: TriageStore,
    gmailApi: GmailApiClient,
    authManager: GmailPlayAuthManager
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var records by remember { mutableStateOf(store.listAll()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    var isAuthorizing by remember { mutableStateOf(false) }

    var pendingConfirmAction by remember { mutableStateOf<TriageActionPayload?>(null) }
    var hasSessionToken by remember { mutableStateOf(GmailAuthSession.getValidToken() != null) }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        isAuthorizing = false
        authManager.handleResolutionResult(
            resultCode = activityResult.resultCode,
            data = activityResult.data,
            onAuthorized = {
                hasSessionToken = true
                statusMessage = "Gmail authorized via Google Play Services (token held in RAM only)."
            },
            onError = { err ->
                hasSessionToken = GmailAuthSession.getValidToken() != null
                statusMessage = err
            }
        )
    }

    fun startGmailSignIn() {
        isAuthorizing = true
        authManager.requestGmailAuthorization(
            onAuthorized = {
                isAuthorizing = false
                hasSessionToken = true
                statusMessage = "Gmail authorized via Google Play Services (token held in RAM only)."
            },
            onResolutionRequired = { intentSenderRequest ->
                consentLauncher.launch(intentSenderRequest)
            },
            onError = { err ->
                isAuthorizing = false
                hasSessionToken = GmailAuthSession.getValidToken() != null
                statusMessage = err
            }
        )
    }

    val rules = remember(records) {
        records.filter { it.shapeName == GmailTriageSchemas.SHAPE_TRIAGE_RULE }
    }
    val actions = remember(records) {
        records.filter { it.shapeName == GmailTriageSchemas.SHAPE_TRIAGE_ACTION }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gmail Triage") },
                actions = {
                    TextButton(
                        enabled = !isAuthorizing,
                        onClick = {
                            if (hasSessionToken) {
                                authManager.disconnect()
                                hasSessionToken = false
                                statusMessage = "Gmail session cleared from memory."
                            } else {
                                startGmailSignIn()
                            }
                        }
                    ) {
                        Text(
                            when {
                                isAuthorizing -> "Connecting..."
                                hasSessionToken -> "Disconnect Gmail"
                                else -> "Connect Gmail"
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = if (hasSessionToken) {
                    "Gmail session active in RAM · AI Host IPC service ready"
                } else {
                    "AI Host IPC service ready · Tap Connect Gmail to authorize via Play Services"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            statusMessage?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Rules (${rules.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Actions (${actions.size})") }
                )
            }

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (selectedTab == 0) {
                    items(rules, key = { it.id }) { rec ->
                        RuleCard(
                            record = rec,
                            enabled = !isRunning,
                            onRunRule = { rule ->
                                val queryClause = if (rule.senderPattern.contains(":") || rule.senderPattern.contains(" ")) {
                                    "(${rule.senderPattern})"
                                } else {
                                    "from:${rule.senderPattern}"
                                }
                                pendingConfirmAction = TriageActionPayload(
                                    matchQuery = "in:inbox is:unread $queryClause",
                                    action = rule.action,
                                    targetLabel = rule.targetLabel,
                                    maxMessages = 100,
                                    executedDate = LocalDate.now().toString(),
                                    reason = "Manual run of rule ${rec.id}"
                                )
                            },
                            onDelete = {
                                store.delete(rec.id)
                                records = store.listAll()
                            }
                        )
                    }
                } else {
                    items(actions, key = { it.id }) { rec ->
                        ActionHistoryCard(
                            record = rec,
                            onDelete = {
                                store.delete(rec.id)
                                records = store.listAll()
                            }
                        )
                    }
                }
            }
        }
    }

    // Explicit confirmation dialog before any Gmail mutation (archive, label, mark_read, trash)
    pendingConfirmAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingConfirmAction = null },
            title = { Text("Confirm Gmail Triage") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Action: ${action.action}", fontWeight = FontWeight.SemiBold)
                    action.targetLabel?.let { Text("Target label: $it") }
                    Text("Query: ${action.matchQuery}")
                    Text("Max messages: ${action.maxMessages}")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirmAction = null
                        val token = GmailAuthSession.getValidToken()
                        if (token == null) {
                            statusMessage = "Authorizing Gmail first—tap Run again after consent completes."
                            startGmailSignIn()
                            return@Button
                        }
                        isRunning = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { gmailApi.executeTriageAction(token, action) }
                            }
                            isRunning = false
                            result.onSuccess { exec ->
                                store.saveAction(action, affectedCount = exec.modifiedCount)
                                records = store.listAll()
                                statusMessage = exec.detail
                            }.onFailure { err ->
                                hasSessionToken = GmailAuthSession.getValidToken() != null
                                statusMessage = err.message ?: "Gmail triage failed."
                            }
                        }
                    }
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingConfirmAction = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun RuleCard(
    record: IpcRecordDto,
    enabled: Boolean,
    onRunRule: (TriageRulePayload) -> Unit,
    onDelete: () -> Unit
) {
    val parsed = remember(record.payloadJson) {
        runCatching {
            AiHostContract.strictWireJson.decodeFromString<TriageRulePayload>(record.payloadJson)
        }.getOrNull()
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = parsed?.senderPattern ?: record.id,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = record.summary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (parsed != null) {
                IconButton(onClick = { onRunRule(parsed) }, enabled = enabled) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Run rule")
                }
            }
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Default.Delete, contentDescription = "Delete rule")
            }
        }
    }
}

@Composable
private fun ActionHistoryCard(
    record: IpcRecordDto,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.id,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = record.summary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete action record")
            }
        }
    }
}
