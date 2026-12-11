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

        private const val MAX_STROKES = 8
        private val SUGGESTED = arrayOf(
            "Suggested", "Suggested accounts", "Suggested for you",
            "You may know", "Others you may know", "Suggested users"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var state = STATE_IDLE
    private var mode = MODE_FOLLOW
    private var tapGap = 140L
    private var count = 0
    private var emptyRounds = 0
    private var stuck = 0
    private var lastFirstKey = ""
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
        if (collectTargets(root).size >= 2) {
            armed = false
            start()
        }
    }

    fun configure(m: Int, d: Long) {
        mode = m
        tapGap = d.coerceIn(70L, 5000L)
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
        emptyRounds = 0
        stuck = 0
        lastFirstKey = ""
        state = STATE_RUNNING
        emit()
        handler.postDelayed({ cycle() }, 500)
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
        handler.postDelayed({ cycle() }, 300)
    }

    fun restart() {
        handler.removeCallbacksAndMessages(null)
        count = 0
        emptyRounds = 0
        stuck = 0
        lastFirstKey = ""
        state = STATE_RUNNING
        emit()
        topScrolls = 90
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
                handler.postDelayed({ cycle() }, 300)
                return
            }
            topScrolls--
            handler.postDelayed(this, 70)
        }
    }

    private fun cycle() {
        if (state != STATE_RUNNING) return
        val root = rootInActiveWindow
        if (root == null) {
            handler.postDelayed({ cycle() }, 200)
            return
        }

        val all = collectTargets(root)
        val boundary = suggestedY(root)
        val targets =
            if (boundary > 0) all.filter { it.second.top < boundary } else all

        if (boundary > 0 && targets.isEmpty()) {
            state = STATE_DONE
            emit()
            return
        }

        if (targets.isEmpty()) {
            emptyRounds++
            if (!scrollDown(root) && emptyRounds > 2) {
                state = STATE_DONE
                emit()
                return
            }
            handler.postDelayed({ cycle() }, 300)
            return
        }
        emptyRounds = 0

        val firstKey = targets.first().second.top.toString()
        if (firstKey == lastFirstKey) stuck++ else stuck = 0
        lastFirstKey = firstKey
        if (stuck >= 3) {
            stuck = 0
            lastFirstKey = ""
            scrollDown(root)
            handler.postDelayed({ cycle() }, 320)
            return
        }

        if (mode == MODE_UNFOLLOW) {
            unfollowStep(targets, 0)
        } else {
            tapBatch(targets)
        }
    }

    private fun tapBatch(targets: List<Pair<AccessibilityNodeInfo, Rect>>) {
        if (state != STATE_RUNNING) return
        val chunk = targets.take(MAX_STROKES)
        if (chunk.isEmpty()) return

        val builder = GestureDescription.Builder()
        var offset = 0L
        for (item in chunk) {
            val r = item.second
            val path = Path()
            path.moveTo(r.exactCenterX(), r.exactCenterY())
            builder.addStroke(
                GestureDescription.StrokeDescription(path, offset, 26)
            )
            offset += tapGap
        }
        dispatchGesture(builder.build(), null, null)
        count += chunk.size
        emit()
        handler.postDelayed({ cycle() }, offset + 220)
    }

    private fun unfollowStep(targets: List<Pair<AccessibilityNodeInfo, Rect>>, i: Int) {
        if (state != STATE_RUNNING) return
        if (i >= targets.size) {
            cycle()
            return
        }
        val clickable = clickableOf(targets[i].first)
        if (clickable != null &&
            clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            count++
            emit()
            waitForDialog(0) { unfollowStep(targets, i + 1) }
        } else {
            handler.postDelayed({ unfollowStep(targets, i + 1) }, 50)
        }
    }

    private fun waitForDialog(tries: Int, next: () -> Unit) {
        if (state != STATE_RUNNING) return
        if (tries > 12) {
            handler.postDelayed(next, 60)
            return
        }
        if (confirmUnfollow()) {
            handler.postDelayed(next, tapGap.coerceAtMost(120))
            return
        }
        handler.postDelayed({ waitForDialog(tries + 1, next) }, 40)
    }

    private fun collectTargets(root: AccessibilityNodeInfo):
            List<Pair<AccessibilityNodeInfo, Rect>> {
        val want = if (mode == MODE_FOLLOW) "Follow" else "Following"
        val floor = screenH * 0.14f
        val found = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val label = n.text?.toString() ?: n.contentDescription?.toString()
            if (label == want) {
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.top > floor && r.width() > 40 && r.height() > 20) {
                    found.add(Pair(n, r))
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        found.sortBy { it.second.top }
        return found
    }

    private fun suggestedY(root: AccessibilityNodeInfo): Int {
        var best = -1
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val label = n.text?.toString()
            if (label != null && SUGGESTED.any { it.equals(label, true) }) {
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.top > 0 && (best < 0 || r.top < best)) best = r.top
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return best
    }

    private fun confirmUnfollow(): Boolean {
        for (w in windows) {
            val root = w.root ?: continue
            val node = findByText(root, "Unfollow") ?: continue
            val target = clickableOf(node) ?: node
            if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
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
                if (n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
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
            .addStroke(GestureDescription.StrokeDescription(path, 0, 190))
            .build()
        return dispatchGesture(gesture, null, null)
    }
}
