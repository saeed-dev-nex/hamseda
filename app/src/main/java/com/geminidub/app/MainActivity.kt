package com.geminidub.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import kotlin.concurrent.thread
import kotlin.math.abs

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private var fa = true
    private var dark = true
    private val handler = Handler(Looper.getMainLooper())
    private var font: Typeface? = null
    private var fontBold: Typeface? = null

    // پالت
    private val orange = 0xFFD95D28.toInt()
    private val orangeLight = 0xFFF07B3F.toInt()
    private val bg get() = if (dark) 0xFF141414.toInt() else 0xFFF7F2ED.toInt()
    private val card get() = if (dark) 0xFF1E1B19.toInt() else 0xFFFFFFFF.toInt()
    private val cardBorder get() = if (dark) 0xFF3D2C22.toInt() else 0xFFE7D9CE.toInt()
    private val textMain get() = if (dark) 0xFFF6EFE9.toInt() else 0xFF2A1B12.toInt()
    private val textMuted get() = if (dark) 0xFFB9ACA1.toInt() else 0xFF7D6B5E.toInt()
    private val fieldBg get() = if (dark) 0xFF211D1B.toInt() else 0xFFFFFFFF.toInt()
    private val navBg get() = if (dark) 0xFF35322F.toInt() else 0xFFEFE7DF.toInt()
    private val headerTop get() = if (dark) 0xFF33201A.toInt() else 0xFFFFFFFF.toInt()
    private val headerBot get() = if (dark) 0xFF181210.toInt() else 0xFFF3EAE2.toInt()

    private fun s(faText: String, enText: String) = if (fa) faText else enText
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // داده‌های ثابت (مثل نسخه قبلی)
    private val langNames = arrayOf("فارسی", "English", "العربية", "Türkçe", "Español", "Français", "Deutsch", "Русский", "中文", "日本語", "한국어", "हिन्दी")
    private val langCodes = arrayOf("fa", "en", "ar", "tr", "es", "fr", "de", "ru", "zh-Hans", "ja", "ko", "hi")
    private val toneNamesFa = arrayOf("طبیعی و انسانی (دوبلور)", "محاوره‌ای", "رسمی", "خنثی / آموزشی", "سینمایی", "کودک")
    private val toneNamesEn = arrayOf("Natural & human (dubber)", "Colloquial", "Formal", "Neutral / educational", "Cinematic", "Kids")
    private val toneCodes = arrayOf("natural", "colloquial", "formal", "neutral", "cinematic", "kids")
    private val modelNames = arrayOf("Live Translate (پیش‌فرض)", "Live Translate 3.5 Preview", "Gemini Live (ایجنت)")
    private val modelNamesEn = arrayOf("Live Translate (default)", "Live Translate 3.5 Preview", "Gemini Live (agent)")
    private val modelCodes = arrayOf("gemini-4-live-translate", "gemini-3.5-live-translate-preview", "gemini-4-live")
    private val voiceNames = arrayOf("Zephyr", "Puck", "Charon", "Kore", "Fenrir", "Leda", "Orus", "Aoede", "Callirrhoe", "Autonoe", "Enceladus", "Iapetus", "Umbriel", "Algieba", "Despina", "Erinome", "Algenib", "Rasalgethi", "Laomedeia", "Alnilam", "Schedar", "Gacrux", "Pulcherrima", "Achird", "Zubenelgenubi", "Vindemiatrix", "Sadachbia", "Sadaltager", "Sulafat")
    private val bufferNamesFa = arrayOf("متعادل (۱ ثانیه)", "کم‌تأخیر (۰٫۵ ثانیه)", "کاملاً روان (۲ ثانیه)")
    private val bufferNamesEn = arrayOf("Balanced (1s)", "Low latency (0.5s)", "Fully smooth (2s)")
    private val bufferValues = arrayOf(1000, 500, 2000)
    private val outputNamesFa = arrayOf("خودکار (هندزفری در اولویت)", "هندزفری / ایرپاد", "بلندگوی گوشی")
    private val outputNamesEn = arrayOf("Auto (headset first)", "Headset / AirPods", "Phone speaker")
    private val outputCodes = arrayOf("auto", "headset", "speaker")
    private val channelNamesFa = arrayOf("حجم مستقل (پیش‌فرض)", "کیفیت بالا روی ایرپاد (A2DP)")
    private val channelNamesEn = arrayOf("Independent volume (default)", "High quality on AirPods (A2DP)")
    private val channelCodes = arrayOf("voice", "media")
    private val autoStopNamesFa = arrayOf("خاموش", "۱۵ دقیقه", "۳۰ دقیقه", "۴۵ دقیقه", "۶۰ دقیقه", "۹۰ دقیقه", "۱۲۰ دقیقه")
    private val autoStopNamesEn = arrayOf("Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "90 minutes", "120 minutes")
    private val autoStopValues = arrayOf(0, 15, 30, 45, 60, 90, 120)

    // وضعیت UI
    private var currentPage = 0
    private var settingsTab = 0
    private lateinit var contentBox: FrameLayout
    private lateinit var titleText: TextView
    private lateinit var titleIcon: ImageView
    private val pages = arrayOfNulls<View>(4)
    private val navIcons = ArrayList<ImageView>()
    private val navBoxes = ArrayList<FrameLayout>()
    private var dialAnimator: ObjectAnimator? = null
    private var dialImg: ImageView? = null
    private var startLabel: TextView? = null
    private var statusText: TextView? = null
    private var statsText: TextView? = null
    private var toneField: TextView? = null
    private var apiHintBox: LinearLayout? = null
    private var captionText: TextView? = null
    private var keyStatusText: TextView? = null
    private var apiKeyField: EditText? = null
    private var saveKeySwitch: Switch? = null
    private var selectedFormat = "m4a"
    private var waveform: WaveformView? = null
    private var playBtn: TextView? = null
    private var seekBar: SeekBar? = null
    private var timeCur: TextView? = null
    private var timeTotal: TextView? = null
    private var dlTitle: TextView? = null
    private var dlMeta: TextView? = null
    private var dlInfo: TextView? = null
    private var dlReady: TextView? = null
    private val chipViews = HashMap<String, TextView>()
    private var saveLocText: TextView? = null
    private var floatGrantBtn: TextView? = null
    private var pauseBtn: TextView? = null
    private var outputStatusText: TextView? = null
    @Volatile private var peaksComputing = false
    private var lastPeaksAt = 0L
    private var pendingAutostart = false

    // پخش پیش‌نمایش
    @Volatile private var playing = false
    @Volatile private var playGeneration = 0
    @Volatile private var playPosMs = 0L
    private var playThread: Thread? = null
    private var playTrack: AudioTrack? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("gld", MODE_PRIVATE)
        // کلید جلسه‌ای: فقط با اجرای تازه پاک می‌شود، نه با recreate (تغییر تم/زبان)
        if (savedInstanceState == null && prefs.getBoolean("apiKeySessionOnly", false)) {
            prefs.edit().remove("apiKey").putBoolean("apiKeySessionOnly", false).apply()
        }
        fa = (prefs.getString("appLang", "fa") ?: "fa") == "fa"
        dark = prefs.getBoolean("darkMode", true)
        selectedFormat = prefs.getString("dlFormat", "m4a") ?: "m4a"
        if (selectedFormat == "mp3") selectedFormat = "m4a"
        try {
            font = resources.getFont(R.font.vazirmatn)
            fontBold = resources.getFont(R.font.vazirmatn_bold)
        } catch (e: Exception) {}
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (!dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        // autostart فقط در اجرای تازه؛ وگرنه تغییر تم/زبان (recreate) دوباره مجوز ضبط می‌خواهد
        pendingAutostart = savedInstanceState == null && intent?.getBooleanExtra("autostart", false) == true
        if (savedInstanceState != null) {
            currentPage = savedInstanceState.getInt("uiPage", 0).coerceIn(0, 3)
            settingsTab = savedInstanceState.getInt("uiTab", 0).coerceIn(0, 2)
        }
        if (!prefs.getBoolean("onboardingSeen", false)) showOnboarding() else buildMain()
        pollStatus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("uiPage", currentPage)
        outState.putInt("uiTab", settingsTab)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra("autostart", false) == true) {
            if (pages[0] == null) pendingAutostart = true else onStartClicked()
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("floating", false) && Settings.canDrawOverlays(this)) {
            try { startService(Intent(this, FloatService::class.java)) } catch (e: Exception) {}
        }
        floatGrantBtn?.let { updateFloatGrant(it) }
        refreshDynamic()
    }

    override fun onDestroy() {
        stopPlayback()
        dialAnimator?.cancel()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------- کمک‌ابزارهای ساخت UI ----------
    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color); cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun tv(text: String, size: Float = 15f, color: Int = textMain, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            typeface = if (bold) (fontBold ?: Typeface.DEFAULT_BOLD) else (font ?: Typeface.DEFAULT)
            layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

    private fun ll(vertical: Boolean = true): LinearLayout = LinearLayout(this).apply {
        orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private fun lp(w: Int, h: Int, gravity: Int = -1): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply { if (gravity >= 0) this.gravity = gravity }

    private fun bigButton(text: String, color: Int, onClick: () -> Unit): TextView =
        tv(text, 18f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(color, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            setOnClickListener { pressAnim(this); onClick() }
        }

    private fun pressAnim(v: View) {
        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90)
            .withEndAction { v.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start()
    }

    private fun dropdown(current: String, options: Array<String>, onPick: (Int) -> Unit): TextView {
        val field = tv("", 15f, orangeLight, true).apply {
            background = rounded(fieldBg, 10, cardBorder, 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
        }
        fun render(v: String) { field.text = if (fa) "$v   ▾" else "▾   $v" }
        render(current)
        field.setOnClickListener {
            val dlg = AlertDialog.Builder(this, if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert)
                .setItems(options) { _, which -> render(options[which]); onPick(which) }
                .create()
            dlg.show()
        }
        field.tag = { v: String -> render(v) }
        return field
    }

    @Suppress("UNCHECKED_CAST")
    private fun setDropdown(field: TextView?, value: String) {
        (field?.tag as? ((String) -> Unit))?.invoke(value)
    }

    private fun styledSwitch(checked: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            isChecked = checked
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
            trackTintList = ColorStateList(states, intArrayOf(orange, if (dark) 0xFF555049.toInt() else 0xFFD8CFC4.toInt()))
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }

    private fun styledCheck(checked: Boolean, onChange: (Boolean) -> Unit): CheckBox =
        CheckBox(this).apply {
            isChecked = checked
            buttonTintList = ColorStateList.valueOf(orange)
            setOnCheckedChangeListener { _, c -> onChange(c) }
        }

    private fun sliderRow(label: String, min: Int, max: Int, value: Int, format: (Int) -> String, onChange: (Int) -> Unit): LinearLayout {
        val box = ll()
        val head = ll(false)
        val valueTv = tv(format(value), 13f, textMuted)
        val labelTv = tv(label, 14f, textMain)
        head.addView(labelTv, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        head.addView(valueTv)
        val seek = SeekBar(this).apply {
            this.max = max - min; progress = value - min
            progressTintList = ColorStateList.valueOf(orange)
            thumbTintList = ColorStateList.valueOf(orangeLight)
            progressBackgroundTintList = ColorStateList.valueOf(if (dark) 0xFF4A443F.toInt() else 0xFFE0D5C9.toInt())
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + min; valueTv.text = format(v); onChange(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        box.addView(head)
        box.addView(seek, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.tag = seek
        return box
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun savePref(block: SharedPreferences.Editor.() -> Unit) {
        val e = prefs.edit(); e.block(); e.apply()
    }

    private fun pushLive() {
        DubService.liveDubGain = prefs.getInt("dubVol", 150) / 100f
        DubService.liveOrigMix = prefs.getInt("origMix", 0) / 100f
        DubService.liveSyncDelaySec = prefs.getFloat("syncDelay", 0f)
        DubService.liveSpeed = prefs.getInt("speedPct", 100) / 100f
        DubService.liveCaptionSize = prefs.getInt("captionSize", 17)
        DubService.liveSilenceGate = prefs.getBoolean("silenceGate", false)
        DubService.liveMuteDub = prefs.getBoolean("muteDub", false)
        // جبران حجم دوبله در کانال مدیا تا اسلایدر صدای اصلی روی دوبله اثر نگذارد
        val mediaPct = prefs.getInt("mediaVol", 50).coerceIn(0, 100)
        DubService.liveDubCompensation =
            if ((prefs.getString("audioChannel", "voice") ?: "voice") == "media" && mediaPct in 1..99)
                minOf(100f / mediaPct, 2.5f) else 1f
    }

    private fun togglePause() {
        if (!DubService.isRunning) {
            toast(s("دوبله‌ای در حال اجرا نیست.", "No dub is running."))
            return
        }
        val intent = Intent(this, DubService::class.java).setAction(DubService.ACTION_TOGGLE_PAUSE)
        try { startForegroundService(intent) } catch (e: Exception) { startService(intent) }
        handler.postDelayed({ refreshDynamic() }, 350)
    }

    private fun shareSaved(uriText: String, mime: String) {
        if (uriText.isEmpty()) {
            toast(s("فایل ذخیره شد ولی اشتراک‌گذاری آن ممکن نشد.", "Saved, but sharing isn't available for it."))
            return
        }
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, Uri.parse(uriText))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, s("اشتراک‌گذاری همصدا", "Share Hamseda file")))
        } catch (e: Exception) {
            toast(s("اشتراک‌گذاری ممکن نشد.", "Sharing failed."))
        }
    }

    // ---------- اسلایدر معرفی ----------
    private fun showOnboarding() {
        val slides = intArrayOf(R.drawable.slide1, R.drawable.slide2, R.drawable.slide3, R.drawable.slide4, R.drawable.slide5, R.drawable.slide6, R.drawable.slide7)
        var idx = 0
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF0D0B0A.toInt()) }
        val imgA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(slides[0]) }
        val imgB = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(imgA, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(imgB, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var front = imgA; var back = imgB
        fun finish() {
            savePref { putBoolean("onboardingSeen", true) }
            buildMain()
        }
        fun go(next: Int) {
            if (next >= slides.size) { finish(); return }
            if (next < 0) return
            val dir = if (next > idx) 1 else -1
            idx = next
            back.setImageResource(slides[idx])
            back.alpha = 0f
            back.translationX = dp(60 * dir).toFloat()
            back.animate().alpha(1f).translationX(0f).setDuration(380)
                .setInterpolator(DecelerateInterpolator()).start()
            front.animate().alpha(0f).translationX(dp(-40 * dir).toFloat()).setDuration(380).start()
            val tmp = front; front = back; back = tmp
        }
        var downX = 0f; var downY = 0f; var downT = 0L
        root.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; downT = System.currentTimeMillis(); true }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX
                    val dt = System.currentTimeMillis() - downT
                    when {
                        dx < -dp(50) -> go(idx + 1)
                        dx > dp(50) -> go(idx - 1)
                        dt < 350 && abs(ev.y - downY) < dp(40) -> {
                            // لمس ناحیه فلش/شروع (پایین صفحه) یا هر لمس کوتاه = بعدی
                            go(idx + 1)
                        }
                    }
                    true
                }
                else -> true
            }
        }
        setContentView(root)
    }

    // ---------- پوسته اصلی: هدر + محتوا + ناوبری پایین ----------
    private fun buildMain() {
        val root = ll().apply { setBackgroundColor(bg) }
        // هدر
        val header = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(headerTop, headerBot))
            layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.app_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        header.addView(logo, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(12)
        })
        val titleRow = ll(false).apply { gravity = Gravity.CENTER }
        titleIcon = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        titleText = tv("", 21f, textMain, true)
        titleRow.addView(titleText)
        titleRow.addView(titleIcon, lp(dp(24), dp(24)).apply { marginStart = dp(8) })
        header.addView(titleRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        val helpBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_help)
            scaleType = ImageView.ScaleType.FIT_CENTER
            if (!dark) setColorFilter(orange)
            isClickable = true
            setOnClickListener { pressAnim(this); showHelp() }
        }
        header.addView(helpBtn, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(14)
        })
        root.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(66)))
        root.addView(View(this).apply { setBackgroundColor(cardBorder) }, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        contentBox = FrameLayout(this)
        root.addView(contentBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f })

        // ناوبری پایین کپسولی
        val navWrap = FrameLayout(this)
        val nav = ll(false).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(if (dark) 0xFF45413D.toInt() else 0xFFF6EFE7.toInt(), navBg)).apply { cornerRadius = dp(32).toFloat() }
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val navRes = intArrayOf(R.drawable.ic_home, R.drawable.ic_caption, R.drawable.ic_mic, R.drawable.ic_settings)
        navIcons.clear(); navBoxes.clear()
        for (i in 0..3) {
            val box = FrameLayout(this).apply { isClickable = true }
            val icon = ImageView(this).apply {
                setImageResource(navRes[i]); scaleType = ImageView.ScaleType.FIT_CENTER
            }
            box.addView(icon, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            box.setOnClickListener { showPage(i) }
            nav.addView(box, lp(dp(64), dp(48)))
            if (i < 3) nav.addView(View(this).apply {
                setBackgroundColor(if (dark) 0xFF5A554F.toInt() else 0xFFD9CBBD.toInt())
            }, lp(dp(1), dp(28)))
            navIcons.add(icon); navBoxes.add(box)
        }
        navWrap.addView(nav, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            topMargin = dp(6); bottomMargin = dp(14)
        })
        root.addView(navWrap, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        showPage(currentPage, animate = false)
        if (pendingAutostart) {
            pendingAutostart = false
            handler.postDelayed({ onStartClicked() }, 400)
        }
    }

    private fun pageTitle(i: Int): Pair<String, Int> = when (i) {
        0 -> s("صفحه اصلی", "Home") to R.drawable.ic_home
        1 -> s("زیرنویس", "Captions") to R.drawable.ic_caption
        2 -> s("دانلود دوبله", "Download dub") to R.drawable.ic_mic
        else -> s("تنظیمات", "Settings") to R.drawable.ic_settings
    }

    private fun showPage(i: Int, animate: Boolean = true) {
        currentPage = i
        val (title, iconRes) = pageTitle(i)
        titleText.text = title
        titleIcon.setImageResource(iconRes)
        if (!dark) titleIcon.setColorFilter(textMain) else titleIcon.clearColorFilter()
        for (j in 0..3) {
            val active = j == i
            navBoxes[j].background = if (active) rounded(orange, 24) else null
            navIcons[j].setColorFilter(if (active) Color.WHITE else if (dark) 0xFFCFC6BC.toInt() else 0xFF8A7868.toInt())
            if (active && animate) {
                navBoxes[j].scaleX = 0.85f; navBoxes[j].scaleY = 0.85f
                navBoxes[j].animate().scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
        val page = pages[i] ?: buildPage(i).also { pages[i] = it }
        (page.parent as? ViewGroup)?.removeView(page)
        contentBox.removeAllViews()
        contentBox.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (animate) {
            page.alpha = 0f; page.translationX = dp(if (fa) -26 else 26).toFloat()
            page.animate().alpha(1f).translationX(0f).setDuration(300)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        refreshDynamic()
    }

    private fun buildPage(i: Int): View = when (i) {
        0 -> buildHome()
        1 -> buildCaptions()
        2 -> buildDownload()
        else -> buildSettings()
    }

    private fun scrollPage(content: LinearLayout): ScrollView =
        ScrollView(this).apply {
            isFillViewport = true
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

    // ---------- صفحه اصلی ----------
    private fun buildHome(): View {
        val col = ll().apply { setPadding(dp(20), dp(18), dp(20), dp(20)); gravity = Gravity.CENTER_HORIZONTAL }
        val toneRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL }
        toneRow.addView(tv(s("انتخاب لحن دوبله", "Dubbing tone"), 16f, textMain, true),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(14) })
        val toneIdx = toneCodes.indexOf(prefs.getString("tone", "natural")).coerceAtLeast(0)
        toneField = dropdown((if (fa) toneNamesFa else toneNamesEn)[toneIdx], if (fa) toneNamesFa else toneNamesEn) { which ->
            savePref { putString("tone", toneCodes[which]) }
            syncToneFields()
        }
        toneRow.addView(toneField, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        col.addView(toneRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // دکمه بزرگ دایال شروع
        val dialSize = minOf(resources.displayMetrics.widthPixels - dp(70), dp(320))
        val dialBox = FrameLayout(this).apply { isClickable = true }
        dialImg = ImageView(this).apply {
            setImageResource(R.drawable.btn_start_dial)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        dialBox.addView(dialImg, FrameLayout.LayoutParams(dialSize, dialSize, Gravity.CENTER))
        val centerCol = ll().apply { gravity = Gravity.CENTER }
        val mic = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic); setColorFilter(orangeLight)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        centerCol.addView(mic, lp(dp(54), dp(54), Gravity.CENTER_HORIZONTAL))
        startLabel = tv(s("شروع دوبله", "Start dubbing"), 30f, orangeLight, true).apply { gravity = Gravity.CENTER }
        centerCol.addView(startLabel, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(6) })
        dialBox.addView(centerCol, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        dialBox.setOnClickListener {
            dialBox.animate().scaleX(0.95f).scaleY(0.95f).setDuration(110)
                .withEndAction { dialBox.animate().scaleX(1f).scaleY(1f).setDuration(200).start() }.start()
            when {
                DubService.isRunning && DubService.isPaused -> togglePause()
                DubService.isRunning -> stopDub()
                else -> onStartClicked()
            }
        }
        col.addView(dialBox, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(26) })

        // دکمه‌های توقف و مکث
        val stopPauseRow = ll(false).apply { gravity = Gravity.CENTER }
        val stopBtn = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) 0xFF1B1715.toInt() else 0xFFFFFFFF.toInt())
                setStroke(dp(3), orange)
            }
            isClickable = true
            setOnClickListener { pressAnim(this); stopDub() }
        }
        val stopIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_stop); setColorFilter(orangeLight)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        stopBtn.addView(stopIcon, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        stopPauseRow.addView(stopBtn, lp(dp(92), dp(92)))
        pauseBtn = tv("⏸", 26f, orangeLight, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) 0xFF1B1715.toInt() else 0xFFFFFFFF.toInt())
                setStroke(dp(3), orange)
            }
            isClickable = true
            setOnClickListener { pressAnim(this); togglePause() }
        }
        stopPauseRow.addView(pauseBtn, lp(dp(92), dp(92)).apply { marginStart = dp(22) })
        col.addView(stopPauseRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(24) })

        statusText = tv("", 14f, textMuted).apply { gravity = Gravity.CENTER }
        col.addView(statusText, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        statsText = tv("", 13f, textMuted).apply { gravity = Gravity.CENTER }
        col.addView(statsText, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        // افزودن کلید API
        apiHintBox = ll().apply { gravity = Gravity.CENTER_HORIZONTAL }
        apiHintBox!!.addView(tv(s("افزودن کلید API", "Add API key"), 15f, textMain, true).apply { gravity = Gravity.CENTER },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val hintRow = ll(false).apply { gravity = Gravity.CENTER }
        hintRow.addView(tv(s("در صورتی که کلید API را وارد نکردید ", "If you haven't entered your API key, "), 13f, textMuted))
        hintRow.addView(tv(s("اینجا", "tap here"), 13f, orangeLight, true).apply {
            isClickable = true
            setOnClickListener { settingsTab = 0; showPage(3); rebuildSettings() }
        })
        hintRow.addView(tv(s(" کلیک کنید", ""), 13f, textMuted))
        apiHintBox!!.addView(hintRow, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(4) })
        col.addView(apiHintBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        return scrollPage(col)
    }

    private fun syncToneFields() {
        val idx = toneCodes.indexOf(prefs.getString("tone", "natural")).coerceAtLeast(0)
        setDropdown(toneField, (if (fa) toneNamesFa else toneNamesEn)[idx])
    }

    private fun stopDub() {
        startService(Intent(this, DubService::class.java).setAction(DubService.ACTION_STOP))
        statusText?.text = s("متوقف شد", "Stopped")
        handler.postDelayed({ refreshDynamic() }, 600)
    }

    // ---------- صفحه زیرنویس ----------
    private fun buildCaptions(): View {
        val col = ll().apply { setPadding(dp(20), dp(18), dp(20), dp(20)) }
        col.addView(tv(s("دانلود با فرمت SRT.", "Download as SRT."), 16f, textMain, true))
        val dlBtn = bigButton(s("⬇  دانلود زیرنویس", "⬇  Download subtitles"), 0xFF0B3D54.toInt()) {
            if (SessionStore.captionCount() == 0) {
                toast(s("هنوز زیرنویسی ضبط نشده؛ اول یک دوبله انجام دهید.", "No captions recorded yet — run a dub first."))
            } else thread {
                val r = SessionStore.saveSrt(applicationContext)
                runOnUiThread {
                    toast(if (r.ok) s("زیرنویس ذخیره شد: ${r.message} (${formatSize(r.sizeBytes)})", "Saved: ${r.message} (${formatSize(r.sizeBytes)})")
                          else s("ذخیره زیرنویس ناموفق بود.", "Saving subtitles failed."))
                }
            }
        }
        col.addView(dlBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        val copyBtn = bigButton(s("⧉  کپی متن زیرنویس", "⧉  Copy subtitle text"), 0xFF0C4A2E.toInt()) {
            val srt = SessionStore.buildSrt()
            val text = if (srt.isNotEmpty()) srt else DubService.transcriptText()
            if (text.isEmpty()) toast(s("متنی برای کپی نیست.", "Nothing to copy yet."))
            else {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("hamseda-srt", text))
                toast(s("متن زیرنویس کپی شد ✓", "Subtitle text copied ✓"))
            }
        }
        col.addView(copyBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        val shareSrtBtn = bigButton(s("↗  اشتراک‌گذاری زیرنویس SRT", "↗  Share SRT subtitles"), orange) {
            if (SessionStore.captionCount() == 0) {
                toast(s("هنوز زیرنویسی ضبط نشده؛ اول یک دوبله انجام دهید.", "No captions recorded yet — run a dub first."))
            } else thread {
                val r = SessionStore.saveSrt(applicationContext)
                runOnUiThread {
                    if (r.ok) shareSaved(r.uri ?: "", "application/x-subrip")
                    else toast(s("ذخیره زیرنویس ناموفق بود.", "Saving subtitles failed."))
                }
            }
        }
        col.addView(shareSrtBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        val summaryBtn = bigButton(s("✉  اشتراک‌گذاری خلاصهٔ جلسه", "✉  Share session summary"), 0xFF0C4A2E.toInt()) {
            val text = buildString {
                append(s("خلاصهٔ جلسهٔ همصدا", "Hamseda session summary")).append("\n")
                if (SessionStore.sessionLabel.isNotEmpty()) append(SessionStore.sessionLabel).append("\n")
                if (SessionStore.metaLabel.isNotEmpty()) append(SessionStore.metaLabel).append("\n")
                append(s("مدت ضبط: ", "Recorded: ")).append(fmtTime(SessionStore.durationMs)).append("\n")
                append(s("تعداد زیرنویس: ", "Captions: ")).append(SessionStore.captionCount()).append("\n")
                val st = DubService.statsText()
                if (st.isNotEmpty()) append(st).append("\n")
                val tr = DubService.transcriptText().trim()
                if (tr.isNotEmpty()) append("\n").append(tr.take(3000))
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, s("خلاصهٔ جلسهٔ همصدا", "Hamseda session summary"))
                putExtra(Intent.EXTRA_TEXT, text)
            }
            try { startActivity(Intent.createChooser(send, s("اشتراک‌گذاری خلاصهٔ جلسه", "Share session summary"))) }
            catch (e: Exception) { toast(s("برنامه‌ای برای اشتراک‌گذاری پیدا نشد.", "No app found to share with.")) }
        }
        col.addView(summaryBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        col.addView(tv(s("متن زیرنویس", "Subtitle text"), 16f, textMain, true),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(22) })
        val box = ScrollView(this).apply {
            background = rounded(if (dark) 0xFF191715.toInt() else 0xFFFFFFFF.toInt(), 16, if (dark) 0xFF8A7F74.toInt() else cardBorder, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        captionText = tv("", 14f, textMain).apply { setLineSpacing(dp(4).toFloat(), 1f) }
        box.addView(captionText, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(box, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(380)).apply { topMargin = dp(10) })
        return scrollPage(col)
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun fmtTime(ms: Long): String {
        val sec = ms / 1000
        return String.format(java.util.Locale.US, "%02d:%02d", sec / 60, sec % 60)
    }

    // ---------- موج صدا ----------
    inner class WaveformView : View(this@MainActivity) {
        var peaks: FloatArray = FloatArray(0)
        var progress: Float = 0f
        var onSeek: ((Float) -> Unit)? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val n = if (peaks.isEmpty()) 60 else peaks.size
            val w = width.toFloat(); val h = height.toFloat()
            val step = w / n
            paint.strokeWidth = maxOf(2f, step * 0.55f)
            for (i in 0 until n) {
                val v = if (peaks.isEmpty()) 0.12f else peaks[i]
                val x = step * i + step / 2
                val half = maxOf(dp(2).toFloat(), v * h / 2)
                paint.color = if (i.toFloat() / n <= progress) orangeLight
                              else if (dark) 0xFF6E4A36.toInt() else 0xFFE3C3AC.toInt()
                canvas.drawLine(x, h / 2 - half, x, h / 2 + half, paint)
            }
        }
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (ev.action == MotionEvent.ACTION_DOWN || ev.action == MotionEvent.ACTION_MOVE) {
                val f = (ev.x / width).coerceIn(0f, 1f)
                progress = f; invalidate(); onSeek?.invoke(f)
                return true
            }
            return super.onTouchEvent(ev)
        }
    }

    // ---------- صفحه دانلود دوبله ----------
    private fun buildDownload(): View {
        val col = ll().apply { setPadding(dp(20), dp(18), dp(20), dp(20)) }
        val cardBox = ll().apply {
            background = rounded(card, 18, cardBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val headRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL }
        val iconBox = FrameLayout(this).apply { background = rounded(0xFF4A2A1A.toInt(), 12) }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic); setColorFilter(orangeLight)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        iconBox.addView(icon, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        headRow.addView(iconBox, lp(dp(58), dp(58)).apply { marginEnd = dp(14) })
        val titles = ll()
        dlTitle = tv("", 17f, textMain, true)
        dlMeta = tv("", 13f, textMuted)
        titles.addView(dlTitle); titles.addView(dlMeta)
        headRow.addView(titles, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        cardBox.addView(headRow)

        waveform = WaveformView().apply {
            onSeek = { f ->
                val dur = SessionStore.durationMs
                if (dur > 0) { playPosMs = (f * dur).toLong(); updatePlayUi(); if (playing) startPlayback(playPosMs) }
            }
        }
        cardBox.addView(waveform, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(74)).apply { topMargin = dp(14) })

        val seekRow = ll(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        timeCur = tv("00:00", 13f, textMuted)
        timeTotal = tv("00:00", 13f, textMuted)
        seekBar = SeekBar(this).apply {
            max = 1000; progress = 0
            progressTintList = ColorStateList.valueOf(orange)
            thumbTintList = ColorStateList.valueOf(orangeLight)
            progressBackgroundTintList = ColorStateList.valueOf(if (dark) 0xFF4A443F.toInt() else 0xFFE0D5C9.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val dur = SessionStore.durationMs
                    if (dur > 0) {
                        playPosMs = dur * p / 1000
                        waveform?.progress = p / 1000f; waveform?.invalidate()
                        timeCur?.text = fmtTime(playPosMs)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) { if (playing) startPlayback(playPosMs) }
            })
        }
        playBtn = tv("▶", 18f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF5A2E18.toInt()) }
            isClickable = true
            setOnClickListener {
                pressAnim(this)
                if (!SessionStore.hasAudio()) {
                    toast(s("هنوز صدای دوبله‌ای ضبط نشده است.", "No dubbed audio recorded yet."))
                } else if (playing) pausePlayback() else startPlayback(playPosMs)
            }
        }
        seekRow.addView(timeCur)
        seekRow.addView(seekBar, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; marginStart = dp(8); marginEnd = dp(8) })
        seekRow.addView(timeTotal)
        seekRow.addView(playBtn, lp(dp(48), dp(48)).apply { marginStart = dp(10) })
        cardBox.addView(seekRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        fun skipBtn(label: String, deltaMs: Long): TextView = tv(label, 14f, orangeLight, true).apply {
            gravity = Gravity.CENTER
            background = rounded(fieldBg, 20, cardBorder, 1)
            setPadding(dp(20), dp(8), dp(20), dp(8))
            isClickable = true
            setOnClickListener {
                pressAnim(this)
                val dur = SessionStore.durationMs
                if (dur > 0) {
                    playPosMs = (playPosMs + deltaMs).coerceIn(0L, dur)
                    updatePlayUi()
                    if (playing) startPlayback(playPosMs)
                }
            }
        }
        val skipRow = ll(false).apply { gravity = Gravity.CENTER }
        skipRow.addView(skipBtn(s("۱۰ ثانیه عقب ⏪", "⏪ 10s back"), -10000L))
        skipRow.addView(skipBtn(s("⏩ ۱۰ ثانیه جلو", "10s forward ⏩"), 10000L),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(14) })
        cardBox.addView(skipRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        col.addView(cardBox)

        // چیپ‌های فرمت
        val chips = ll(false).apply { gravity = Gravity.CENTER }
        chipViews.clear()
        for (fmt in arrayOf("mp3", "wav", "m4a")) {
            val chip = tv(fmt.uppercase(), 16f, textMain, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(26), dp(10), dp(26), dp(10))
                isClickable = true
                setOnClickListener {
                    if (fmt == "mp3") {
                        toast(s("MP3 در این نسخه پشتیبانی نمی‌شود؛ M4A با کیفیت بالا ذخیره می‌شود.",
                                "MP3 isn't supported in this version; saving as high-quality M4A instead."))
                        selectedFormat = "m4a"
                    } else selectedFormat = fmt
                    savePref { putString("dlFormat", selectedFormat) }
                    refreshChips(); refreshDynamic()
                }
            }
            chipViews[fmt] = chip
            chips.addView(chip, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6); marginEnd = dp(6)
            })
        }
        col.addView(chips, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(22) })
        refreshChips()

        dlInfo = tv("", 14f, textMuted).apply { gravity = Gravity.CENTER }
        col.addView(dlInfo, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })

        val saveBtn = bigButton(s("⬇  ذخیره صوت دوبله", "⬇  Save dubbed audio"), orange) {
            if (!SessionStore.hasAudio()) {
                toast(s("هنوز صدای دوبله‌ای ضبط نشده؛ اول دوبله را شروع کنید.", "No dubbed audio yet — start a dub first."))
            } else {
                toast(s("در حال ذخیره…", "Saving…"))
                thread {
                    val r = try { SessionStore.saveAudio(applicationContext, selectedFormat) }
                            catch (e: Exception) { SessionStore.SaveResult(false, e.message ?: "error") }
                    runOnUiThread {
                        toast(if (r.ok) s("ذخیره شد: ${r.message} (${formatSize(r.sizeBytes)})", "Saved: ${r.message} (${formatSize(r.sizeBytes)})")
                              else s("ذخیره ناموفق بود.", "Saving failed."))
                    }
                }
            }
        }
        col.addView(saveBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })
        val shareAudioBtn = bigButton(s("↗  اشتراک‌گذاری صوت دوبله", "↗  Share dubbed audio"), 0xFF0C4A2E.toInt()) {
            if (!SessionStore.hasAudio()) {
                toast(s("هنوز صدای دوبله‌ای ضبط نشده؛ اول دوبله را شروع کنید.", "No dubbed audio yet — start a dub first."))
            } else {
                toast(s("در حال آماده‌سازی برای اشتراک‌گذاری…", "Preparing to share…"))
                thread {
                    val r = try { SessionStore.saveAudio(applicationContext, selectedFormat) }
                            catch (e: Exception) { SessionStore.SaveResult(false, e.message ?: "error") }
                    runOnUiThread {
                        if (r.ok) shareSaved(r.uri ?: "", if (selectedFormat == "wav") "audio/wav" else "audio/mp4")
                        else toast(s("ذخیره ناموفق بود.", "Saving failed."))
                    }
                }
            }
        }
        col.addView(shareAudioBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        dlReady = tv("", 14f, textMuted).apply { gravity = Gravity.CENTER }
        col.addView(dlReady, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        return scrollPage(col)
    }

    private fun refreshChips() {
        for ((fmt, chip) in chipViews) {
            val active = fmt == selectedFormat
            chip.background = if (active) rounded(orange, 26) else rounded(fieldBg, 26, cardBorder, 1)
            chip.setTextColor(if (active) Color.WHITE else textMain)
        }
    }

    // ---------- پخش پیش‌نمایش PCM ----------
    private fun startPlayback(fromMs: Long) {
        val gen = ++playGeneration
        stopPlaybackThread()
        val file = SessionStore.pcmFile
        if (file == null || !file.exists()) { playing = false; playBtn?.text = "▶"; return }
        playing = true
        playBtn?.text = "⏸"
        playThread = thread(name = "preview") {
            val sr = SessionStore.SAMPLE_RATE
            val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minBuf, sr))
                .setTransferMode(AudioTrack.MODE_STREAM).build()
            playTrack = track
            try {
                RandomAccessFile(file, "r").use { raf ->
                    var posSamples = fromMs * sr / 1000
                    raf.seek(posSamples * 2)
                    track.play()
                    val buf = ByteArray(8192)
                    val startWall = System.currentTimeMillis()
                    val startPos = posSamples
                    var framesWritten = 0L
                    while (playing && gen == playGeneration) {
                        val n = raf.read(buf)
                        if (n <= 0) break
                        var off = 0
                        while (off < n && playing && gen == playGeneration) {
                            val w = track.write(buf, off, n - off)
                            if (w <= 0) break
                            off += w; framesWritten += w / 2
                        }
                        posSamples += n / 2
                        playPosMs = startPos * 1000 / sr + (System.currentTimeMillis() - startWall)
                        if (playPosMs > SessionStore.durationMs) playPosMs = SessionStore.durationMs
                        runOnUiThread { updatePlayUi() }
                    }
                    // صبر تا بافر آخر واقعاً پخش شود، وگرنه stop() انتهای پیش‌نمایش را می‌بُرد
                    var waited = 0
                    while (playing && gen == playGeneration && waited < 3000 &&
                        track.playbackHeadPosition.toLong() < framesWritten) {
                        Thread.sleep(50); waited += 50
                    }
                }
            } catch (e: Exception) {
            } finally {
                try { track.stop() } catch (e: Exception) {}
                try { track.release() } catch (e: Exception) {}
                if (playTrack === track) playTrack = null
                // نخ قدیمی (بعد از seek/پخش دوباره) نباید پخش جدید را خاموش کند
                if (gen == playGeneration) {
                    val finished = playing && playPosMs >= SessionStore.durationMs - 300
                    playing = false
                    runOnUiThread {
                        playBtn?.text = "▶"
                        if (finished) { playPosMs = 0; updatePlayUi() }
                    }
                }
            }
        }
    }

    private fun pausePlayback() {
        playGeneration++
        playing = false
        playBtn?.text = "▶"
        stopPlaybackThread()
    }

    private fun stopPlayback() {
        playGeneration++
        playing = false
        stopPlaybackThread()
    }

    private fun stopPlaybackThread() {
        try { playTrack?.pause(); playTrack?.flush() } catch (e: Exception) {}
    }

    private fun updatePlayUi() {
        val dur = SessionStore.durationMs
        timeCur?.text = fmtTime(playPosMs)
        timeTotal?.text = fmtTime(dur)
        val f = if (dur > 0) (playPosMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
        seekBar?.progress = (f * 1000).toInt()
        waveform?.progress = f
        waveform?.invalidate()
    }

    // ---------- تنظیمات ----------
    private var settingsContent: LinearLayout? = null
    private val tabViews = ArrayList<TextView>()

    private fun buildSettings(): View {
        val col = ll()
        val tabs = ll(false).apply {
            background = if (dark) rounded(0xFF2B2724.toInt(), 0) else rounded(0xFFEFE6DC.toInt(), 0)
        }
        tabViews.clear()
        val names = arrayOf(s("عمومی", "General"), s("تنظیمات دوبله", "Dubbing"), s("پیشرفته", "Advanced"))
        for (i in 0..2) {
            val tab = tv(names[i], 16f, textMain, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(14), dp(8), dp(14))
                isClickable = true
                setOnClickListener { settingsTab = i; rebuildSettings() }
            }
            tabViews.add(tab)
            tabs.addView(tab, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        }
        col.addView(tabs, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        settingsContent = ll().apply { setPadding(dp(20), dp(16), dp(20), dp(24)) }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(settingsContent, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f })
        rebuildSettings()
        return col
    }

    private fun rebuildSettings() {
        val box = settingsContent ?: return
        for (i in tabViews.indices) {
            val active = i == settingsTab
            tabViews[i].background = if (active) rounded(orange, 0) else null
            tabViews[i].setTextColor(if (active) Color.WHITE else textMain)
        }
        box.removeAllViews()
        when (settingsTab) {
            0 -> buildGeneralTab(box)
            1 -> buildDubTab(box)
            else -> buildAdvancedTab(box)
        }
        box.alpha = 0f
        box.animate().alpha(1f).setDuration(260).start()
    }

    private fun sectionTitle(text: String): TextView =
        tv(text, 17f, textMain, true).apply { setPadding(0, dp(14), 0, dp(8)) }

    private fun buildGeneralTab(box: LinearLayout) {
        box.addView(sectionTitle(s("🌐 زبان برنامه", "🌐 App language")))
        val langRow = ll(false)
        fun langPill(label: String, flagRes: Int, code: String): LinearLayout {
            val active = (if (fa) "fa" else "en") == code
            val pill = ll(false).apply {
                gravity = Gravity.CENTER
                background = if (active) rounded(orange, 26) else rounded(fieldBg, 26, cardBorder, 1)
                setPadding(dp(18), dp(9), dp(18), dp(9))
                isClickable = true
                setOnClickListener {
                    if ((if (fa) "fa" else "en") != code) {
                        savePref { putString("appLang", code) }
                        recreate()
                    }
                }
            }
            val flag = ImageView(this).apply { setImageResource(flagRes); scaleType = ImageView.ScaleType.FIT_CENTER }
            pill.addView(flag, lp(dp(30), dp(30)).apply { marginEnd = dp(10) })
            pill.addView(tv(label, 16f, if (active) Color.WHITE else textMain, true))
            return pill
        }
        langRow.addView(langPill("فارسی", R.drawable.flag_ir, "fa"),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; marginEnd = dp(8) })
        langRow.addView(langPill("English", R.drawable.flag_gb, "en"),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; marginStart = dp(8) })
        box.addView(langRow)

        // حالت تیره
        val darkRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(18), 0, dp(6)) }
        val moon = ImageView(this).apply {
            setImageResource(R.drawable.ic_moon)
            if (!dark) setColorFilter(orange)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        darkRow.addView(moon, lp(dp(22), dp(22)).apply { marginEnd = dp(8) })
        darkRow.addView(tv(s("حالت تیره", "Dark mode"), 16f, textMain),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        darkRow.addView(styledSwitch(dark) { c ->
            savePref { putBoolean("darkMode", c) }
            recreate()
        })
        box.addView(darkRow)

        // دکمه شناور
        val floatRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(14), 0, dp(4)) }
        floatRow.addView(tv(s("نمایش دکمه شناور برنامه", "Show floating button"), 16f, textMain, true),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        floatRow.addView(styledCheck(prefs.getBoolean("floating", false)) { c ->
            savePref { putBoolean("floating", c) }
            if (c) {
                if (Settings.canDrawOverlays(this)) startService(Intent(this, FloatService::class.java))
                else {
                    toast(s("اول مجوز نمایش روی برنامه‌ها را بدهید.", "Grant the overlay permission first."))
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            } else stopService(Intent(this, FloatService::class.java))
        })
        box.addView(floatRow)
        box.addView(tv(s(
            "با فعال‌سازی این دکمه، یک ابزارک شیشه‌ای کوچک همیشه روی صفحه گوشی شما (حتی هنگام تماشای یوتیوب، نتفلیکس، اینستاگرام یا پخش پادکست) حضور دارد. با یک ضربه، دوبله همزمان را شروع یا متوقف کنید، بدون اینکه نیاز باشد هر بار وارد برنامه شوید.\n⚠ نیاز به مجوز سیستم‌عامل:\nبرای نمایش این دکمه روی برنامه‌های دیگر، لازم است مجوز نمایش روی سایر برنامه‌ها (Display over other apps) را فعال کنید.",
            "When enabled, a small glass widget stays on your screen (even over YouTube, Netflix, Instagram or podcasts). One tap starts or stops live dubbing without opening the app.\n⚠ System permission needed:\nTo show this button over other apps, enable the \"Display over other apps\" permission."),
            13f, textMuted).apply { setLineSpacing(dp(3).toFloat(), 1f) })
        floatGrantBtn = tv("", 15f, 0xFF2E9E5B.toInt(), true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.TRANSPARENT, 12, 0xFF2E9E5B.toInt(), 1)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            isClickable = true
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else toast(s("مجوز داده شده است ✓", "Permission already granted ✓"))
            }
        }
        updateFloatGrant(floatGrantBtn!!)
        box.addView(floatGrantBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12) })
        box.addView(sliderRow(s("اندازه دکمه شناور (حالت باز)", "Floating button size (expanded)"), 110, 220,
            prefs.getInt("floatBtnSize", 150), { "$it" }) { v ->
            savePref { putInt("floatBtnSize", v) }
            if (prefs.getBoolean("floating", false) && Settings.canDrawOverlays(this))
                try { startService(Intent(this, FloatService::class.java)) } catch (e: Exception) {}
        })
        box.addView(sliderRow(s("اندازه دکمه شناور در حالت مینیمایز", "Floating button size (minimized)"), 40, 110,
            prefs.getInt("floatMiniSize", 64), { "$it" }) { v ->
            savePref { putInt("floatMiniSize", v) }
            if (prefs.getBoolean("floating", false) && Settings.canDrawOverlays(this))
                try { startService(Intent(this, FloatService::class.java)) } catch (e: Exception) {}
        })
        box.addView(tv(s("تغییر اندازه زنده روی دکمهٔ شناور اعمال می‌شود؛ اندازهٔ پیش‌فرض حالت مینیمایز بزرگ‌تر شده تا راحت‌تر دیده و لمس شود.",
            "Size changes apply live to the floating button; the minimized default is now larger and easier to tap."),
            12f, textMuted))
        // کلید API
        val keyHead = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(22), 0, dp(8)) }
        keyHead.addView(tv(s("🔑 کلید API", "🔑 API key"), 16f, textMain, true),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        keyHead.addView(tv(s("دریافت کلید Gemini", "Get Gemini key"), 13f, orangeLight, true).apply {
            background = rounded(fieldBg, 16, cardBorder, 1)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            isClickable = true
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) }
                catch (e: Exception) { toast("aistudio.google.com/apikey") }
            }
        })
        box.addView(keyHead)
        apiKeyField = EditText(this).apply {
            setText(prefs.getString("apiKey", ""))
            hint = "SK••••••••••••••••••••"
            setHintTextColor(textMuted)
            setTextColor(textMain)
            textSize = 15f
            typeface = font ?: Typeface.DEFAULT
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = rounded(fieldBg, 12, cardBorder, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnFocusChangeListener { _, has -> if (!has) persistKey() }
        }
        box.addView(apiKeyField, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val saveRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
        saveRow.addView(tv(s("ذخیره کنید", "Save key"), 14f, textMain),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        saveKeySwitch = styledSwitch(prefs.getBoolean("saveKey", true)) { persistKey() }
        saveRow.addView(saveKeySwitch)
        box.addView(saveRow)
        box.addView(tv(s("اگر ذخیره خاموش باشد، کلید بعد از بستن برنامه پاک می‌شود.",
            "If saving is off, the key is cleared when the app closes."), 12f, textMuted))

        val testBtn = bigButton(s("تست کلید", "Test key"), orange) { testKey() }
        box.addView(testBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        keyStatusText = tv(
            if ((prefs.getString("apiKey", "") ?: "").isNotEmpty()) s("✓ کلید متصل است.", "✓ Key is connected.") else "",
            15f, 0xFF2E9E5B.toInt(), true).apply { gravity = Gravity.CENTER }
        box.addView(keyStatusText, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
    }

    private fun updateFloatGrant(btn: TextView) {
        btn.text = if (Settings.canDrawOverlays(this)) s("مجوز برنامه داده شده ✓", "Permission granted ✓")
                   else s("اعطای مجوز برنامه", "Grant app permission")
    }

    private fun persistKey() {
        val key = apiKeyField?.text?.toString()?.trim() ?: return
        val save = saveKeySwitch?.isChecked ?: true
        savePref {
            putString("apiKey", key)
            putBoolean("saveKey", save)
            putBoolean("apiKeySessionOnly", !save)
        }
        refreshDynamic()
    }

    private fun buildDubTab(box: LinearLayout) {
        box.addView(sectionTitle(s("دوبله", "Dubbing")))
        fun row(label: String, field: View) {
            val r = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(5)) }
            r.addView(tv(label, 15f, textMain), lp(dp(130), ViewGroup.LayoutParams.WRAP_CONTENT))
            r.addView(field, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
            box.addView(r)
        }
        val langIdx = langCodes.indexOf(prefs.getString("target", "fa")).coerceAtLeast(0)
        row(s("🌐 زبان مقصد", "🌐 Target language"), dropdown(langNames[langIdx], langNames) { w ->
            savePref { putString("target", langCodes[w]) }
        })
        val toneIdx = toneCodes.indexOf(prefs.getString("tone", "natural")).coerceAtLeast(0)
        row(s("💬 لحن ترجمه", "💬 Tone"), dropdown((if (fa) toneNamesFa else toneNamesEn)[toneIdx],
            if (fa) toneNamesFa else toneNamesEn) { w ->
            savePref { putString("tone", toneCodes[w]) }; syncToneFields()
        })
        val modelIdx = modelCodes.indexOf(prefs.getString("model", "gemini-4-live-translate")).coerceAtLeast(0)
        row(s("مدل", "Model"), dropdown((if (fa) modelNames else modelNamesEn)[modelIdx],
            if (fa) modelNames else modelNamesEn) { w ->
            savePref { putString("model", modelCodes[w]) }
        })
        // گوینده
        val voiceRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(4)) }
        voiceRow.addView(tv(s("انتخاب گوینده دوبله", "Dubbing voice"), 15f, textMain),
            lp(dp(130), ViewGroup.LayoutParams.WRAP_CONTENT))
        val autoCheck = styledCheck((prefs.getString("voiceMode", "auto") ?: "auto") == "auto") {}
        val presetCheck = styledCheck((prefs.getString("voiceMode", "auto") ?: "auto") == "preset") {}
        lateinit var voiceField: TextView
        fun setVoiceMode(mode: String) {
            savePref { putString("voiceMode", mode) }
            autoCheck.isChecked = mode == "auto"
            presetCheck.isChecked = mode == "preset"
            voiceField.alpha = if (mode == "preset") 1f else 0.45f
            voiceField.isClickable = mode == "preset"
        }
        autoCheck.setOnCheckedChangeListener { _, c -> if (c) setVoiceMode("auto") else if (!presetCheck.isChecked) autoCheck.isChecked = true }
        presetCheck.setOnCheckedChangeListener { _, c -> if (c) setVoiceMode("preset") else if (!autoCheck.isChecked) presetCheck.isChecked = true }
        voiceRow.addView(tv(s("خودکار", "Auto"), 14f, orangeLight))
        voiceRow.addView(autoCheck)
        voiceRow.addView(tv(s("صدای ثابت", "Fixed voice"), 14f, textMuted).apply { setPadding(dp(14), 0, 0, 0) })
        voiceRow.addView(presetCheck)
        box.addView(voiceRow)
        val voiceIdx = voiceNames.indexOf(prefs.getString("voiceName", "Kore")).coerceAtLeast(0)
        voiceField = dropdown(voiceNames[voiceIdx], voiceNames) { w -> savePref { putString("voiceName", voiceNames[w]) } }
        row(s("انتخاب صدای ثابت", "Fixed voice"), voiceField)
        setVoiceMode(prefs.getString("voiceMode", "auto") ?: "auto")

        box.addView(sectionTitle(s("صدا", "Audio")))
        val outputIdx = outputCodes.indexOf(prefs.getString("audioOutput", "auto")).coerceAtLeast(0)
        row(s("🎧 خروجی صدا", "🎧 Audio output"), dropdown((if (fa) outputNamesFa else outputNamesEn)[outputIdx],
            if (fa) outputNamesFa else outputNamesEn) { w ->
            savePref { putString("audioOutput", outputCodes[w]) }
            toast(s("خروجی جدید از دوبله بعدی اعمال می‌شود؛ اتصال/قطع هندزفری همین حالا هم جابه‌جا می‌شود.",
                "The new output applies from the next dub; plugging/unplugging a headset switches live."))
        })
        val channelIdx = channelCodes.indexOf(prefs.getString("audioChannel", "voice")).coerceAtLeast(0)
        row(s("کانال صدا", "Audio channel"), dropdown((if (fa) channelNamesFa else channelNamesEn)[channelIdx],
            if (fa) channelNamesFa else channelNamesEn) { w ->
            savePref { putString("audioChannel", channelCodes[w]) }
            rebuildSettings()
        })
        outputStatusText = tv(
            if (DubService.isRunning && DubService.outputLabel.isNotEmpty())
                s("خروجی فعلی: ${DubService.outputLabel}", "Current output: ${DubService.outputLabel}")
            else s("خروجی فعلی هنگام شروع دوبله مشخص می‌شود.", "The current output is chosen when dubbing starts."),
            13f, textMuted).apply { setPadding(0, dp(8), 0, dp(2)) }
        box.addView(outputStatusText)
        val testOutBtn = bigButton(s("🔊  تست خروجی صدا", "🔊  Test audio output"), 0xFF0B3D54.toInt()) {
            val am = getSystemService(android.media.AudioManager::class.java)
            val headsetTypes = setOf(
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
                android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                android.media.AudioDeviceInfo.TYPE_USB_HEADSET)
            val headset = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type in headsetTypes }
            val media = (prefs.getString("audioChannel", "voice") ?: "voice") == "media"
            val stream = if (media) android.media.AudioManager.STREAM_MUSIC
                else android.media.AudioManager.STREAM_VOICE_CALL
            try {
                val tg = android.media.ToneGenerator(stream, 90)
                tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 450)
                handler.postDelayed({ try { tg.release() } catch (e: Exception) {} }, 700)
            } catch (e: Exception) {}
            toast(when {
                DubService.isRunning && DubService.outputLabel.isNotEmpty() ->
                    s("بیپ روی خروجی فعلی دوبله پخش شد: ${DubService.outputLabel}",
                      "Beep played on the current dub output: ${DubService.outputLabel}")
                headset != null ->
                    s("هندزفری/ایرپاد متصل است؛ دوبله روی همان پخش می‌شود.",
                      "Headphones are connected; the dub will play there.")
                else ->
                    s("هندزفری متصل نیست؛ دوبله از بلندگوی اصلی گوشی پخش می‌شود.",
                      "No headphones connected; the dub will play on the phone speaker.")
            })
        }
        box.addView(testOutBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        box.addView(tv(
            if ((prefs.getString("audioChannel", "voice") ?: "voice") == "media")
                s("کیفیت بالا: دوبله مثل موسیقی روی ایرپاد پخش می‌شود (A2DP) و کیفیتش بهتر است، ولی حجمش با صدای اصلی گوشی یکی است؛ پس «قطع صدای اصلی» را نزنید و برای کم‌کردن صدای اصلی از «میکس صدای اصلی» استفاده کنید.",
                  "High quality: the dub plays on AirPods like music (A2DP) with better quality, but shares the phone media volume — don't mute media; use the original-mix slider instead.")
            else
                s("حجم مستقل: دوبله روی کانال مکالمه پخش می‌شود تا با قطع صدای اصلی گوشی هم شنیده شود. با ایرپاد/هندزفری متصل، دوبله روی همان هندزفری می‌رود و اتصال یا قطع آن وسط دوبله هم زنده اعمال می‌شود.",
                  "Independent volume: the dub uses the call channel so it stays audible when media is muted. With AirPods/headphones connected it plays there, and plugging/unplugging switches live."),
            12f, textMuted))
        box.addView(sliderRow(s("حجم صدای دوبله", "Dub volume"), 0, 200, prefs.getInt("dubVol", 150),
            { "$it٪" }) { v -> savePref { putInt("dubVol", v) }; pushLive() })
        box.addView(sliderRow(s("میکس صدای اصلی (موسیقی و افکت فیلم)", "Original mix (music & effects)"), 0, 100, prefs.getInt("origMix", 0),
            { "$it٪" }) { v -> savePref { putInt("origMix", v) }; pushLive() })
        box.addView(sliderRow(s("تأخیر همگام‌سازی صدای اصلی با دوبله", "Sync delay"), 0, 50, (prefs.getFloat("syncDelay", 0f) * 10).toInt(),
            { "${it / 10.0} " + s("ثانیه", "s") }) { v -> savePref { putFloat("syncDelay", v / 10f) }; pushLive() })
        val mediaSlider = sliderRow(s("حجم صدای اصلی مدیا (مستقل از دوبله)", "Original media volume (independent of dub)"), 0, 100,
            prefs.getInt("mediaVol", 50), { "$it٪" }) { v ->
            savePref { putInt("mediaVol", v) }; applyMediaVolume(v); pushLive()
        }
        box.addView(mediaSlider)
        box.addView(tv(s("این اسلایدر فقط صدای اصلی فیلم/موسیقی را کم‌وزیاد می‌کند و روی حجم دوبله اثری ندارد؛ پیش‌فرض ۵۰٪ است و زنده روی دوبلهٔ در حال اجرا هم اعمال می‌شود. در حالت «کیفیت بالا (A2DP)» حجم دوبله خودکار جبران می‌شود.",
            "This slider changes only the original film/music volume, never the dub volume; default is 50% and it applies live during a dub. In High quality (A2DP) mode the dub level is compensated automatically."),
            12f, textMuted))
        val muteBtn = bigButton(s("🔇  قطع صدای اصلی گوشی", "🔇  Mute phone media"), orange) {
            (mediaSlider.tag as? SeekBar)?.progress = 0
            savePref { putInt("mediaVol", 0) }; applyMediaVolume(0); pushLive()
        }
        box.addView(muteBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        val capRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(16), 0, dp(4)) }
        capRow.addView(tv(s("نمایش زیرنویس شناور روی برنامه‌ها", "Floating captions over apps"), 15f, orangeLight),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        capRow.addView(styledCheck(prefs.getBoolean("captions", true)) { c -> savePref { putBoolean("captions", c) } })
        box.addView(capRow)
        box.addView(sliderRow(s("اندازه زیرنویس شناور", "Floating caption size"), 13, 30,
            prefs.getInt("captionSize", 17), { "$it" }) { v ->
            savePref { putInt("captionSize", v) }; pushLive()
        })
        val muteRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4)) }
        muteRow.addView(tv(s("حالت فقط زیرنویس (بدون صدای دوبله)", "Captions only (no dub audio)"), 15f, orangeLight),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        muteRow.addView(styledSwitch(prefs.getBoolean("muteDub", false)) { c ->
            savePref { putBoolean("muteDub", c) }; pushLive()
            toast(if (c) s("فقط زیرنویس شناور نمایش داده می‌شود؛ ضبط دوبله ادامه دارد.",
                           "Only floating captions will show; dub recording continues.")
                  else s("صدای دوبله برگشت.", "Dub audio is back."))
        })
        box.addView(muteRow)
        box.addView(tv(s("برای محیط ساکت یا وقتی صدای اصلی را می‌خواهید بشنوید و فقط ترجمه را بخوانید؛ زنده روی دوبلهٔ در حال اجرا هم اعمال می‌شود.",
            "For quiet places, or to hear the original audio and just read the translation; applies live during a dub."),
            12f, textMuted))
        val echoRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(4)) }
        echoRow.addView(tv(s("اکو (تکرار صدای مقصد)", "Echo (repeat target speech)"), 15f, textMuted),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        echoRow.addView(styledCheck(prefs.getBoolean("echo", false)) { c -> savePref { putBoolean("echo", c) } })
        box.addView(echoRow)
        // پریست‌ها و دستور دلخواه (حفظ قابلیت نسخه قبلی)
        box.addView(sectionTitle(s("پریست سریع", "Quick presets")))
        val presetRow = ll(false)
        val presets = listOf(
            Triple(s("فیلم", "Movie"), "cinematic", intArrayOf(2000, 150, 25, 18, 100)),
            Triple(s("دوره", "Course"), "neutral", intArrayOf(1000, 140, 0, 0, 90)),
            Triple(s("اجتماعی", "Social"), "colloquial", intArrayOf(500, 140, 0, 0, 105)),
            Triple(s("اخبار", "News"), "formal", intArrayOf(1000, 140, 0, 0, 100))
        )
        for ((label, tone, vals) in presets) {
            val chip = tv(label, 14f, textMain, true).apply {
                gravity = Gravity.CENTER
                background = rounded(fieldBg, 20, cardBorder, 1)
                setPadding(dp(6), dp(9), dp(6), dp(9))
                isClickable = true
                setOnClickListener {
                    pressAnim(this)
                    savePref {
                        putString("tone", tone); putInt("bufferMs", vals[0]); putInt("dubVol", vals[1])
                        putInt("origMix", vals[2]); putFloat("syncDelay", vals[3] / 10f); putInt("speedPct", vals[4])
                        putBoolean("captions", true)
                    }
                    pushLive(); syncToneFields(); rebuildSettings()
                    toast(s("پریست «$label» اعمال شد ✓", "Preset \"$label\" applied ✓"))
                }
            }
            presetRow.addView(chip, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; marginStart = dp(4); marginEnd = dp(4) })
        }
        box.addView(presetRow)
        box.addView(tv(s("دستور لحن دلخواه (اختیاری)", "Custom tone instruction (optional)"), 14f, textMuted)
            .apply { setPadding(0, dp(16), 0, dp(6)) })
        val custom = EditText(this).apply {
            setText(prefs.getString("customInstruction", ""))
            hint = s("مثلاً: با لحن طنز و خودمانی…", "e.g. funny and casual…")
            setHintTextColor(textMuted); setTextColor(textMain); textSize = 14f
            typeface = font ?: Typeface.DEFAULT
            background = rounded(fieldBg, 12, cardBorder, 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnFocusChangeListener { _, has ->
                if (!has) savePref { putString("customInstruction", text.toString().trim()) }
            }
        }
        box.addView(custom, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun buildAdvancedTab(box: LinearLayout) {
        val bufferIdx = bufferValues.indexOf(prefs.getInt("bufferMs", 1000)).coerceAtLeast(0)
        val r = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(10)) }
        r.addView(tv(s("تنظیم روانی پخش", "Playback smoothness"), 15f, textMain), lp(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(dropdown((if (fa) bufferNamesFa else bufferNamesEn)[bufferIdx],
            if (fa) bufferNamesFa else bufferNamesEn) { w -> savePref { putInt("bufferMs", bufferValues[w]) } },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        box.addView(r)
        box.addView(sliderRow(s("سرعت گفتار ترجمه", "Speech speed"), 70, 120, prefs.getInt("speedPct", 100),
            { "${it / 100.0}X" }) { v -> savePref { putInt("speedPct", v) }; pushLive() })

        val autoRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(18), 0, dp(6)) }
        autoRow.addView(tv(s("ذخیره خودکار صوت دوبله پس از پایان", "Auto-save dubbed audio on finish"), 15f, textMain),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        autoRow.addView(styledSwitch(prefs.getBoolean("autoSave", false)) { c -> savePref { putBoolean("autoSave", c) } })
        box.addView(autoRow)
        box.addView(tv(s("با روشن بودن، در پایان هر دوبله فایل M4A و زیرنویس SRT خودکار ذخیره می‌شود.",
            "When on, each finished dub is saved automatically as M4A + SRT."), 12f, textMuted))

        val beepRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(18), 0, dp(6)) }
        beepRow.addView(tv(s("صدای آماده‌باش (بیپ)", "Ready beep"), 15f, textMain),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        beepRow.addView(styledSwitch(prefs.getBoolean("beepReady", true)) { c -> savePref { putBoolean("beepReady", c) } })
        box.addView(beepRow)
        box.addView(tv(s("وقتی دوبله متصل و آماده شد، یک بیپ کوتاه پخش می‌شود تا بدانید کی ویدئو را پلی کنید.",
            "A short beep plays when dubbing is connected and ready, so you know when to press play."), 12f, textMuted))

        val silenceRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(18), 0, dp(6)) }
        silenceRow.addView(tv(s("حذف سکوت‌های طولانی (صرفه‌جویی در مصرف)", "Skip long silences (save quota)"), 15f, textMain),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        silenceRow.addView(styledSwitch(prefs.getBoolean("silenceGate", false)) { c ->
            savePref { putBoolean("silenceGate", c) }; pushLive()
        })
        box.addView(silenceRow)
        box.addView(tv(s("در سکوت‌های طولانی فیلم/پادکست، صدا برای Gemini ارسال نمی‌شود تا مصرف کلید کمتر شود؛ با شروع دوباره گفتار، ارسال خودکار برمی‌گردد.",
            "During long silences audio isn't sent to Gemini, saving quota; sending resumes automatically when speech returns."), 12f, textMuted))

        val autoStopRow = ll(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(18), 0, dp(6)) }
        autoStopRow.addView(tv(s("⏲ توقف خودکار دوبله", "⏲ Auto-stop dubbing"), 15f, textMain),
            lp(dp(170), ViewGroup.LayoutParams.WRAP_CONTENT))
        val autoStopIdx = autoStopValues.indexOf(prefs.getInt("autoStopMin", 0)).coerceAtLeast(0)
        autoStopRow.addView(dropdown((if (fa) autoStopNamesFa else autoStopNamesEn)[autoStopIdx],
            if (fa) autoStopNamesFa else autoStopNamesEn) { w ->
            savePref { putInt("autoStopMin", autoStopValues[w]) }
        }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        box.addView(autoStopRow)
        box.addView(tv(s("برای پادکست و خواب: دوبله بعد از این مدت خودش متوقف و ضبطش ذخیره می‌شود (از دوبله بعدی اعمال می‌شود).",
            "For podcasts and sleep: dubbing stops by itself after this time and the recording is kept (applies from the next dub)."), 12f, textMuted))

        box.addView(sectionTitle(s("محل ذخیره‌سازی", "Save location")))
        saveLocText = tv(saveLocationLabel(), 13f, textMuted)
        box.addView(saveLocText)
        val chooseRow = ll(false).apply { setPadding(0, dp(12), 0, 0) }
        val chooseBtn = bigButton(s("انتخاب", "Choose"), 0xFF0B3D54.toInt()) {
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE)
            } catch (e: Exception) { toast(s("انتخاب پوشه در این گوشی ممکن نشد.", "Folder picker unavailable.")) }
        }
        chooseRow.addView(chooseBtn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; marginEnd = dp(8) })
        val resetBtn = tv(s("پیش‌فرض", "Default"), 15f, textMain, true).apply {
            gravity = Gravity.CENTER
            background = rounded(fieldBg, 14, cardBorder, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            setOnClickListener {
                savePref { remove("saveTreeUri"); remove("saveTreeName") }
                saveLocText?.text = saveLocationLabel()
            }
        }
        chooseRow.addView(resetBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(chooseRow)

        val introBtn = tv(s("دیدن دوباره معرفی همصدا", "Replay intro"), 15f, orangeLight, true).apply {
            gravity = Gravity.CENTER
            background = rounded(fieldBg, 14, cardBorder, 1)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            isClickable = true
            setOnClickListener { showOnboarding() }
        }
        box.addView(introBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(26) })
        box.addView(tv(s("همصدا — نسخه ۲٫۳٫۲", "Hamseda — version 2.3.2"), 12f, textMuted).apply { gravity = Gravity.CENTER },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
    }

    private fun saveLocationLabel(): String {
        val name = prefs.getString("saveTreeName", "") ?: ""
        return if (name.isNotEmpty()) s("پوشه انتخابی: $name", "Chosen folder: $name")
               else s("پیش‌فرض: Downloads/Hamseda", "Default: Downloads/Hamseda")
    }

    private fun applyMediaVolume(pct: Int) {
        try {
            val am = getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (pct * max + 50) / 100, 0)
        } catch (e: Exception) {}
    }

    // ---------- راهنمای تصویری ----------
    private fun showHelp() {
        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        val sheet = ll().apply {
            background = GradientDrawable().apply {
                setColor(if (dark) 0xFF3A3733.toInt() else 0xFFFFFFFF.toInt())
                cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f)
            }
            setPadding(dp(20), dp(12), dp(20), dp(20))
        }
        sheet.addView(View(this).apply {
            background = rounded(if (dark) 0xFFD8D2CA.toInt() else 0xFFCBBBA9.toInt(), 3)
        }, lp(dp(56), dp(5), Gravity.CENTER_HORIZONTAL))
        sheet.addView(tv(s("راهنما", "Help"), 20f, textMain, true).apply { gravity = Gravity.CENTER },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        data class Step(val icon: Int, val titleFa: String, val titleEn: String, val bodyFa: String, val bodyEn: String)
        val steps = listOf(
            Step(R.drawable.ic_settings, "۱) کلید رایگان Gemini بگیرید", "1) Get a free Gemini key",
                "در تنظیمات ← عمومی روی «دریافت کلید Gemini» بزنید، با حساب گوگل وارد AI Studio شوید و یک API Key بسازید. رایگان است و کلید فقط روی گوشی شما می‌ماند.",
                "In Settings → General tap \"Get Gemini key\", sign in to AI Studio and create an API key. It's free and stays only on your phone."),
            Step(R.drawable.ic_home, "۲) کلید را وارد و تست کنید", "2) Paste and test the key",
                "کلید را در فیلد کلید API بچسبانید و «تست کلید» را بزنید. اگر «کلید متصل است ✓» آمد، آماده‌اید. با سوییچ «ذخیره کنید» تعیین می‌کنید کلید بماند یا بعد از بستن برنامه پاک شود.",
                "Paste the key into the API key field and tap \"Test key\". If you see \"Key is connected ✓\", you're ready. The save switch decides whether the key is kept."),
            Step(R.drawable.ic_mic, "۳) لحن را انتخاب و شروع کنید", "3) Pick a tone and start",
                "در صفحه اصلی لحن دوبله را انتخاب کنید و دکمه بزرگ «شروع دوبله» را بزنید. اندروید مجوز ضبط صدای داخلی می‌خواهد؛ آن را تأیید کنید، بعد به برنامه موردنظر (یوتیوب، پادکست و…) بروید.",
                "On Home pick a tone and tap the big \"Start dubbing\" dial. Approve Android's audio-capture permission, then switch to your video or podcast app."),
            Step(R.drawable.ic_stop, "۴) صدای اصلی را کم کنید", "4) Turn the original down",
                "حجم صدای اصلی مدیا در تنظیمات دوبله اسلایدر مستقل خودش را دارد (پیش‌فرض ۵۰٪) و کم‌وزیاد کردنش روی حجم دوبله اثری ندارد؛ زنده هم اعمال می‌شود. برای شنیدن فقط دوبله آن را کم یا «قطع صدای اصلی گوشی» را بزنید. موسیقی و افکت فیلم را با اسلایدر «میکس صدای اصلی» و تأخیر همگام‌سازی برگردانید.",
                "Original media volume has its own independent slider in Dubbing settings (default 50%); changing it never affects the dub volume and applies live. Lower it or tap mute to hear only the dub. Bring back music/effects with the original-mix and sync-delay sliders."),
            Step(R.drawable.ic_caption, "۵) زیرنویس شناور و دانلود SRT", "5) Floating captions & SRT",
                "با «نمایش زیرنویس شناور» متن ترجمه روی برنامه‌ها دیده می‌شود (مجوز نمایش روی برنامه‌ها لازم است). بعد از دوبله، در صفحه زیرنویس فایل SRT را دانلود یا متنش را کپی کنید.",
                "Floating captions show the translation over other apps (overlay permission needed). Afterwards, download the SRT or copy its text from the Captions page."),
            Step(R.drawable.btn_float_sticky, "۶) دکمه شناور همصدا", "6) The floating button",
                "در تنظیمات عمومی «نمایش دکمه شناور برنامه» را روشن و مجوزش را بدهید. زبانه نارنجی لبه صفحه با یک لمس به دکمه شیشه‌ای شروع/توقف باز می‌شود؛ قابل جابه‌جایی است و به لبه صفحه می‌چسبد. اندازهٔ دکمه در حالت باز و مینیمایز هم در همان بخش تنظیمات با اسلایدر قابل تغییر است و زنده اعمال می‌شود.",
                "Enable the floating button in General settings and grant its permission. The orange edge tab opens into a glass start/stop button; drag it anywhere and it snaps to the edge. Its expanded and minimized sizes can be changed with sliders in the same settings section and apply live."),
            Step(R.drawable.ic_settings, "۷) ایرپاد و هندزفری", "7) AirPods & headphones",
                "اگر ایرپاد یا هندزفری وصل باشد، دوبله به‌صورت خودکار روی همان پخش می‌شود و اگر وصل نباشد از بلندگوی اصلی گوشی پخش می‌شود (نه اسپیکر مکالمه)؛ اتصال یا قطع هندزفری وسط دوبله هم زنده جابه‌جا می‌شود. با دکمه «تست خروجی صدا» در تنظیمات دوبله می‌توانید قبل از شروع مطمئن شوید صدا از کجا می‌آید. در تنظیمات دوبله می‌توانید خروجی را روی «خودکار»، «هندزفری» یا «بلندگوی گوشی» بگذارید؛ حالت «کیفیت بالا (A2DP)» برای ایرپاد کیفیت بهتری می‌دهد ولی حجم دوبله با صدای اصلی گوشی یکی می‌شود.",
                "With AirPods or headphones connected, the dub plays there automatically; with none connected it plays on the main phone speaker (not the earpiece), and plugging/unplugging switches live. Use Test audio output in Dubbing settings to check before you start. In Dubbing settings choose Auto, Headset or Phone speaker; High quality (A2DP) sounds better on AirPods but shares the media volume."),
            Step(R.drawable.ic_mic, "۸) دانلود صوت دوبله", "8) Download the dubbed audio",
                "هر دوبله ضبط می‌شود. در صفحه «دانلود دوبله» پیش‌نمایش و موج صدا را ببینید، فرمت WAV یا M4A را انتخاب کنید و «ذخیره صوت دوبله» را بزنید. محل ذخیره در تنظیمات پیشرفته قابل تغییر است.",
                "Every dub is recorded. On the Download page, preview the waveform, pick WAV or M4A and save. Change the save folder in Advanced settings."),
            Step(R.drawable.ic_help, "۹) نکته مهم: برنامه‌های بسته و DRM", "9) Note: DRM & blocked apps",
                "بعضی برنامه‌ها (مثل سرویس‌های فیلم با DRM) اجازه ضبط صدای داخلی نمی‌دهند؛ در آن‌ها دوبله صدایی دریافت نمی‌کند و این محدودیت خود اندروید است، نه همصدا. برای نتیجه بهتر از VPN/شبکه پایدار استفاده کنید؛ اگر اتصال قطع شود، همصدا خودش دوباره وصل می‌شود.",
                "Some apps (DRM video services) block internal audio capture; Android itself prevents dubbing there. Use a stable network/VPN — Hamseda reconnects automatically if the connection drops."),
            Step(R.drawable.ic_caption, "۱۰) فقط زیرنویس و خلاصهٔ جلسه", "10) Captions only & session summary",
                "در تنظیمات دوبله «حالت فقط زیرنویس» را روشن کنید تا صدای دوبله پخش نشود و فقط ترجمه را روی صفحه بخوانید؛ ضبط دوبله ادامه دارد و بعداً قابل دانلود است. در صفحه زیرنویس هم «اشتراک‌گذاری خلاصهٔ جلسه» مدت، تعداد زیرنویس و متن جلسه را یکجا می‌فرستد.",
                "Turn on Captions only in Dubbing settings to read the translation without dub audio; recording continues for later download. Share session summary on the Captions page sends duration, caption count and transcript together.")
        )
        val scroll = ScrollView(this)
        val list = ll()
        val cards = ArrayList<View>()
        for (step in steps) {
            val cardBox = ll(false).apply {
                background = rounded(if (dark) 0xFF2B2724.toInt() else 0xFFF7F0E8.toInt(), 16, cardBorder, 1)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                gravity = Gravity.TOP
            }
            val iconBox = FrameLayout(this).apply { background = rounded(orange, 14) }
            val icon = ImageView(this).apply {
                setImageResource(step.icon); setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            iconBox.addView(icon, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            cardBox.addView(iconBox, lp(dp(48), dp(48)).apply { marginEnd = dp(12) })
            val texts = ll()
            texts.addView(tv(s(step.titleFa, step.titleEn), 16f, textMain, true))
            texts.addView(tv(s(step.bodyFa, step.bodyEn), 13.5f, textMuted).apply {
                setLineSpacing(dp(3).toFloat(), 1f); setPadding(0, dp(4), 0, 0)
            })
            cardBox.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
            list.addView(cardBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            cards.add(cardBox)
        }
        val replayBtn = bigButton(s("دیدن دوباره معرفی همصدا", "Replay the intro"), orange) {
            dialog.dismiss(); showOnboarding()
        }
        list.addView(replayBtn, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        scroll.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sheet.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f; topMargin = dp(8) })

        dialog.setContentView(sheet)
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.88).toInt())
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes.dimAmount = 0.55f
        }
        dialog.show()
        sheet.translationY = dp(320).toFloat()
        sheet.animate().translationY(0f).setDuration(340).setInterpolator(DecelerateInterpolator()).start()
        cards.forEachIndexed { i, card ->
            card.alpha = 0f; card.translationY = dp(26).toFloat()
            card.animate().alpha(1f).translationY(0f).setStartDelay(90L + i * 70L).setDuration(320).start()
        }
    }

    // ---------- شروع / تست کلید / وضعیت ----------
    private fun onStartClicked() {
        if (DubService.isRunning) { showPage(0); return }
        persistKey()
        pushLive()
        val key = (prefs.getString("apiKey", "") ?: "").trim()
        if (key.isEmpty()) {
            toast(s("اول کلید API را در تنظیمات وارد کنید.", "Enter your API key in Settings first."))
            settingsTab = 0; showPage(3); rebuildSettings()
            return
        }
        if (prefs.getBoolean("captions", true) && !Settings.canDrawOverlays(this)) {
            // نبود مجوز زیرنویس شناور نباید کل دوبله را قفل کند
            toast(s("مجوز زیرنویس شناور داده نشده؛ دوبله بدون زیرنویس شناور شروع می‌شود.",
                "Overlay permission not granted; dubbing will start without floating captions."))
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION)
    }

    private fun testKey() {
        persistKey()
        val key = (prefs.getString("apiKey", "") ?: "").trim()
        if (key.isEmpty()) {
            keyStatusText?.text = s("اول کلید را وارد کنید.", "Enter the key first.")
            keyStatusText?.setTextColor(0xFFD9534F.toInt())
            return
        }
        keyStatusText?.text = s("در حال تست کلید…", "Testing key…")
        keyStatusText?.setTextColor(textMuted)
        thread {
            try {
                val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models")
                    .header("x-goog-api-key", key).build()
                OkHttpClient().newCall(req).execute().use { res ->
                    val ok = res.isSuccessful
                    val count = if (ok) (JSONObject(res.body?.string() ?: "{}").optJSONArray("models")?.length() ?: 0) else 0
                    runOnUiThread {
                        keyStatusText?.text = if (ok) s("✓ کلید متصل است. ($count مدل در دسترس)", "✓ Key is connected. ($count models available)")
                                              else s("کلید معتبر نیست (HTTP ${res.code})", "Key is not valid (HTTP ${res.code})")
                        keyStatusText?.setTextColor(if (ok) 0xFF2E9E5B.toInt() else 0xFFD9534F.toInt())
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    keyStatusText?.text = s("خطای شبکه در تست کلید؛ اتصال/VPN را بررسی کنید.", "Network error testing the key; check your connection/VPN.")
                    keyStatusText?.setTextColor(0xFFD9534F.toInt())
                }
            }
        }
    }

    private fun pollStatus() {
        handler.post(object : Runnable {
            override fun run() {
                refreshDynamic()
                handler.postDelayed(this, 1200)
            }
        })
    }

    private fun refreshDynamic() {
        val running = DubService.isRunning
        // دایال خانه
        startLabel?.text = when {
            running && DubService.isPaused -> s("ادامه دوبله", "Resume dubbing")
            running && DubService.isReady -> s("آماده ✓ پلی کنید", "Ready ✓ press play")
            running -> s("در حال دوبله…", "Dubbing…")
            else -> s("شروع دوبله", "Start dubbing")
        }
        pauseBtn?.text = if (running && DubService.isPaused) "▶" else "⏸"
        pauseBtn?.alpha = if (running) 1f else 0.45f
        outputStatusText?.text =
            if (running && DubService.outputLabel.isNotEmpty())
                s("خروجی فعلی: ${DubService.outputLabel}", "Current output: ${DubService.outputLabel}")
            else s("خروجی فعلی هنگام شروع دوبله مشخص می‌شود.", "The current output is chosen when dubbing starts.")
        if (running && dialAnimator == null && dialImg != null) {
            dialAnimator = ObjectAnimator.ofFloat(dialImg, "rotation", 0f, 360f).apply {
                duration = 14000
                repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                start()
            }
            startLabel?.animate()?.alpha(0.55f)?.setDuration(700)?.withEndAction {
                if (DubService.isRunning) startLabel?.animate()?.alpha(1f)?.setDuration(700)?.start()
            }?.start()
        } else if (!running && dialAnimator != null) {
            dialAnimator?.cancel(); dialAnimator = null
            dialImg?.animate()?.rotation(0f)?.setDuration(400)?.start()
            startLabel?.alpha = 1f
        }
        if (DubService.status.isNotEmpty()) statusText?.text = DubService.status
        statsText?.text = DubService.statsText()
        apiHintBox?.visibility = if ((prefs.getString("apiKey", "") ?: "").isEmpty()) View.VISIBLE else View.GONE
        // زیرنویس
        if (currentPage == 1) {
            val srt = SessionStore.buildSrt()
            captionText?.text = when {
                srt.isNotEmpty() -> srt
                DubService.transcriptText().isNotEmpty() -> DubService.transcriptText()
                else -> s("هنوز زیرنویسی نیست.\nدوبله را شروع کنید؛ متن ترجمه اینجا با زمان‌بندی SRT ساخته می‌شود.",
                          "No captions yet.\nStart a dub and the timed SRT text will appear here.")
            }
        }
        // دانلود
        if (currentPage == 2) {
            val has = SessionStore.hasAudio()
            if (SessionStore.recording && !peaksComputing &&
                System.currentTimeMillis() - lastPeaksAt > 4000) {
                peaksComputing = true
                lastPeaksAt = System.currentTimeMillis()
                thread {
                    try { SessionStore.computePeaks() } catch (e: Exception) {}
                    peaksComputing = false
                    runOnUiThread {
                        waveform?.peaks = SessionStore.peaks
                        waveform?.invalidate()
                    }
                }
            }
            dlTitle?.text = when {
                SessionStore.sessionLabel.isNotEmpty() -> "${SessionStore.sessionLabel} • ${fmtTime(SessionStore.durationMs)}"
                else -> s("هنوز دوبله‌ای ضبط نشده", "No dub recorded yet")
            }
            dlMeta?.text = if (SessionStore.metaLabel.isNotEmpty()) SessionStore.metaLabel
                           else s("بعد از اولین دوبله، صوت آن اینجا آماده دانلود می‌شود.", "After your first dub, its audio will be ready here.")
            waveform?.peaks = SessionStore.peaks
            if (!playing) updatePlayUi() else waveform?.invalidate()
            val durSec = SessionStore.durationMs / 1000.0
            val (sizeEst, quality) = when (selectedFormat) {
                "wav" -> (SessionStore.pcmBytes() + 44) to "384kbps"
                else -> (durSec * 16000).toLong() to "128kbps"
            }
            dlInfo?.text = if (has || SessionStore.durationMs > 0)
                s("حجم فایل: ${formatSize(sizeEst)}  •  کیفیت: $quality", "File size: ${formatSize(sizeEst)}  •  Quality: $quality")
                else s("حجم و کیفیت بعد از ضبط دوبله نمایش داده می‌شود.", "Size and quality appear after recording.")
            dlReady?.text = when {
                running -> s("در حال ضبط دوبله…", "Recording the dub…")
                has -> s("آماده برای دانلود  •  نسخه کامل", "Ready to download  •  Full version")
                else -> s("ابتدا یک دوبله انجام دهید.", "Run a dub first.")
            }
        }
    }

    @Deprecated("deprecated in Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_PROJECTION -> {
                if (resultCode == RESULT_OK && data != null) {
                    val svc = Intent(this, DubService::class.java).apply {
                        putExtra(DubService.EXTRA_RESULT_CODE, resultCode)
                        putExtra(DubService.EXTRA_DATA, data)
                    }
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
                    statusText?.text = s("در حال شروع… حالا صدای مدیا را کم کنید و به برنامه موردنظر بروید.",
                        "Starting… lower the media volume and switch to your app.")
                    if (currentPage != 0) showPage(0)
                } else statusText?.text = s("مجوز ضبط صدا داده نشد.", "Audio capture permission was not granted.")
            }
            REQ_TREE -> {
                if (resultCode == RESULT_OK && data?.data != null) {
                    val uri = data.data!!
                    try {
                        contentResolver.takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    } catch (e: Exception) {}
                    val name = try {
                        val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
                        docId.substringAfterLast(':').ifEmpty { docId }
                    } catch (e: Exception) { "Hamseda" }
                    savePref { putString("saveTreeUri", uri.toString()); putString("saveTreeName", name) }
                    saveLocText?.text = saveLocationLabel()
                    toast(s("محل ذخیره انتخاب شد: $name", "Save folder chosen: $name"))
                }
            }
        }
    }

    companion object {
        const val REQ_PROJECTION = 1001
        const val REQ_TREE = 1002
    }
}
