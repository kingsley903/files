package com.example.waassistant.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.waassistant.data.ActivityLog
import com.example.waassistant.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class CallStateReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) return

        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext).current()
                if (!settings.autoPickCallsEnabled) return@launch

                val granted = ContextCompat.checkSelfPermission(
                    appContext, Manifest.permission.ANSWER_PHONE_CALLS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    ActivityLog.add("Error", "ANSWER_PHONE_CALLS permission is missing")
                    return@launch
                }
                if (!CallAnswerGuard.claim()) return@launch

                val telecom = appContext.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                telecom.acceptRingingCall()
                ActivityLog.add("Call answered", "Picked incoming call (phone state fallback)")
            } catch (e: Exception) {
                ActivityLog.add("Error", "Could not answer call: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
