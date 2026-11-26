package com.example.waassistant.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class ActivityLogItem(
    val id: Long,
    val timeMs: Long,
    val status: String,
    val details: String
) {
    fun format(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timeMs))
        return "[$time] $status: $details"
    }
}

object ActivityLog {
    private const val MAX_ITEMS = 200
    private val counter = AtomicLong(0)
    private val _items = MutableStateFlow<List<ActivityLogItem>>(emptyList())
    val items: StateFlow<List<ActivityLogItem>> = _items.asStateFlow()

    fun add(status: String, details: String) {
        val item = ActivityLogItem(counter.incrementAndGet(), System.currentTimeMillis(), status, details)
        _items.update { (listOf(item) + it).take(MAX_ITEMS) }
    }

    fun clear() {
        _items.value = emptyList()
    }
}
