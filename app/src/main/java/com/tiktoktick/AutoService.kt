package com.tiktoktick

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutoService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutoService? = null
        @Volatile var onUpdate: ((Int) -> Unit)? = null
        const val MODE_FOLLOW = 0
        const val MODE_UNFOLLOW = 1
    }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var mode = MODE_FOLLOW
    private var delay = 220L
    private var count = 0
    private var idle = 0
    private var lastKey = ""
    private var screenH = 2400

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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    fun start(m: Int, d: Long) {
        if (running) return
        mode = m
        delay = d.coerceAtLeast(80)
        count = 0
        idle = 0
        lastKey = ""
        running = true
        onUpdate?.invoke(0)
        handler.postDelayed({ tick() }, 700)
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        onUpdate?.invoke(count)
    }

    private fun tick() {
        if (!running) return
        val root = rootInActiveWindow
        if (root == null) {
            handler.postDelayed({ tick() }, delay)
            return
        }
        val target = findTarget(root)
        if (target == null) {
            idle++
            if (!scrollDown(root) && idle > 5) { stop(); return }
            handler.postDelayed({ tick() }, delay + 260)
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
                handler.postDelayed({ tick() }, delay + 260)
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
            onUpdate?.invoke(count)
            idle = 0
            if (mode == MODE_UNFOLLOW) {
                handler.postDelayed({ confirmUnfollow() }, 330)
                handler.postDelayed({ tick() }, delay + 430)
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
                return n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return false
    }
}
