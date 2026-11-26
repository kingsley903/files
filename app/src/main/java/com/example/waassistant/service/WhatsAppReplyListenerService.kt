package com.example.waassistant.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.LruCache
import com.example.waassistant.data.ActivityLog
import com.example.waassistant.data.SettingsRepository
import com.example.waassistant.network.ChatTurn
import com.example.waassistant.network.ReplyGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class WhatsAppReplyListenerService : NotificationListenerService() {

    private companion object {
        val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
        const val COOLDOWN_MS = 6_000L
        const val DEDUPE_WINDOW_MS = 60_000L
        const val MAX_HISTORY = 5
        const val MAX_DELAY_MS = 60_000L
        const val SKIP_GROUP_CHATS = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { SettingsRepository(applicationContext) }

    private val lock = Any()
    private val seenKeys = LruCache<String, Long>(128)
    private val lastHandledAt = HashMap<String, Long>()
    private val lastOwnReply = HashMap<String, String>()
    private val inFlight = HashSet<String>()
    private val history = LruCache<String, MutableList<ChatTurn>>(50)

    override fun onListenerConnected() {
        ActivityLog.add("Listener", "Notification access connected")
    }

    override fun onListenerDisconnected() {
        ActivityLog.add("Listener", "Notification access disconnected")
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName !in WHATSAPP_PACKAGES) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = readMessageText(extras)
        if (sender.isEmpty() || text.isEmpty()) return

        val reply = findReplyAction(notification) ?: return

        if (SKIP_GROUP_CHATS &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
        ) {
            ActivityLog.add("Skipped", "Group chat: $sender")
            return
        }

        scope.launch { handleMessage(sbn.packageName, sender, text, reply.first, reply.second) }
    }

    private fun readMessageText(extras: Bundle): String {
        val direct = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (direct.isNotEmpty()) return direct
        @Suppress("DEPRECATION")
        val last = extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? Bundle
        return last?.getCharSequence("text")?.toString()?.trim().orEmpty()
    }

    private fun findReplyAction(notification: Notification): Pair<Notification.Action, RemoteInput>? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val input = inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.firstOrNull() ?: continue
            return action to input
        }
        return null
    }

    private suspend fun handleMessage(
        pkg: String,
        sender: String,
        text: String,
        action: Notification.Action,
        input: RemoteInput
    ) {
        val settings = repo.current()
        if (!settings.autoReplyEnabled) return
        if (sender.lowercase() in settings.ignoredSenders()) {
            ActivityLog.add("Ignored", "Sender is in ignore list: $sender")
            return
        }

        val now = SystemClock.elapsedRealtime()
        val msgKey = "$pkg|$sender|$text"
        val skipReason: String? = synchronized(lock) {
            val seenAt = seenKeys.get(msgKey)
            when {
                seenAt != null && now - seenAt < DEDUPE_WINDOW_MS -> "duplicate"
                lastOwnReply[sender] == text -> "own-reply"
                sender in inFlight -> "busy"
                lastHandledAt[sender]?.let { now - it < COOLDOWN_MS } == true -> "cooldown"
                else -> {
                    seenKeys.put(msgKey, now)
                    inFlight.add(sender)
                    lastHandledAt[sender] = now
                    null
                }
            }
        }
        if (skipReason != null) {
            if (skipReason == "cooldown") ActivityLog.add("Skipped", "Cooldown active for $sender")
            return
        }

        try {
            val turns = synchronized(lock) {
                val list = history.get(sender) ?: mutableListOf<ChatTurn>().also { history.put(sender, it) }
                list.add(ChatTurn("user", "OTHER PERSON: $text"))
                trimHistory(list)
                list.toList()
            }
            ActivityLog.add("Received", "$sender: ${text.take(80)}")

            val reply = ReplyGenerator.generateReply(
                apiBaseUrl = settings.apiBaseUrl,
                apiKey = settings.apiKey,
                modelName = settings.modelName,
                systemPrompt = settings.systemPrompt,
                history = turns
            ).getOrElse { error ->
                ActivityLog.add("Error", "Reply failed for $sender: ${error.message}")
                return
            }

            delay(settings.replyDelayMs.coerceIn(0L, MAX_DELAY_MS))
            val cleanReply = stripSpeakerPrefix(reply)
            sendReply(action, input, cleanReply)

            synchronized(lock) {
                val list = history.get(sender)
                if (list != null) {
                    list.add(ChatTurn("assistant", "KINGSLEY: $cleanReply"))
                    trimHistory(list)
                }
                lastOwnReply[sender] = cleanReply
                lastHandledAt[sender] = SystemClock.elapsedRealtime()
            }
            ActivityLog.add("Replied", "$sender: ${cleanReply.take(80)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: PendingIntent.CanceledException) {
            ActivityLog.add("Error", "Reply action expired for $sender")
        } catch (e: Exception) {
            ActivityLog.add("Error", "Send failed for $sender: ${e.message}")
        } finally {
            synchronized(lock) { inFlight.remove(sender) }
        }
    }

    private fun trimHistory(list: MutableList<ChatTurn>) {
        while (list.size > MAX_HISTORY) list.removeAt(0)
        while (list.isNotEmpty() && list[0].role != "user") list.removeAt(0)
    }

    private fun stripSpeakerPrefix(text: String): String =
        text.removePrefix("KINGSLEY:").removePrefix("OTHER PERSON:").trimStart()

    private fun sendReply(action: Notification.Action, input: RemoteInput, reply: String) {
        val intent = Intent()
        val results = Bundle().apply { putCharSequence(input.resultKey, reply) }
        RemoteInput.addResultsToIntent(arrayOf(input), intent, results)
        action.actionIntent.send(applicationContext, 0, intent)
    }
}
