package com.tiktoktick

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat

class BubbleService : Service() {

    private lateinit var wm: WindowManager
    private var view: View? = null
    private var icon: TextView? = null
    private var counter: TextView? = null
    private var running = false
    private var mode = AutoService.MODE_FOLLOW
    private var delay = 220L

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val ch = NotificationChannel("tick", "TikTokTick",
            NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(ch)
        startForeground(1, NotificationCompat.Builder(this, "tick")
            .setContentTitle("TikTokTick")
            .setContentText("Bubble is active")
            .setSmallIcon(R.drawable.ic_logo)
            .build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        mode = intent?.getIntExtra("mode", AutoService.MODE_FOLLOW)
            ?: AutoService.MODE_FOLLOW
        delay = intent?.getLongExtra("delay", 220L) ?: 220L
        if (view == null) showBubble()
        return START_STICKY
    }

    private fun showBubble() {
        val v = LayoutInflater.from(this).inflate(R.layout.view_bubble, null)
        icon = v.findViewById(R.id.bubbleIcon)
        counter = v.findViewById(R.id.bubbleCount)

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = 24
        p.y = 420

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        var downAt = 0L

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                    dragged = false
                    downAt = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) dragged = true
                    p.x = startX + dx.toInt()
                    p.y = startY + dy.toInt()
                    wm.updateViewLayout(v, p)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged && System.currentTimeMillis() - downAt < 350) toggle()
                    true
                }
                else -> false
            }
        }

        view = v
        wm.addView(v, p)

        AutoService.onUpdate = { c ->
            v.post { counter?.text = c.toString() }
        }
    }

    private fun toggle() {
        val svc = AutoService.instance
        if (svc == null) {
            counter?.text = "off"
            return
        }
        if (!running) {
            running = true
            icon?.text = "■"
            svc.start(mode, delay)
        } else {
            running = false
            icon?.text = "▶"
            svc.stop()
        }
    }

    override fun onDestroy() {
        AutoService.onUpdate = null
        AutoService.instance?.stop()
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
