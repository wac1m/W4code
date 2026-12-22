package dev.myagent.app

import android.app.Application
import dev.myagent.app.agent.SessionManager
import dev.myagent.app.data.SettingsStore
import dev.myagent.app.data.Workspace
import dev.myagent.app.github.GitHubApi
import dev.myagent.app.github.GitHubPusher
import dev.myagent.app.github.OkHttpTransport
import dev.myagent.app.runtime.RuntimeManager

class MyAgentApp : Application() {
    val workspace by lazy { Workspace() }
    val runtime by lazy { RuntimeManager(this) }
    val settings by lazy { SettingsStore(this) }
    val github by lazy { GitHubApi(OkHttpTransport(), tokenProvider = { settings.githubToken() }) }
    val githubPusher by lazy { GitHubPusher(github) }
    val sessions by lazy { SessionManager(workspace, runtime, settings, github) }
}
