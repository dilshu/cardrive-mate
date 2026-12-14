package org.mdchub.cardrivemate.feature.calls

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.mdchub.cardrivemate.core.transport.BridgePacket
import java.util.Locale

class CallOverlayManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)

    private var rootContainer: LinearLayout? = null
    private var sourceBadgeView: TextView? = null
    private var statusTimerView: TextView? = null
    private var callerNameView: TextView? = null
    private var phoneNumberView: TextView? = null

    private var timerJob: Job? = null
    private var currentCallId: String? = null
    private var activeStartedAtMs: Long = 0L

    fun handleCallEvent(event: BridgePacket.CallEvent) {
        CallRuntimeHub.update {
            it.copy(
                activeCall = if (event.state == "ENDED") null else event,
                lastStatusText = when (event.state) {
                    "RINGING" -> "Incoming ${event.source}: ${event.callerName}"
                    "ACTIVE" -> "Active ${event.source}: ${event.callerName}"
                    else -> "Ended ${event.source}: ${event.callerName}"
                }
            )
        }

        if (event.state == "ENDED") {
            scope.launch(Dispatchers.Main.immediate) {
                dismiss()
            }
            return
        }

        scope.launch(Dispatchers.Main.immediate) {
            showOrUpdate(event)
        }
    }

    fun dismiss() {
        timerJob?.cancel()
        timerJob = null
        currentCallId = null
        activeStartedAtMs = 0L
        val view = rootContainer ?: return
        rootContainer = null
        sourceBadgeView = null
        statusTimerView = null
        callerNameView = null
        phoneNumberView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun showOrUpdate(event: BridgePacket.CallEvent) {
        if (!Settings.canDrawOverlays(context)) return
        val wm = windowManager ?: return

        if (rootContainer == null) {
            createOverlayView(wm)
        }

        if (currentCallId != event.callId) {
            currentCallId = event.callId
            activeStartedAtMs = 0L
        }

        sourceBadgeView?.text = event.source.uppercase(Locale.US)
        callerNameView?.text = event.callerName.ifBlank { "Incoming Call" }

        val num = event.phoneNumber.trim()
        val showNumber = num.isNotBlank() && num != event.callerName
        phoneNumberView?.visibility = if (showNumber) View.VISIBLE else View.GONE
        phoneNumberView?.text = num

        if (event.state == "ACTIVE") {
            if (activeStartedAtMs == 0L) {
                activeStartedAtMs = System.currentTimeMillis()
            }
            startActiveTimer()
        } else {
            statusTimerView?.text = "Incoming Call..."
            startRingingSafetyTimeout()
        }
    }

    private fun startActiveTimer() {
        timerJob?.cancel()
        timerJob = scope.launch(Dispatchers.Main.immediate) {
            val startMs = activeStartedAtMs
            while (isActive) {
                val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
                val mins = elapsedSec / 60L
                val secs = elapsedSec % 60L
                statusTimerView?.text = String.format(Locale.US, "Active • %02d:%02d", mins, secs)
                delay(1000L)
            }
        }
    }

    private fun startRingingSafetyTimeout() {
        timerJob?.cancel()
        timerJob = scope.launch(Dispatchers.Main.immediate) {
            delay(90_000L)
            dismiss()
        }
    }

    private fun createOverlayView(wm: WindowManager) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val cardBg = GradientDrawable().apply {
            setColor(Color.parseColor("#F00F171A"))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(2), Color.parseColor("#4ED1A5"))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(dp(16), dp(12), dp(16), dp(14))
            elevation = dp(8).toFloat()
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badgeBg = GradientDrawable().apply {
            setColor(Color.parseColor("#1E2B2E"))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.parseColor("#4ED1A5"))
        }

        val badge = TextView(context).apply {
            background = badgeBg
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setTextColor(Color.parseColor("#4ED1A5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
        }

        val timer = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(10), 0, dp(8), 0)
        }

        val dismissBtn = TextView(context).apply {
            text = "Hide"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#26363A"))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { dismiss() }
        }

        headerRow.addView(badge)
        headerRow.addView(
            timer,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        headerRow.addView(dismissBtn)

        val callerName = TextView(context).apply {
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
        }

        val phoneNumber = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            setPadding(0, dp(2), 0, 0)
        }

        container.addView(headerRow)
        container.addView(callerName)
        container.addView(phoneNumber)

        val screenWidth = context.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            screenWidth - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(32)
        }

        runCatching {
            wm.addView(container, params)
            rootContainer = container
            sourceBadgeView = badge
            statusTimerView = timer
            callerNameView = callerName
            phoneNumberView = phoneNumber
        }
    }
}
