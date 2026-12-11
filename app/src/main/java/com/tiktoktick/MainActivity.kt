package com.tiktoktick

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private var mode = AutoService.MODE_FOLLOW
    private var delay = 220L
    private lateinit var cardFollow: View
    private lateinit var cardUnfollow: View
    private lateinit var speedLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        cardFollow = findViewById(R.id.cardFollow)
        cardUnfollow = findViewById(R.id.cardUnfollow)
        speedLabel = findViewById(R.id.speedLabel)

        cardFollow.setOnClickListener { select(AutoService.MODE_FOLLOW) }
        cardUnfollow.setOnClickListener { select(AutoService.MODE_UNFOLLOW) }
        select(AutoService.MODE_FOLLOW)

        findViewById<SeekBar>(R.id.speed).setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) {
                    delay = (100 + p * 7).toLong()
                    speedLabel.text = delay.toString() + " ms per action"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })

        findViewById<View>(R.id.btnStart).setOnClickListener { begin() }
    }

    private fun select(m: Int) {
        mode = m
        cardFollow.isSelected = m == AutoService.MODE_FOLLOW
        cardUnfollow.isSelected = m == AutoService.MODE_UNFOLLOW
    }

    private fun begin() {
        if (!accessibilityOn()) {
            Toast.makeText(this, "Turn on TikTokTick in Accessibility, then come back",
                Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow 'Display over other apps' for TikTokTick",
                Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        ContextCompat.startForegroundService(
            this,
            Intent(this, BubbleService::class.java)
                .putExtra("mode", mode)
                .putExtra("delay", delay))

        Toast.makeText(this,
            "Bubble is up. Open TikTok, go to the list, then tap the bubble.",
            Toast.LENGTH_LONG).show()

        launchTikTok()
        moveTaskToBack(true)
    }

    private fun launchTikTok() {
        for (pkg in listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")) {
            val i = packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) { startActivity(i); return }
        }
    }

    private fun accessibilityOn(): Boolean {
        val s = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains(packageName + "/" + AutoService::class.java.name)
    }
}
