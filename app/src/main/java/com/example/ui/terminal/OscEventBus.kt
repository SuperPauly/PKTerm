package com.example.ui.terminal

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Instance-owned session OSC event stream (`OSC 9`, `99`, `777`, `7501`, `133`, ...). */
class OscEventBus(private val notifications: TerminalNotificationManager = TerminalNotificationManager()) {
    private val _events = MutableSharedFlow<TerminalOscNotification>(extraBufferCapacity = 64)
    val events: SharedFlow<TerminalOscNotification> = _events.asSharedFlow()

    /** Publishes [event] to the monitor stream and dispatches the Android system notification. */
    fun emit(context: Context?, event: TerminalOscNotification) {
        _events.tryEmit(event)
        notifications.dispatchNotification(
            context = context?.applicationContext,
            event = event,
            fromBackgroundMonitor = !notifications.isAppInForeground.value,
        )
    }
}
