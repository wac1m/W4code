package dev.myagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.providers.ProviderConfig
import dev.myagent.app.providers.providerPresets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as MyAgentApp
    val saved by app.settings.config.collectAsState()
    var name by remember(saved) { mutableStateOf(saved.name) }
    var baseUrl by remember(saved) { mutableStateOf(saved.baseUrl) }
    var model by remember(saved) { mutableStateOf(saved.model) }
    var apiKey by remember(saved) { mutableStateOf(saved.apiKey) }
    var limit by remember(saved) { mutableStateOf(if (saved.contextLimit > 0) saved.contextLimit.toString() else "") }
    var savedFlash by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Providers", style = MaterialTheme.typography.headlineMedium)
        }
        Text(
            "OpenAI-compatible chat completions endpoint. The API key is stored in encrypted storage on this device and is only sent to the base URL above.",
            color = Tokens.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Presets", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            providerPresets.forEach { p ->
                AssistChip(
                    onClick = {
                        name = p.name
                        baseUrl = p.baseUrl
                        model = p.model
                        savedFlash = false
                    },
                    label = { Text(p.label) },
                )
            }
        }
        OutlinedTextField(name, { name = it; savedFlash = false }, Modifier.fillMaxWidth(), label = { Text("Provider name") }, singleLine = true)
        OutlinedTextField(baseUrl, { baseUrl = it; savedFlash = false }, Modifier.fillMaxWidth(), label = { Text("Base URL") }, singleLine = true)
        OutlinedTextField(model, { model = it; savedFlash = false }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true)
        OutlinedTextField(
            apiKey,
            { apiKey = it; savedFlash = false },
            Modifier.fillMaxWidth(),
            label = { Text("API key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        OutlinedTextField(
            limit,
            { limit = it.filter(Char::isDigit); savedFlash = false },
            Modifier.fillMaxWidth(),
            label = { Text("Context window (optional)") },
            supportingText = { Text("Used only for the context % indicator; leave empty if unsure.") },
            singleLine = true,
        )
        Button(
            onClick = {
                app.settings.saveConfig(
                    ProviderConfig(
                        name = name,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        contextLimit = limit.toIntOrNull() ?: 0,
                    )
                )
                savedFlash = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
        if (savedFlash) {
            Text(
                "Saved. New sessions and the next turn of existing sessions use this provider.",
                color = Tokens.Success,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
