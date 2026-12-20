package dev.myagent.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.*

private enum class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Chats("chats", "Chats", Icons.Default.Chat), Pulls("pulls", "Pulls", Icons.Default.CallMerge),
    Usage("usage", "Usage", Icons.Default.BarChart), Settings("settings", "Settings", Icons.Default.Settings)
}

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val current = nav.currentBackStackEntryAsState().value?.destination?.route
    Scaffold(bottomBar = {
        if (current in Tab.values().map { it.route }) NavigationBar {
            Tab.values().forEach { t ->
                NavigationBarItem(selected = current == t.route, onClick = { nav.navigate(t.route) { launchSingleTop = true } },
                    icon = { Icon(t.icon, t.label) }, label = { Text(t.label) })
            }
        }
    }) { pad ->
        NavHost(nav, "chats", Modifier.padding(pad)) {
            composable("chats") { ChatsScreen(onOpen = { nav.navigate("session") }) }
            composable("session") { SessionScreen(onBack = { nav.popBackStack() }) }
            composable("pulls") { Text("Pulls: open PRs from GitHub (TODO)") }
            composable("usage") { Text("Usage: tokens, cost, cache hit per day (TODO)") }
            composable("settings") { SettingsScreen(onOpen = { when (it) { "Runtimes" -> nav.navigate("runtimes"); "Projects" -> nav.navigate("projects") } }) }
            composable("runtimes") { RuntimesScreen(onBack = { nav.popBackStack() }) }
            composable("projects") { ProjectsScreen(onOpen = { nav.navigate("project/$it") }) }
            composable("project/{name}") { e -> ProjectScreen(e.arguments?.getString("name") ?: "", onBack = { nav.popBackStack() }, onNewSession = { nav.navigate("session") }) }
        }
    }
}
