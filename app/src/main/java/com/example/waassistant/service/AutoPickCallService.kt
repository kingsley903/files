package com.example.waassistant.service

import android.os.SystemClock
import android.telecom.Call
import android.telecom.InCallService
import android.telecom.VideoProfile
import com.example.waassistant.data.ActivityLog
import com.example.waassistant.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

object CallAnswerGuard {
    private const val WINDOW_MS = 4_000L
    private var lastClaimAt = 0L

    @Synchronized
    fun claim(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (lastClaimAt != 0L && now - lastClaimAt < WINDOW_MS) return false
        lastClaimAt = now
        return true
    }
}

class AutoPickCallService : InCallService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val repo by lazy { SettingsRepository(applicationContext) }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        @Suppress("DEPRECATION")
        val callState = call.state
        if (callState != Call.STATE_RINGING) return

        val number = call.details?.handle?.schemeSpecificPart ?: "unknown number"
        scope.launch {
            val settings = repo.current()
            if (!settings.autoPickCallsEnabled) {
                ActivityLog.add("Call", "Incoming call from $number (auto-pick is off)")
                return@launch
            }
            if (!CallAnswerGuard.claim()) return@launch
            try {
                call.answer(VideoProfile.STATE_AUDIO_ONLY)
                ActivityLog.add("Call answered", "Picked incoming call from $number")
            } catch (e: Exception) {
                ActivityLog.add("Error", "Could not answer call: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
