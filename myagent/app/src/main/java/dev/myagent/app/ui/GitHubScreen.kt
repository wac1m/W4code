package dev.myagent.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.myagent.app.MyAgentApp
import dev.myagent.app.github.DeviceTokenResult
import dev.myagent.app.github.GitHubDeviceCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * GitHub sign-in screen.
 *
 * Two ways in:
 *  - Personal access token (works immediately; classic `repo` + `workflow`, or fine-grained Contents read/write)
 *  - OAuth device flow, using the client ID of a GitHub OAuth App the user owns (GitHub requires an
 *    app-specific client ID, so it can't be hard-coded generically).
 *
 * The resulting token is kept in SettingsStore's encrypted preferences.
 */
@Composable
fun GitHubScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as MyAgentApp
    val account by app.settings.github.collectAsState()
    val scope = rememberCoroutineScope()

    var tokenInput by remember { mutableStateOf("") }
    var clientId by remember(account.clientId) { mutableStateOf(account.clientId) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    var flow by remember { mutableStateOf<GitHubDeviceCode?>(null) }
    var flowClientId by remember { mutableStateOf("") }
    var flowInterval by remember { mutableIntStateOf(5) }
    var flowExpiresAt by remember { mutableLongStateOf(0L) }

    // Poll GitHub while a device-flow code is active. Changing/clearing [flow] cancels this effect.
    LaunchedEffect(flow) {
        val code = flow ?: return@LaunchedEffect
        var interval = flowInterval.coerceAtLeast(5)
        while (isActive) {
            delay(interval * 1000L)
            if (System.currentTimeMillis() >= flowExpiresAt) {
                error = "Device code expired. Start again to get a new code."
                flow = null
                break
            }
            val result = try {
                app.github.pollDeviceToken(flowClientId, code.deviceCode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "GitHub sign-in failed: ${e.message ?: e}"
                flow = null
                break
            }
            when (result) {
                is DeviceTokenResult.Success -> {
                    try {
                        val user = app.github.getUser(result.token)
                        app.settings.saveGitHubSession(result.token, user.login)
                        info = "Signed in as @${user.login}."
                        error = null
                    } catch (e: Exception) {
                        error = "Authorized, but loading the account failed: ${e.message ?: e}"
                    }
                    flow = null
                    break
                }
                is DeviceTokenResult.Pending -> Unit
                is DeviceTokenResult.SlowDown -> interval = result.interval.coerceAtLeast(5)
                is DeviceTokenResult.Expired -> {
                    error = "Device code expired. Start again."
                    flow = null
                    break
                }
                is DeviceTokenResult.Denied -> {
                    error = "Authorization was denied on GitHub."
                    flow = null
                    break
                }
                is DeviceTokenResult.Failure -> {
                    error = result.message
                    flow = null
                    break
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("GitHub", style = MaterialTheme.typography.headlineMedium)
        }
        Text(
            "Connect GitHub on this device to push project changes and see your open pull requests. " +
                "Tokens are stored in encrypted storage and only sent to github.com.",
            color = Tokens.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )

        error?.let { Text(it, color = Tokens.Error, style = MaterialTheme.typography.bodySmall) }
        info?.let { Text(it, color = Tokens.Success, style = MaterialTheme.typography.bodySmall) }

        if (account.signedIn) {
            Surface(
                color = Tokens.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Tokens.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Connected", style = MaterialTheme.typography.labelLarge, color = Tokens.TextSecondary)
                    Text("Signed in as @${account.login}", style = MaterialTheme.typography.titleMedium, color = Tokens.Success)
                    Text(
                        "Use the Push to GitHub button on a project's Changes tab, or ask the agent to push. " +
                            "The agent can also create a new repository for you.",
                        color = Tokens.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(
                        onClick = {
                            app.settings.signOutGitHub()
                            flow = null
                            info = null
                            error = null
                        },
                    ) { Text("Sign out") }
                }
            }
            Spacer(Modifier.height(8.dp))
            return@Column
        }

        // Device flow in progress
        val activeFlow = flow
        if (activeFlow != null) {
            Surface(
                color = Tokens.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Tokens.Accent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("One more step on GitHub", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Open ${activeFlow.verificationUri} and enter this code:",
                        color = Tokens.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    SelectionContainer {
                        Text(
                            activeFlow.userCode,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Tokens.Accent,
                            letterSpacing = 2.sp,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { openExternalUrl(ctx, activeFlow.verificationUri) }) { Text("Open GitHub") }
                        TextButton(onClick = { flow = null }) { Text("Cancel") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Tokens.Accent)
                        Spacer(Modifier.width(8.dp))
                        Text("Waiting for authorization…", color = Tokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            // Personal access token (works without registering an OAuth app)
            Text("Personal access token", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
            Text(
                "Create a classic token with repo and workflow scopes, or a fine-grained token with Contents read/write " +
                    "for the repositories you want to push.",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                tokenInput,
                { tokenInput = it; error = null; info = null },
                Modifier.fillMaxWidth(),
                label = { Text("Token (ghp_… or github_pat_…)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Button(
                onClick = {
                    val t = tokenInput.trim()
                    if (t.isEmpty()) {
                        error = "Paste a personal access token first."
                        return@Button
                    }
                    busy = true
                    error = null
                    info = null
                    scope.launch {
                        try {
                            val user = app.github.getUser(t)
                            app.settings.saveGitHubSession(t, user.login)
                            tokenInput = ""
                            info = "Signed in as @${user.login}."
                        } catch (e: Exception) {
                            error = "Sign-in failed: ${e.message ?: e}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && tokenInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Tokens.Background)
                    Spacer(Modifier.width(8.dp))
                    Text("Signing in…")
                } else {
                    Text("Sign in with token")
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Tokens.Border)

            // OAuth device flow
            Text("GitHub OAuth device flow", style = MaterialTheme.typography.labelLarge)
            Text(
                "Optional: use a GitHub OAuth App you own. In GitHub: Settings > Developer settings > OAuth Apps > New OAuth App; " +
                    "enable Device Flow, then paste its Client ID here. No client secret is needed or stored.",
                color = Tokens.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                clientId,
                { clientId = it; error = null; info = null },
                Modifier.fillMaxWidth(),
                label = { Text("OAuth App Client ID") },
                singleLine = true,
            )
            Button(
                onClick = {
                    val id = clientId.trim()
                    if (id.isEmpty()) {
                        error = "Enter your OAuth App Client ID, or use a personal access token above."
                        return@Button
                    }
                    busy = true
                    error = null
                    info = null
                    scope.launch {
                        try {
                            app.settings.saveGitHubClientId(id)
                            val code = app.github.startDeviceFlow(id)
                            flowClientId = id
                            flowInterval = code.interval.coerceAtLeast(5)
                            flowExpiresAt = System.currentTimeMillis() + code.expiresIn * 1000L
                            flow = code
                        } catch (e: Exception) {
                            error = "Could not start device flow: ${e.message ?: e}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && flow == null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start device flow") }
        }
        Spacer(Modifier.height(24.dp))
    }
}
