package com.geminidub.app

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.abs

/** دکمه شناور همصدا (۲.۲.۰): زبانه چسبان لبه صفحه که با لمس به دکمه شیشه‌ای شروع/مکث/توقف باز می‌شود */
class FloatService : Service() {
    private var wm: WindowManager? = null
    private var root: FrameLayout? = null
    private var stickyImg: ImageView? = null
    private var glassImg: ImageView? = null
    private var glassBox: FrameLayout? = null
    private var glassLabel: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false
    private val handler = Handler(Looper.getMainLooper())
    private val collapseRunnable = Runnable { collapse() }
    private var appliedExpandedDp = -1
    private var appliedMiniWDp = -1
    private val pollRunnable = object : Runnable {
        override fun run() {
            updateLabel()
            // اعمال زندهٔ تغییر اندازه از تنظیمات
            if (expandedDp() != appliedExpandedDp || miniWDp() != appliedMiniWDp) applySizes()
            handler.postDelayed(this, 1000)
        }
    }

    /** اندازه‌های تنظیمات را روی دکمهٔ شناور اعمال می‌کند (زنده، بدون ری‌استارت) */
    private fun applySizes() {
        appliedExpandedDp = expandedDp(); appliedMiniWDp = miniWDp()
        stickyImg?.layoutParams = FrameLayout.LayoutParams(dp(miniWDp()), dp(miniHDp()))
        glassImg?.layoutParams = FrameLayout.LayoutParams(dp(expandedDp()), dp(expandedDp()))
        glassBox?.layoutParams = FrameLayout.LayoutParams(dp(expandedDp()), dp(expandedDp()))
        glassLabel?.layoutParams = FrameLayout.LayoutParams(
            dp(expandedDp()), dp(40), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(expandedDp() * 16 / 150) }
        val p = params ?: return
        val w = if (expanded) dp(expandedDp()) else dp(miniWDp())
        val h = if (expanded) dp(expandedDp()) else dp(miniHDp())
        p.x = p.x.coerceIn(0, maxOf(0, resources.displayMetrics.widthPixels - w))
        p.y = p.y.coerceIn(0, maxOf(0, resources.displayMetrics.heightPixels - h))
        root?.requestLayout()
        try { wm?.updateViewLayout(root, p) } catch (e: Exception) {}
        if (!expanded) snapToEdge()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    /** اندازهٔ دکمهٔ باز (dp) از تنظیمات؛ پیش‌فرض ۱۵۰ */
    private fun expandedDp(): Int =
        getSharedPreferences("gld", MODE_PRIVATE).getInt("floatBtnSize", 150).coerceIn(110, 220)
    /** پهنای زبانهٔ مینیمایز (dp) از تنظیمات؛ پیش‌فرض ۶۴ (قبلاً ۴۶ بود و خیلی کوچک بود) */
    private fun miniWDp(): Int =
        getSharedPreferences("gld", MODE_PRIVATE).getInt("floatMiniSize", 64).coerceIn(40, 110)
    private fun miniHDp(): Int = miniWDp() * 2
    private fun fa(): Boolean =
        (getSharedPreferences("gld", MODE_PRIVATE).getString("appLang", "fa") ?: "fa") == "fa"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        if (root == null) show() else applySizes()
        return START_STICKY
    }

