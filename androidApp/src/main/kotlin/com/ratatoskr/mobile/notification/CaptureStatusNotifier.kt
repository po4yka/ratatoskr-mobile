package com.ratatoskr.mobile.notification

import android.app.Notification
import android.content.Intent

interface CaptureStatusNotifier {
    fun accepted(operationId: String)

    /** [started] says that the acceptance of this run is the notification before. */
    fun progress(
        operationId: String,
        text: String,
        started: Boolean,
    )

    fun terminal(operationId: String)
}

data class StatusNotificationPlan(
    val notificationId: Int,
    val title: String,
    val text: String,
    val detailIntent: Intent,
    val pendingIntentFlags: Int,
)

fun interface NotificationPermission {
    fun canPost(): Boolean
}

fun interface NativeNotificationSink {
    fun post(
        id: Int,
        notification: Notification,
    )
}
