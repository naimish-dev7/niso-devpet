package dev.naimish.niso

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class NisoOverlayService : LifecycleService() {
    companion object {
        const val CHANNEL_ID = "niso_overlay_channel"
        const val NOTIF_ID = 8765
        const val PREFS = "niso_prefs"
        const val KEY_SIZE_DP = "size_dp"
        const val KEY_PAWTROL = "pawtrol_enabled"
        const val ACTION_STOP = "dev.naimish.niso.STOP"
        const val ACTION_REFRESH_PREFS = "dev.naimish.niso.REFRESH_PREFS"
    }

    private lateinit var wm: WindowManager
    private lateinit var rootLayout: LinearLayout
    private lateinit var bubbleCard: LinearLayout
    private lateinit var catImage: ImageView
    private lateinit var projectText: TextView
    private lateinit var messageText: TextView
    private lateinit var stateBadge: TextView
    private lateinit var params: WindowManager.LayoutParams

    private var pollJob: Job? = null
    private var screenOn = true
    private var bubbleVisible = false
    private var pawtrolEnabled = false
    private var catSizeDp = 56
    private var currentStatus = NisoStatus()
    private var lastAlertApp: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    stopPolling()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    startPolling()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        catSizeDp = prefs.getInt(KEY_SIZE_DP, 56).coerceIn(48, 64)
        pawtrolEnabled = prefs.getBoolean(KEY_PAWTROL, false)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        screenOn = pm.isInteractive

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Watching http://127.0.0.1:8765"))

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, filter)

        buildOverlayView()
        if (screenOn) startPolling()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_PREFS -> {
                val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                catSizeDp = prefs.getInt(KEY_SIZE_DP, 56).coerceIn(48, 64)
                pawtrolEnabled = prefs.getBoolean(KEY_PAWTROL, false)
                updateCatSize()
            }
        }
        return START_STICKY
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    @SuppressLint("ClickableViewAccessibility", "UseSwitchCompatOrMaterialCode")
    private fun buildOverlayView() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Frosted-glass speech bubble
        val bubbleBg = GradientDrawable().apply {
            setColor(Color.parseColor("#D90E172A"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#6622D3EE"))
        }

        bubbleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bubbleBg
            setPadding(dp(14), dp(12), dp(14), dp(12))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(8), 0, dp(8), 0)
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        projectText = TextView(this).apply {
            text = "Niso"
            setTextColor(Color.parseColor("#F1F5F9"))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        stateBadge = TextView(this).apply {
            text = "IDLE"
            setTextColor(Color.parseColor("#22D3EE"))
            textSize = 10f
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2222D3EE"))
                cornerRadius = dp(8).toFloat()
            }
        }
        headerRow.addView(projectText)
        headerRow.addView(stateBadge)

        messageText = TextView(this).apply {
            text = "Napping and watching builds."
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(0, dp(6), 0, dp(8))
        }

        val pawtrolSwitch = Switch(this).apply {
            text = "Pawtrol Focus Mode"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11.5f
            isChecked = pawtrolEnabled
            setOnCheckedChangeListener { _, checked ->
                pawtrolEnabled = checked
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_PAWTROL, checked).apply()
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(6), 0, 0)
        }
        val dismissBtn = Button(this).apply {
            text = "Dismiss"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#070B14"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#22D3EE"))
                cornerRadius = dp(10).toFloat()
            }
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                bubbleVisible = false
                bubbleCard.visibility = View.GONE
                lastAlertApp = null
                wm.updateViewLayout(rootLayout, params)
            }
        }
        btnRow.addView(dismissBtn)

        bubbleCard.addView(headerRow)
        bubbleCard.addView(messageText)
        bubbleCard.addView(pawtrolSwitch)
        bubbleCard.addView(btnRow)

        val catContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(catSizeDp), dp(catSizeDp))
        }
        catImage = ImageView(this).apply {
            setImageResource(R.drawable.niso_idle)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        catContainer.addView(catImage)

        rootLayout.addView(bubbleCard)
        rootLayout.addView(catContainer)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - dp(catSizeDp + 12)
            y = dp(240)
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        catImage.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initialX + dx
                    params.y = (initialY + dy).coerceIn(dp(40), resources.displayMetrics.heightPixels - dp(120))
                    wm.updateViewLayout(rootLayout, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        bubbleVisible = !bubbleVisible
                        bubbleCard.visibility = if (bubbleVisible) View.VISIBLE else View.GONE
                        wm.updateViewLayout(rootLayout, params)
                    } else {
                        snapToEdge()
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(rootLayout, params)
    }

    private fun updateCatSize() {
        val lp = (catImage.parent as FrameLayout).layoutParams
        lp.width = dp(catSizeDp)
        lp.height = dp(catSizeDp)
        (catImage.parent as FrameLayout).layoutParams = lp
        wm.updateViewLayout(rootLayout, params)
    }

    private fun snapToEdge() {
        val screenW = resources.displayMetrics.widthPixels
        val viewW = rootLayout.width.coerceAtLeast(dp(catSizeDp))
        val targetX = if (params.x + viewW / 2 < screenW / 2) dp(8) else screenW - viewW - dp(8)
        ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                try {
                    wm.updateViewLayout(rootLayout, params)
                } catch (_: Exception) {
                }
            }
            start()
        }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = lifecycleScope.launch {
            while (isActive && screenOn) {
                val fetched = withContext(Dispatchers.IO) {
                    BridgeClient.fetchStatus()
                }
                var effective = fetched
                if (pawtrolEnabled && fetched.state == NisoState.WORKING) {
                    val distraction = PawtrolMonitor.checkDistractionApp(this@NisoOverlayService)
                    if (distraction != null) {
                        effective = fetched.copy(
                            state = NisoState.ALERT,
                            message = "Pawtrol! Close $distraction — ${fetched.project} is still building!"
                        )
                        if (lastAlertApp != distraction) {
                            lastAlertApp = distraction
                            bubbleVisible = true
                            bubbleCard.visibility = View.VISIBLE
                        }
                    }
                } else {
                    lastAlertApp = null
                }
                applyStatus(effective)
                delay(2000L)
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun applyStatus(status: NisoStatus) {
        currentStatus = status
        val drawableRes = when (status.state) {
            NisoState.WORKING -> R.drawable.niso_working
            NisoState.DONE -> R.drawable.niso_done
            NisoState.ERROR, NisoState.ALERT -> R.drawable.niso_alert
            NisoState.IDLE -> R.drawable.niso_idle
        }
        catImage.setImageResource(drawableRes)
        projectText.text = if (status.online) status.project else "Niso (Bridge offline)"
        messageText.text = if (status.online) status.message else "Run: python3 bridge/hk_bridge.py"
        stateBadge.text = status.state.label.uppercase()
        val badgeColor = when (status.state) {
            NisoState.WORKING -> "#22D3EE"
            NisoState.DONE -> "#4ADE80"
            NisoState.ERROR -> "#F87171"
            NisoState.ALERT -> "#FB923C"
            NisoState.IDLE -> "#94A3B8"
        }
        stateBadge.setTextColor(Color.parseColor(badgeColor))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Niso DevCat Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the floating Niso coding cat alive"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, NisoOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_niso_badge)
            .setContentTitle("Niso DevCat")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopPolling()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        if (::rootLayout.isInitialized) {
            try {
                wm.removeView(rootLayout)
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }
}