    private fun show() {
        wm = getSystemService(WindowManager::class.java)
        val frame = FrameLayout(this)
        val sticky = ImageView(this).apply {
            setImageResource(R.drawable.btn_float_sticky)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        frame.addView(sticky, FrameLayout.LayoutParams(dp(miniWDp()), dp(miniHDp())))

        val glass = FrameLayout(this).apply { visibility = View.GONE }
        val gImg = ImageView(this).apply {
            setImageResource(R.drawable.btn_float_glass)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        glass.addView(gImg, FrameLayout.LayoutParams(dp(expandedDp()), dp(expandedDp())))
        val label = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 2f, 0xCC000000.toInt())
        }
        glass.addView(label, FrameLayout.LayoutParams(dp(expandedDp()), dp(40), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(expandedDp() * 16 / 150)
        })
        frame.addView(glass, FrameLayout.LayoutParams(dp(expandedDp()), dp(expandedDp())))
        stickyImg = sticky; glassImg = gImg; glassBox = glass; glassLabel = label; root = frame

        val screenW = resources.displayMetrics.widthPixels
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = screenW - dp(miniWDp())
            y = resources.displayMetrics.heightPixels / 3
        }
        params = p
        appliedExpandedDp = expandedDp(); appliedMiniWDp = miniWDp()
        attachTouch(frame)
        try { wm?.addView(frame, p) } catch (e: Exception) { stopSelf(); return }
        handler.post(pollRunnable)
        updateLabel()
    }

    private fun updateLabel() {
        val running = DubService.isRunning
        glassLabel?.text = when {
            running && DubService.isPaused && fa() -> "⏸ مکث — برای ادامه بزنید"
            running && DubService.isPaused -> "⏸ Paused — tap to resume"
            running && DubService.isReady && fa() -> "✓ آماده — پلی کنید"
            running && DubService.isReady -> "✓ Ready — press play"
            running && fa() -> "… در حال اتصال"
            running -> "… Connecting"
            fa() -> "▶ شروع دوبله"
            else -> "▶ Start dubbing"
        }
        glassLabel?.setTextColor(if (running && DubService.isReady) 0xFF9BE29B.toInt() else if (running) 0xFFFFB27A.toInt() else 0xFFFFFFFF.toInt())
    }

    private fun expand() {
        if (expanded) return
        expanded = true
        glassBox?.animate()?.cancel()
        stickyImg?.visibility = View.GONE
        glassBox?.visibility = View.VISIBLE
        glassBox?.alpha = 0f; glassBox?.scaleX = 0.7f; glassBox?.scaleY = 0.7f
        glassBox?.animate()?.alpha(1f)?.scaleX(1f)?.scaleY(1f)?.setDuration(220)?.start()
        // نگه‌داشتن داخل صفحه
        val p = params ?: return
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        p.x = p.x.coerceIn(0, maxOf(0, screenW - dp(expandedDp())))
        p.y = p.y.coerceIn(0, maxOf(0, screenH - dp(expandedDp())))
        try { wm?.updateViewLayout(root, p) } catch (e: Exception) {}
        updateLabel()
        handler.removeCallbacks(collapseRunnable)
        handler.postDelayed(collapseRunnable, 4500)
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        glassBox?.animate()?.cancel()
        glassBox?.animate()?.alpha(0f)?.scaleX(0.7f)?.scaleY(0.7f)?.setDuration(180)
            ?.withEndAction {
                // cancel() هم این اکشن را اجرا می‌کند؛ اگر در این فاصله دوباره باز شده، دست نزن
                if (!expanded) {
                    glassBox?.visibility = View.GONE
                    stickyImg?.visibility = View.VISIBLE
                    snapToEdge()
                }
            }?.start()
    }

    private fun snapToEdge() {
        val p = params ?: return
        val screenW = resources.displayMetrics.widthPixels
        val w = if (expanded) dp(expandedDp()) else dp(miniWDp())
        val targetX = if (p.x + w / 2 < screenW / 2) 0 else screenW - w
        val startX = p.x
        val anim = android.animation.ValueAnimator.ofInt(startX, targetX).setDuration(220)
        anim.addUpdateListener {
            p.x = it.animatedValue as Int
            try { wm?.updateViewLayout(root, p) } catch (e: Exception) {}
        }
        anim.start()
        // زبانه در لبه چپ برعکس شود تا به صفحه بچسبد
        stickyImg?.scaleX = if (targetX == 0) -1f else 1f
    }

    private fun onTap() {
        if (!expanded) { expand(); return }
        handler.removeCallbacks(collapseRunnable)
        if (DubService.isRunning && DubService.isPaused) {
            try { startService(Intent(this, DubService::class.java).setAction(DubService.ACTION_TOGGLE_PAUSE)) } catch (e: Exception) {}
            updateLabel()
            handler.postDelayed(collapseRunnable, 1200)
        } else if (DubService.isRunning) {
            try { startService(Intent(this, DubService::class.java).setAction(DubService.ACTION_STOP)) } catch (e: Exception) {}
            updateLabel()
            handler.postDelayed(collapseRunnable, 1200)
        } else {
            val i = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("autostart", true)
            }
            startActivity(i)
            collapse()
        }
    }

    private fun attachTouch(view: View) {
        var downX = 0f; var downY = 0f; var startPx = 0; var startPy = 0; var moved = false
        view.setOnTouchListener { _, ev ->
            val p = params ?: return@setOnTouchListener false
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; startPx = p.x; startPy = p.y; moved = false
                    handler.removeCallbacks(collapseRunnable)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt(); val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    if (moved) {
                        val w = if (expanded) dp(expandedDp()) else dp(miniWDp())
                        val h = if (expanded) dp(expandedDp()) else dp(miniHDp())
                        p.x = (startPx + dx).coerceIn(0, maxOf(0, resources.displayMetrics.widthPixels - w))
                        p.y = (startPy + dy).coerceIn(0, maxOf(0, resources.displayMetrics.heightPixels - h))
                        try { wm?.updateViewLayout(root, p) } catch (e: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!moved) onTap()
                    else {
                        snapToEdge()
                        if (expanded) handler.postDelayed(collapseRunnable, 4500)
                    }
                    true
                }
                else -> false
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val p = params ?: return
        val w = if (expanded) dp(expandedDp()) else dp(miniWDp())
        val h = if (expanded) dp(expandedDp()) else dp(miniHDp())
        p.x = p.x.coerceIn(0, maxOf(0, resources.displayMetrics.widthPixels - w))
        p.y = p.y.coerceIn(0, maxOf(0, resources.displayMetrics.heightPixels - h))
        try { wm?.updateViewLayout(root, p) } catch (e: Exception) {}
        if (!expanded) snapToEdge()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        root?.let { try { wm?.removeView(it) } catch (e: Exception) {} }
        root = null
        super.onDestroy()
    }
}
