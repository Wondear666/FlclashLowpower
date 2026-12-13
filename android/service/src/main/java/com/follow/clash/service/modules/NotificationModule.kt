package com.follow.clash.service.modules

import android.app.Notification.FOREGROUND_SERVICE_IMMEDIATE
import android.app.NotificationManager
import android.app.Service
import android.app.Service.STOP_FOREGROUND_REMOVE
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import com.follow.clash.common.Components
import com.follow.clash.common.GlobalState
import com.follow.clash.common.QuickAction
import com.follow.clash.common.quickIntent
import com.follow.clash.common.registerReceiverCompat
import com.follow.clash.common.startForeground
import com.follow.clash.common.toPendingIntent
import com.follow.clash.core.Core
import com.follow.clash.service.R
import com.follow.clash.service.ServiceConfig
import com.follow.clash.service.models.NotificationParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class NotificationModule(
    private val service: Service,
    private val scope: CoroutineScope,
) : ServiceModule {
    @Volatile
    private var isScreenOn: Boolean = true

    @Volatile
    private var startedForeground: Boolean = false

    private var screenReceiver: BroadcastReceiver? = null
    private var screenOffGcJob: Job? = null

    private val notificationManager: NotificationManager? by lazy {
        service.getSystemService<NotificationManager>()
    }

    override fun start() {
        isScreenOn = queryScreenInteractive()
        registerScreenReceiver()
        update(ServiceConfig.notificationParams.value, forceForeground = true)
        scope.launch {
            ServiceConfig.notificationParams.collect { params ->
                update(params, forceForeground = false)
            }
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenOn = false
                        scheduleScreenOffGc()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isScreenOn = true
                        cancelScreenOffGc()
                        update(ServiceConfig.notificationParams.value, forceForeground = false)
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        service.registerReceiverCompat(receiver, filter)
        screenReceiver = receiver
    }

    private fun unregisterScreenReceiver() {
        val receiver = screenReceiver ?: return
        screenReceiver = null
        runCatching {
            service.unregisterReceiver(receiver)
        }
    }

    private fun scheduleScreenOffGc() {
        cancelScreenOffGc()
        screenOffGcJob = scope.launch {
            delay(SCREEN_OFF_GC_DELAY_MS)
            if (!isScreenOn) {
                runCatching { Core.forceGC() }
            }
        }
    }

    private fun cancelScreenOffGc() {
        screenOffGcJob?.cancel()
        screenOffGcJob = null
    }

    private fun queryScreenInteractive(): Boolean =
        service.getSystemService<PowerManager>()?.isInteractive ?: true

    private val notificationBuilder: NotificationCompat.Builder by lazy {
        val intent = Intent().setComponent(Components.mainActivity)

        NotificationCompat.Builder(
            service,
            GlobalState.NOTIFICATION_CHANNEL,
        ).apply {
            setSmallIcon(R.drawable.ic_service)
            setContentTitle("FlClash")
            setContentIntent(intent.toPendingIntent)
            setPriority(NotificationCompat.PRIORITY_DEFAULT)
            setCategory(NotificationCompat.CATEGORY_STATUS)
            setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            setOngoing(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                foregroundServiceBehavior = FOREGROUND_SERVICE_IMMEDIATE
            }
            setShowWhen(true)
            setOnlyAlertOnce(true)
        }
    }

    private fun update(params: NotificationParams, forceForeground: Boolean) {
        if (!forceForeground && startedForeground && !isScreenOn) {
            return
        }

        val displayTitle = params.title.ifBlank { "FlClash" }
        val displayNode = params.proxyName.ifBlank { displayTitle }
        val modeLabel = formatModeLabel(params.proxyMode)
        val contentText = "运行中 · 节点：$displayNode · 模式：$modeLabel"

        val notification = with(notificationBuilder) {
            setContentTitle(displayTitle)
            setContentText(contentText)
            setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            setOngoing(true)
            if (Build.VERSION.SDK_INT >= 36) {
                setRequestPromotedOngoing(true)
                setShortCriticalText(formatShortCriticalText(displayNode))
            }
            clearActions()
            if (params.showStopAction) {
                addAction(
                    0,
                    params.stopText,
                    QuickAction.STOP.quickIntent.toPendingIntent,
                )
            }
            build()
        }

        if (forceForeground || !startedForeground) {
            service.startForeground(notification)
            startedForeground = true
        } else {
            notificationManager?.notify(GlobalState.NOTIFICATION_ID, notification)
        }
    }

    @Suppress("DEPRECATION")
    override fun stop() {
        cancelScreenOffGc()
        unregisterScreenReceiver()
        startedForeground = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            service.stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            service.stopForeground(true)
        }
    }

    companion object {
        private const val MAX_CAPSULE_NODE_CHARS = 7
        private const val SCREEN_OFF_GC_DELAY_MS = 30_000L

        internal fun formatModeLabel(mode: String): String = when (mode.trim().lowercase()) {
            "rule" -> "规则"
            "global" -> "全局"
            "direct" -> "直连"
            else -> mode.ifBlank { "规则" }
        }

        internal fun formatShortCriticalText(nodeName: String): String {
            val cleaned = nodeName.trim().ifEmpty { "运行中" }
            val truncated = truncateByCodePoints(cleaned, MAX_CAPSULE_NODE_CHARS)
                .trimEnd('·', '-', '_', '|', '/', ' ', '.', '・')
                .ifEmpty { "运行中" }
            return "VPN·$truncated"
        }

        private fun truncateByCodePoints(text: String, maxCodePoints: Int): String {
            val count = text.codePointCount(0, text.length)
            if (count <= maxCodePoints) return text
            val endIndex = text.offsetByCodePoints(0, maxCodePoints)
            return text.substring(0, endIndex)
        }
    }
}
