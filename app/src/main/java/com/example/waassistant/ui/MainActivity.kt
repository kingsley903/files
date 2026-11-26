package com.example.waassistant.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.waassistant.data.ActivityLog
import com.example.waassistant.data.AppSettings
import com.example.waassistant.data.DEFAULT_API_URL
import com.example.waassistant.data.DEFAULT_MODEL
import com.example.waassistant.data.DEFAULT_SYSTEM_PROMPT
import com.example.waassistant.data.SettingsRepository
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = SettingsRepository(applicationContext)
        setContent {
            AppTheme { DashboardScreen(repo) }
        }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun launchSafely(context: Context, intent: Intent, fallback: Intent? = null) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        if (fallback != null) {
            launchSafely(context, fallback)
        } else {
            ActivityLog.add("Error", "That settings screen is not available on this device")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardScreen(repo: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repo.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val logs by ActivityLog.items.collectAsStateWithLifecycle()

    var apiBaseUrl by remember { mutableStateOf(DEFAULT_API_URL) }
    var apiKey by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf(DEFAULT_MODEL) }
    var systemPrompt by remember { mutableStateOf(DEFAULT_SYSTEM_PROMPT) }
    var delayText by remember { mutableStateOf("2500") }
    var ignored by remember { mutableStateOf("") }

    var listenerOn by remember { mutableStateOf(false) }
    var callPermsOk by remember { mutableStateOf(false) }
    var defaultDialer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val s = repo.current()
        apiBaseUrl = s.apiBaseUrl
        apiKey = s.apiKey
        modelName = s.modelName
        systemPrompt = s.systemPrompt
        delayText = s.replyDelayMs.toString()
        ignored = s.ignoredSendersCsv
    }

    fun refreshStatus() {
        listenerOn = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        callPermsOk = hasPermission(context, Manifest.permission.READ_PHONE_STATE) &&
            hasPermission(context, Manifest.permission.ANSWER_PHONE_CALLS)
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        defaultDialer = telecom?.defaultDialerPackage == context.packageName
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshStatus() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val denied = result.filterValues { granted -> !granted }.keys
        ActivityLog.add(
            "Permissions",
            if (denied.isEmpty()) "All requested permissions granted"
            else "Denied: " + denied.joinToString { it.substringAfterLast('.') }
        )
        refreshStatus()
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("WhatsApp and call assistant") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard("Status") {
                    Text("Notification access: " + if (listenerOn) "enabled" else "not enabled")
                    Text("Call permissions: " + if (callPermsOk) "granted" else "missing")
                    Text("Default phone app: " + if (defaultDialer) "this app" else "another app (optional)")
                }
            }

            item {
                SectionCard("Features") {
                    ToggleRow(
                        title = "WhatsApp auto-reply",
                        subtitle = "Answer incoming WhatsApp messages using your AI settings",
                        checked = settings.autoReplyEnabled
                    ) { scope.launch { repo.setAutoReplyEnabled(it) } }
                    ToggleRow(
                        title = "Auto-pick incoming calls",
                        subtitle = "Answer ringing phone calls automatically (not WhatsApp calls)",
                        checked = settings.autoPickCallsEnabled
                    ) { scope.launch { repo.setAutoPickCallsEnabled(it) } }
                }
            }

            item {
                SectionCard("Setup") {
                    OutlinedButton(
                        onClick = { launchSafely(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open notification listener settings") }

                    OutlinedButton(
                        onClick = {
                            val perms = buildList {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                add(Manifest.permission.READ_PHONE_STATE)
                                add(Manifest.permission.ANSWER_PHONE_CALLS)
                            }
                            permissionLauncher.launch(perms.toTypedArray())
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Request permissions") }

                    OutlinedButton(
                        onClick = {
                            val change = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                                .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
                            launchSafely(context, change, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open default phone app settings") }

                    Text(
                        "Setting this app as the default phone app is optional. Auto-pick works without it " +
                            "once call permissions are granted. If you do make it the default, this app has " +
                            "no call screen, so calls will not be shown when auto-pick is off.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item {
                SectionCard("API settings") {
                    OutlinedTextField(
                        value = apiBaseUrl, onValueChange = { apiBaseUrl = it },
                        label = { Text("API base URL") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey, onValueChange = { apiKey = it },
                        label = { Text("API key") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = modelName, onValueChange = { modelName = it },
                        label = { Text("Model name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = systemPrompt, onValueChange = { systemPrompt = it },
                        label = { Text("System prompt") },
                        minLines = 3, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = delayText, onValueChange = { delayText = it.filter { c -> c.isDigit() } },
                        label = { Text("Reply delay (ms)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = ignored, onValueChange = { ignored = it },
                        label = { Text("Ignored contacts (comma separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val url = apiBaseUrl.trim()
                            val delayMs = delayText.trim().toLongOrNull()
                            when {
                                !url.startsWith("https://") ->
                                    Toast.makeText(context, "API base URL must start with https://", Toast.LENGTH_LONG).show()
                                delayMs == null ->
                                    Toast.makeText(context, "Reply delay must be a number in milliseconds", Toast.LENGTH_LONG).show()
                                else -> scope.launch {
                                    repo.saveConfig(
                                        apiBaseUrl = url,
                                        apiKey = apiKey.trim(),
                                        modelName = modelName.trim(),
                                        systemPrompt = systemPrompt,
                                        replyDelayMs = delayMs,
                                        ignoredSendersCsv = ignored.trim()
                                    )
                                    Toast.makeText(context, "Settings saved", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save settings") }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Activity log", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { ActivityLog.clear() }) { Text("Clear") }
                }
            }

            if (logs.isEmpty()) {
                item { Text("No activity yet.", style = MaterialTheme.typography.bodySmall) }
            } else {
                items(logs, key = { it.id }) { entry ->
                    Text(entry.format(), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
