package com.tiktoktick

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutoService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutoService? = null
        @Volatile var onState: ((Int, Int) -> Unit)? = null
        const val MODE_FOLLOW = 0
        const val MODE_UNFOLLOW = 1
        const val STATE_IDLE = 0
        const val STATE_RUNNING = 1
        const val STATE_PAUSED = 2
        const val STATE_DONE = 3
    }

    private val handler = Handler(Looper.getMainLooper())
    private var state = STATE_IDLE
    private var mode = MODE_FOLLOW
    private var delay = 200L
    private var count = 0
    private var idle = 0
    private var lastKey = ""
    private var screenH = 2400
    private var armed = false
    private var lastProbe = 0L
    private var topScrolls = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        screenH = resources.displayMetrics.heightPixels
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!armed || state != STATE_IDLE) return
        val now = System.currentTimeMillis()
        if (now - lastProbe < 600) return
        lastProbe = now
        val root = rootInActiveWindow ?: return
        if (findTarget(root) != null) {
            armed = false
            start()
        }
    }

    fun configure(m: Int, d: Long) {
        mode = m
        delay = d.coerceIn(50L, 5000L)
    }

    fun arm() {
        armed = true
        lastProbe = 0L
    }

    fun start() {
        if (state == STATE_RUNNING) return
        armed = false
        handler.removeCallbacksAndMessages(null)
        count = 0
        idle = 0
        lastKey = ""
        state = STATE_RUNNING
        emit()
        handler.postDelayed({ tick() }, 700)
    }

    fun pause() {
        if (state != STATE_RUNNING) return
        state = STATE_PAUSED
        handler.removeCallbacksAndMessages(null)
        emit()
    }

    fun resume() {
        if (state != STATE_PAUSED) return
        state = STATE_RUNNING
        emit()
        handler.postDelayed({ tick() }, 400)
    }

    fun restart() {
        handler.removeCallbacksAndMessages(null)
        count = 0
        idle = 0
        lastKey = ""
        state = STATE_RUNNING
        emit()
        topScrolls = 80
        handler.post(scrollTopStep)
    }

    fun stopAll() {
        state = STATE_IDLE
        armed = false
        handler.removeCallbacksAndMessages(null)
        emit()
    }

    private fun emit() {
        onState?.invoke(state, count)
    }

    private val scrollTopStep = object : Runnable {
        override fun run() {
            if (state != STATE_RUNNING) return
            val root = rootInActiveWindow
            if (root == null || topScrolls <= 0 || !scrollUp(root)) {
                handler.postDelayed({ tick() }, 450)
                return
            }
            topScrolls--
            handler.postDelayed(this, 90)
        }
    }

    private fun tick() {
        if (state != STATE_RUNNING) return
        val root = rootInActiveWindow
        if (root == null) {
            handler.postDelayed({ tick() }, delay)
            return
        }
        val target = findTarget(root)
        if (target == null) {
            idle++
            if (!scrollDown(root)) {
                if (idle > 6) { state = STATE_DONE; emit(); return }
            }
            handler.postDelayed({ tick() }, delay + 280)
            return
        }
        val r = Rect()
        target.getBoundsInScreen(r)
        val key = r.top.toString() + ":" + r.left.toString()
        if (key == lastKey) {
            idle++
            if (idle > 3) {
                lastKey = ""
                idle = 0
                scrollDown(root)
                handler.postDelayed({ tick() }, delay + 280)
                return
            }
        } else {
            lastKey = key
            idle = 0
        }

        val clickable = clickableOf(target)
        if (clickable != null &&
            clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            count++
            onState?.invoke(state, count)
            idle = 0
            if (mode == MODE_UNFOLLOW) {
                handler.postDelayed({ confirmUnfollow() }, 300)
                handler.postDelayed({ tick() }, delay + 400)
            } else {
                handler.postDelayed({ tick() }, delay)
            }
            return
        }
        idle++
        handler.postDelayed({ tick() }, delay)
    }

    private fun findTarget(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val want = if (mode == MODE_FOLLOW) "Follow" else "Following"
        val floor = screenH * 0.14f
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var best: AccessibilityNodeInfo? = null
        var bestTop = Int.MAX_VALUE
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val label = n.text?.toString() ?: n.contentDescription?.toString()
            if (label == want) {
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.top > floor && r.top < bestTop &&
                    r.width() > 40 && r.height() > 20) {
                    bestTop = r.top
                    best = n
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return best
    }

    private fun confirmUnfollow() {
        for (w in windows) {
            val root = w.root ?: continue
            val node = findByText(root, "Unfollow") ?: continue
            (clickableOf(node) ?: node)
                .performAction(AccessibilityNodeInfo.ACTION_CLICK)
            return
        }
    }

    private fun findByText(root: AccessibilityNodeInfo, text: String):
            AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.text?.toString() == text ||
                n.contentDescription?.toString() == text) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    private fun clickableOf(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = n
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun scrollDown(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.isScrollable) {
                lastKey = ""
                if (n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        lastKey = ""
        return swipe(false)
    }

    private fun scrollUp(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.isScrollable) {
                if (n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return swipe(true)
    }

    private fun swipe(up: Boolean): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val from = if (up) h * 0.35f else h * 0.72f
        val to = if (up) h * 0.72f else h * 0.35f
        val path = Path()
        path.moveTo(w / 2f, from)
        path.lineTo(w / 2f, to)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 200))
            .build()
        return dispatchGesture(gesture, null, null)
    }
}
