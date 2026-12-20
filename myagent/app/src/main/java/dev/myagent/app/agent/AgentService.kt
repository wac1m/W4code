package dev.myagent.app.agent

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Keeps sessions running with the screen off ("Run in background"). TODO: notification + startForeground. */
class AgentService : Service() { override fun onBind(i: Intent?): IBinder? = null }
