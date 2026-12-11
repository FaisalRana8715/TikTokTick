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
    private var panel: View? = null
    private var statusDot: TextView? = null
    private var statusText: TextView? = null
    private var countText: TextView? = null
    private var modeFollow: TextView? = null
    private var modeUnfollow: TextView? = null
    private var expanded = true
    private var mode = AutoService.MODE_FOLLOW
    private var delay = 200L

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
        delay = intent?.getLongExtra("delay", 200L) ?: 200L
        if (view == null) showPanel()
        return START_STICKY
    }

    private fun showPanel() {
        val v = LayoutInflater.from(this).inflate(R.layout.view_bubble, null)
        statusDot = v.findViewById(R.id.statusDot)
        statusText = v.findViewById(R.id.statusText)
        countText = v.findViewById(R.id.countText)
        modeFollow = v.findViewById(R.id.modeFollow)
        modeUnfollow = v.findViewById(R.id.modeUnfollow)
        panel = v.findViewById(R.id.panel)

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = 16
        p.y = 260

        attachDrag(v.findViewById(R.id.header), v, p)

        v.findViewById<View>(R.id.btnExpand).setOnClickListener { toggleExpand() }
        v.findViewById<View>(R.id.btnClose).setOnClickListener { shutdown() }

        v.findViewById<View>(R.id.btnStart).setOnClickListener {
            val svc = AutoService.instance ?: return@setOnClickListener
            svc.configure(mode, delay)
            svc.start()
        }
        v.findViewById<View>(R.id.btnPause).setOnClickListener {
            AutoService.instance?.pause()
        }
        v.findViewById<View>(R.id.btnResume).setOnClickListener {
            AutoService.instance?.resume()
        }
        v.findViewById<View>(R.id.btnRestart).setOnClickListener {
            AutoService.instance?.restart()
        }

        modeFollow?.setOnClickListener { setMode(AutoService.MODE_FOLLOW) }
        modeUnfollow?.setOnClickListener { setMode(AutoService.MODE_UNFOLLOW) }
        setMode(mode)

        view = v
        wm.addView(v, p)

        AutoService.onState = { st, c ->
            v.post { render(st, c) }
        }

        val svc = AutoService.instance
        svc?.configure(mode, delay)
        svc?.arm()
        render(AutoService.STATE_IDLE, 0)
    }

    private fun setMode(m: Int) {
        mode = m
        modeFollow?.isSelected = m == AutoService.MODE_FOLLOW
        modeUnfollow?.isSelected = m == AutoService.MODE_UNFOLLOW
        AutoService.instance?.configure(mode, delay)
    }

    private fun toggleExpand() {
        expanded = !expanded
        panel?.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun render(st: Int, c: Int) {
        countText?.text = c.toString()
        when (st) {
            AutoService.STATE_RUNNING -> {
                statusText?.text = "Running"
                statusDot?.setTextColor(ContextCompat.getColor(this, R.color.cyan))
            }
            AutoService.STATE_PAUSED -> {
                statusText?.text = "Paused"
                statusDot?.setTextColor(ContextCompat.getColor(this, R.color.amber))
            }
            AutoService.STATE_DONE -> {
                statusText?.text = "Finished"
                statusDot?.setTextColor(ContextCompat.getColor(this, R.color.pink))
            }
            else -> {
                statusText?.text = "Idle"
                statusDot?.setTextColor(ContextCompat.getColor(this, R.color.muted))
            }
        }
    }

    private fun attachDrag(handle: View, root: View, p: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        var downAt = 0L

        handle.setOnTouchListener { _, e ->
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
                    runCatching { wm.updateViewLayout(root, p) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged && System.currentTimeMillis() - downAt < 350) toggleExpand()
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
