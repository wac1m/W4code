package dev.myagent.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.myagent.app.MyAgentApp

private enum class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Chats("chats", "Chats", Icons.AutoMirrored.Filled.Chat),
    Pulls("pulls", "Pulls", Icons.AutoMirrored.Filled.CallMerge),
    Usage("usage", "Usage", Icons.Default.BarChart),
    Settings("settings", "Settings", Icons.Default.Settings),
}

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val app = LocalContext.current.applicationContext as MyAgentApp
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val rootRoutes = Tab.values().map { it.route }
    Scaffold(
        containerColor = Tokens.Background,
        bottomBar = {
            if (route in rootRoutes) {
                NavigationBar(containerColor = Tokens.Surface) {
                    Tab.values().forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    launchSingleTop = true
                                    popUpTo(nav.graph.startDestinationId) { saveState = true }
                                    restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, t.label) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(nav, "chats", Modifier.padding(pad)) {
            composable("chats") { ChatsScreen(onOpen = { id -> nav.navigate("session/$id") }) }
            composable("session/{id}") { e ->
                val id = e.arguments?.getString("id") ?: ""
                val loop = app.sessions.find(id)
                if (loop == null) {
                    PlaceholderScreen("Session", "This session no longer exists in memory.")
                } else {
                    SessionScreen(
                        loop = loop,
                        onBack = { nav.popBackStack() },
                        onOpenProviders = { nav.navigate("providers") },
                    )
                }
            }
            composable("pulls") {
                PullsScreen(onOpenGitHub = { nav.navigate("github") })
            }
            composable("usage") {
                PlaceholderScreen("Usage", "Token and cost usage appears here once sessions report usage.")
            }
            composable("settings") {
                SettingsScreen(onOpen = { entry ->
                    when (entry) {
                        "GitHub (sign in)" -> nav.navigate("github")
                        "Runtimes" -> nav.navigate("runtimes")
                        "Projects" -> nav.navigate("projects")
                        "Providers", "Default model" -> nav.navigate("providers")
                    }
                })
            }
            composable("github") { GitHubScreen(onBack = { nav.popBackStack() }) }
            composable("providers") { ProvidersScreen(onBack = { nav.popBackStack() }) }
            composable("runtimes") { RuntimesScreen(onBack = { nav.popBackStack() }) }
            composable("projects") {
                ProjectsScreen(onOpen = { name -> nav.navigate("project/${Uri.encode(name)}") })
            }
            composable("project/{name}") { e ->
                val name = Uri.decode(e.arguments?.getString("name") ?: "")
                ProjectScreen(
                    name = name,
                    onBack = { nav.popBackStack() },
                    onNewSession = { project ->
                        val loop = app.sessions.create(project)
                        nav.navigate("session/${loop.state.value.id}")
                    },
                    onOpenSession = { id -> nav.navigate("session/$id") },
                    onOpenGitHub = { nav.navigate("github") },
                )
            }
        }
    }
}

@Composable
private fun PlaceholderScreen(title: String, message: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(message, color = Tokens.TextSecondary, textAlign = TextAlign.Center)
        }
    }
}
