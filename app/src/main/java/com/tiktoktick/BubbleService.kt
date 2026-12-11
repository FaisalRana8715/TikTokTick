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
import androidx.core.content.ContextCompat

class BubbleService : Service() {

    private lateinit var wm: WindowManager
    private var view: View? = null
    private var statusDot: TextView? = null
    private var countText: TextView? = null
    private var mode = AutoService.MODE_FOLLOW
    private var delay = 110L

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val ch = NotificationChannel("tick", "TikTokTick",
            NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(ch)
        startForeground(1, NotificationCompat.Builder(this, "tick")
            .setContentTitle("TikTokTick")
            .setContentText("Control panel is active")
            .setSmallIcon(R.drawable.ic_logo)
            .build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        mode = intent?.getIntExtra("mode", AutoService.MODE_FOLLOW)
            ?: AutoService.MODE_FOLLOW
        delay = intent?.getLongExtra("delay", 110L) ?: 110L
        if (view == null) showPanel()
        return START_STICKY
    }

    private fun showPanel() {
        val v = LayoutInflater.from(this).inflate(R.layout.view_bubble, null)
        statusDot = v.findViewById(R.id.statusDot)
        countText = v.findViewById(R.id.countText)

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = 10
        p.y = 320

        attachDrag(v.findViewById(R.id.dragger), v, p)

        v.findViewById<View>(R.id.btnPause).setOnClickListener {
            AutoService.instance?.pause()
        }
        v.findViewById<View>(R.id.btnResume).setOnClickListener {
            AutoService.instance?.resume()
        }
        v.findViewById<View>(R.id.btnClose).setOnClickListener { shutdown() }

        view = v
        wm.addView(v, p)

        AutoService.onState = { st, c -> v.post { render(st, c) } }

        val svc = AutoService.instance
        svc?.configure(mode, delay)
        svc?.arm()
        render(AutoService.STATE_IDLE, 0)
    }

    private fun render(st: Int, c: Int) {
        countText?.text = c.toString()
        val color = when (st) {
            AutoService.STATE_RUNNING -> R.color.cyan
            AutoService.STATE_PAUSED -> R.color.amber
            AutoService.STATE_DONE -> R.color.pink
            else -> R.color.muted
        }
        statusDot?.setTextColor(ContextCompat.getColor(this, color))
    }

    private fun attachDrag(handle: View, root: View, p: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0

        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = startX + (e.rawX - downX).toInt()
                    p.y = startY + (e.rawY - downY).toInt()
                    runCatching { wm.updateViewLayout(root, p) }
                    true
                }
                else -> false
            }
        }
    }

    private fun shutdown() {
        AutoService.instance?.stopAll()
        stopSelf()
    }

    override fun onDestroy() {
        AutoService.onState = null
        AutoService.instance?.stopAll()
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
