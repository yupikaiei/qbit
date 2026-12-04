package com.qbit.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.qbit.app.QbitApp

class PauseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DownloadService.ACTION_PAUSE_ALL) {
            (context.applicationContext as QbitApp).engine.pauseAll()
        }
    }
}
