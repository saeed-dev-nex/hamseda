package com.geminidub.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * سرویس دوبله v2.2.0 (بازسازی از سورس ۲.۱.۱ + دی‌کامپایل APK نسخهٔ ۲.۲.۰):
 * - مسیریابی خودکار خروجی صدا: حالت خروجی auto (هندزفری/بلوتوث در اولویت، وگرنه اسپیکر)
 *   یا speaker (همیشه بلندگوی گوشی)، روی کانال voice (صدای تماس، ولوم مستقل از مدیا)
 *   یا media (صدای مدیا). با AudioDeviceCallback هنگام وصل/قطع دستگاه دوباره مسیریابی می‌شود.
 * - مکث/ادامه (ACTION_TOGGLE_PAUSE)، توقف خودکار تایمری، حذف سکوت برای صرفه‌جویی سهمیه،
 *   WakeLock هنگام دوبله، زیرنویس شناور با اندازهٔ قابل تنظیم.
 * - میکسر داخلی: صدای اصلی ضبط‌شده (با تأخیر همگام‌سازی و درصد میکس) + دوبله (با تقویت
 *   و محدودکنندهٔ نرم tanh) هر دو از یک خروجی پخش می‌شوند.
 */
class DubService : Service() {
    companion object {
        const val ACTION_STOP = "com.geminidub.app.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.geminidub.app.TOGGLE_PAUSE"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        @Volatile var status: String = ""
        @Volatile var isRunning: Boolean = false
        @Volatile var isReady: Boolean = false
        @Volatile var liveDubGain: Float = 1.5f
        @Volatile var liveOrigMix: Float = 0f
        @Volatile var liveSyncDelaySec: Float = 0f
        @Volatile var liveSpeed: Float = 1.0f
        @Volatile var sentChunks = 0
        @Volatile var recvChunks = 0
        @Volatile var isPaused: Boolean = false
        @Volatile var outputLabel: String = ""
        @Volatile var skippedSilenceChunks = 0
        @Volatile var liveCaptionSize: Int = 17
        @Volatile var liveSilenceGate: Boolean = false
        /** حالت فقط زیرنویس: صدای دوبله پخش نمی‌شود ولی ضبط و زیرنویس ادامه دارد */
        @Volatile var liveMuteDub: Boolean = false
        /** جبران خودکار حجم دوبله در کانال مدیا: وقتی صدای اصلی مدیا کم می‌شود،
         *  بهرهٔ دوبله به همان نسبت بالا می‌رود تا حجم دوبله ثابت بماند */
        @Volatile var liveDubCompensation: Float = 1f
        @Volatile var startTimeMs = 0L
        private val transcriptSb = StringBuilder()
        fun statsText(): String {
            if (startTimeMs == 0L) return ""
            val sec = (System.currentTimeMillis() - startTimeMs) / 1000
            var out = "⏱ ${sec / 60}:${(sec % 60).toString().padStart(2, '0')} — ارسال: $sentChunks تکه، دریافت صوتی: $recvChunks تکه"
            if (outputLabel.isNotEmpty()) out += "\n🔊 خروجی: $outputLabel"
            if (skippedSilenceChunks > 0) out += " • سکوت حذف‌شده: $skippedSilenceChunks تکه"
            return out
        }
        fun transcriptText(): String = synchronized(transcriptSb) { transcriptSb.toString() }
        fun appendTranscript(elapsedSec: Long, text: String) {
            synchronized(transcriptSb) {
                transcriptSb.append("[${elapsedSec / 60}:${(elapsedSec % 60).toString().padStart(2, '0')}] ").append(text.trim()).append('\n')
                if (transcriptSb.length > 30000) transcriptSb.delete(0, transcriptSb.length - 30000)
            }
        }
        fun clearTranscript() { synchronized(transcriptSb) { transcriptSb.setLength(0) } }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var projection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var webSocket: WebSocket? = null
    private var captureThread: Thread? = null
    private var mixThread: Thread? = null
    @Volatile private var setupDone = false
    private val pendingChunks = java.util.ArrayDeque<ByteArray>()
    private val delayLine = DelayLine(44100 * 6)
    private val dubBuffer = DubBuffer()
    private var overlayView: TextView? = null
    private var windowManager: WindowManager? = null
    private var bufferMs = 1000
    private var beepPlayed = false
    private var captionsEnabled = true
    private var targetLang = "fa"
    private var prevAudioMode = AudioManager.MODE_NORMAL
    // --- مسیریابی صدا (۲.۲.۰) ---
    private var audioOutputMode = "auto" // auto | speaker
    private var audioChannel = "voice" // voice | media
    private var currentDeviceId = -1
    private var currentDeviceType = -1
    private var deviceCallback: AudioDeviceCallback? = null
    private var routingRunnable: Runnable? = null
    // آخرین باری که چانک صوتی دوبله از Gemini رسید (برای تشخیص خالی‌شدن بافر وسط گفتار)
    @Volatile private var lastDubChunkAt = 0L
    // دستگاه و ترکی که مسیریابی رویشان اعمال شده؛ اعمال تکراری روی همان دستگاه
    // باعث ری‌روت و قطع لحظه‌ای صدا می‌شود، پس فقط هنگام تغییر واقعی اعمال می‌کنیم
    private var routedDeviceId = Int.MIN_VALUE
    private var routedTrack: AudioTrack? = null
    private var lateCheckDoneForDevice = Int.MIN_VALUE
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoStopRunnable: Runnable? = null
    // --- حذف سکوت (۲.۲.۰) ---
    private var silenceHangoverUntil = 0L
    private var lastChunkSentAt = 0L
    private var skippedSilenceSamples = 0L
    // --- اتصال مجدد خودکار ---
    private var cfgApiKey: String = ""
    private var cfgPrefs: android.content.SharedPreferences? = null
    private var resumptionHandle: String? = null
    private var reconnectAttempts = 0
    @Volatile private var connectStartedAt = 0L
    private var wsClient: OkHttpClient? = null
    private val reconnectRunnable = Runnable {
        if (running) { val p = cfgPrefs; if (p != null) connectWebSocket(cfgApiKey, p) }
    }
    private val watchdogRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            // اگر اتصال در مرحله Setup گیر کرد، خودش دوباره تلاش کند
            if (!setupDone && connectStartedAt > 0 && System.currentTimeMillis() - connectStartedAt > 25000) {
                setStatus("اتصال گیر کرد — تلاش مجدد…")
                forceReconnect()
            }
            mainHandler.postDelayed(this, 10000)
        }
    }
    private fun scheduleReconnect() {
        if (!running) return
        setupDone = false; isReady = false
        reconnectAttempts++
        val delayMs = minOf(1000L * (1 shl minOf(reconnectAttempts, 4)), 15000L)
        setStatus("اتصال قطع شد — تلاش مجدد $reconnectAttempts تا ${(delayMs / 1000)} ثانیه دیگر…")
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.postDelayed(reconnectRunnable, delayMs)
    }
    private fun forceReconnect() {
        val old = webSocket; webSocket = null
        try { old?.cancel() } catch (e: Exception) {}
        scheduleReconnect()
    }

    private fun setStatus(s: String) {
        status = s
        getSystemService(NotificationManager::class.java).notify(1, buildNotification(s))
    }

    /** توقف با پیام خطای ماندگار در UI (stopAll وضعیت را «متوقف شد» می‌کند) */
    private fun stopWithError(msg: String) { stopAll(); status = msg }

    private fun buildNotification(text: String): Notification {
        val faLang = faLang()
        val stopIntent = PendingIntent.getService(
            this, 0, Intent(this, DubService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this, 1, Intent(this, DubService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "dub")
            .setContentTitle("همصدا")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null,
                if (isPaused) (if (faLang) "ادامه" else "Resume") else (if (faLang) "مکث" else "Pause"),
                pauseIntent).build())
            .addAction(Notification.Action.Builder(null, if (faLang) "توقف" else "Stop", stopIntent).build())
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun faLang(): Boolean =
        (getSharedPreferences("gld", MODE_PRIVATE).getString("appLang", "fa") ?: "fa") == "fa"

    /** اولویت هندزفری‌ها در حالت auto (عدد کمتر = اولویت بالاتر)؛ ۹۹ یعنی هندزفری نیست */
    private fun headsetPriority(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLE_HEADSET -> 0
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 1
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> 2
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> 3
        AudioDeviceInfo.TYPE_USB_HEADSET -> 4
        AudioDeviceInfo.TYPE_HEARING_AID -> 5
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> 6
        AudioDeviceInfo.TYPE_USB_DEVICE -> 7
        AudioDeviceInfo.TYPE_HDMI -> 8
        else -> 99
    }

    private fun deviceLabel(device: AudioDeviceInfo?): String {
        val fa = faLang()
        if (device == null) return if (fa) "بلندگوی گوشی" else "Phone speaker"
        val typeLabel = when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> if (fa) "گوشی تلفن" else "Earpiece"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> if (fa) "بلندگوی گوشی" else "Phone speaker"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES ->
                if (fa) "هندزفری سیمی" else "Wired headset"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET ->
                if (fa) "ایرپاد/هندزفری بلوتوثی" else "Bluetooth headset"
            AudioDeviceInfo.TYPE_HDMI -> "HDMI"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET ->
                if (fa) "هندزفری USB" else "USB headset"
            AudioDeviceInfo.TYPE_HEARING_AID -> if (fa) "سمعک" else "Hearing aid"
            else -> if (fa) "خروجی خارجی" else "External output"
        }
        var name = ""
        try { name = device.productName?.toString()?.trim() ?: "" } catch (e: Exception) {}
        return if (name.isEmpty() || name.equals(typeLabel, true) ||
            device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) typeLabel
        else "$typeLabel ($name)"
    }

    /**
     * انتخاب دستگاه خروجی:
     * - speaker: همیشه بلندگوی اصلی گوشی.
     * - auto/headset: بهترین هندزفری/ایرپاد متصل؛ اگر هیچ‌کدام متصل نبود، بلندگوی اصلی گوشی.
     *   (هرگز اسپیکر مکالمه/earpiece انتخاب نمی‌شود.)
     * در کانال voice دستگاه حتماً از فهرست availableCommunicationDevices انتخاب می‌شود،
     * چون setCommunicationDevice فقط دستگاه‌های همان فهرست را می‌پذیرد؛ پاس‌دادن نمونه‌ای
     * از getDevices باعث ردشدن انتخاب و ماندن صدا روی اسپیکر مکالمه می‌شد.
     */
    private fun chooseOutputDevice(): AudioDeviceInfo? {
        val am = getSystemService(AudioManager::class.java)
        val candidates: List<AudioDeviceInfo> = try {
            if (audioChannel == "media" || Build.VERSION.SDK_INT < 31) {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            } else {
                am.availableCommunicationDevices
            }
        } catch (e: Exception) { emptyList() }
        var speaker = candidates.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker == null) {
            // بلندگو در فهرست دستگاه‌های ارتباطی نبود؛ از فهرست کلی خروجی‌ها بگیرش
            // (رفتار نسخهٔ ۲٫۲٫۰؛ در بازسازی حذف شده بود)
            speaker = try {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            } catch (e: Exception) { null }
        }
        if (audioOutputMode == "speaker") return speaker
        val headset = candidates.filter { headsetPriority(it.type) < 99 }
            .minByOrNull { headsetPriority(it.type) }
        if (headset != null) return headset
        // کانال مدیا + حالت خودکار + بدون هندزفری: null یعنی پیش‌فرض سیستم
        // (بلندگوی اصلی)؛ انتخاب صریح بلندگو در ۲٫۳٫۰ مسیر صدا را عوض می‌کرد و
        // روی بعضی گوشی‌ها پخش را بریده‌بریده می‌کرد. کانال مدیا هرگز روی
        // اسپیکر مکالمه نمی‌رود، پس باگ قدیمی برنمی‌گردد.
        if (audioChannel == "media" && audioOutputMode == "auto") return null
        return speaker
    }

    /** اعمال مسیریابی روی AudioManager و AudioTrack؛ announce=true تغییر دستگاه را در وضعیت اعلام می‌کند */
    private fun applyAudioRouting(announce: Boolean = false) {
        if (!running) return
        val am = getSystemService(AudioManager::class.java)
        var device = chooseOutputDevice()
        // اگر دستگاه و ترک همان قبلی‌اند، هیچ کاری نکن: setCommunicationDevice و
        // setPreferredDevice و isSpeakerphoneOn تکراری روی بعضی گوشی‌ها هر بار
        // ری‌روت و قطع لحظه‌ای صدا می‌سازند (علت محتمل بریده‌بریده‌شدن از ۲٫۳٫۰).
        if ((device?.id ?: -1) == routedDeviceId && audioTrack === routedTrack && routedTrack != null) {
            outputLabel = deviceLabel(device)
            return
        }
        if (audioChannel == "media") {
            // دستگاه صریح (هندزفری یا بلندگوی اصلی)؛ null نمی‌گذاریم تا سیستم
            // خروجی را به اسپیکر مکالمه نبرد.
            try { audioTrack?.setPreferredDevice(device) } catch (e: Exception) {}
        } else {
            try { am.mode = AudioManager.MODE_IN_COMMUNICATION } catch (e: Exception) {}
            val wantSpeaker = device == null ||
                device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            if (Build.VERSION.SDK_INT >= 31) {
                var applied = false
                if (device != null) {
                    applied = try { am.setCommunicationDevice(device) } catch (e: Exception) { false }
                }
                if (!applied) {
                    // تلاش دوم با نمونهٔ بلندگو از فهرست دستگاه‌های ارتباطی
                    val speaker = try {
                        am.availableCommunicationDevices
                            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    } catch (e: Exception) { null }
                    if (speaker != null) {
                        applied = try { am.setCommunicationDevice(speaker) } catch (e: Exception) { false }
                        if (applied) device = speaker
                    }
                }
                // راستی‌آزمایی: اگر با وجود تلاش‌ها خروجی واقعی اسپیکر مکالمه ماند،
                // با مسیر قدیمی speakerphone بلندگوی اصلی را اجباری کن.
                val actualType = try { am.communicationDevice?.type } catch (e: Exception) { null }
                @Suppress("DEPRECATION")
                if (wantSpeaker && actualType == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                    // فقط وقتی انتخاب دستگاه جواب نداده و صدا روی اسپیکر مکالمه مانده؛
                    // صدازدن همیشگی isSpeakerphoneOn کنار setCommunicationDevice
                    // روی بعضی گوشی‌ها با آن درگیر می‌شود و صدا را قطع‌ووصل می‌کند.
                    am.isSpeakerphoneOn = true
                } else if (!wantSpeaker && actualType == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                    // هندزفری انتخاب شده ولی صدا روی گوشی تلفن مانده؛ یک بار دیگر تلاش کن
                    if (device != null) try { am.setCommunicationDevice(device) } catch (e: Exception) {}
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = wantSpeaker
                @Suppress("DEPRECATION")
                if (device != null && device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                    am.startBluetoothSco(); am.isBluetoothScoOn = true
                } else {
                    am.isBluetoothScoOn = false; am.stopBluetoothSco()
                }
            }
            try { audioTrack?.setPreferredDevice(device) } catch (e: Exception) {}
            // بررسی دیرهنگام: بعضی گوشی‌ها انتخاب دستگاه را کمی بعد از شروع پخش
            // به اسپیکر مکالمه برمی‌گردانند؛ اگر چنین شد، فقط یک بار برای هر
            // دستگاه دوباره اعمال کن تا حلقهٔ ری‌روت ساخته نشود.
            if (lateCheckDoneForDevice != (device?.id ?: -1)) {
                lateCheckDoneForDevice = device?.id ?: -1
                mainHandler.postDelayed({
                if (running && audioChannel != "media" && Build.VERSION.SDK_INT >= 31) {
                    val actual = try { am.communicationDevice?.type } catch (e: Exception) { null }
                    val target = chooseOutputDevice()
                    val targetType = target?.type ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    if (actual == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE &&
                        targetType != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                        try { am.mode = AudioManager.MODE_IN_COMMUNICATION } catch (e: Exception) {}
                        if (target != null) try { am.setCommunicationDevice(target) } catch (e: Exception) {}
                        if (targetType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                            @Suppress("DEPRECATION") am.isSpeakerphoneOn = true
                        }
                        try { audioTrack?.setPreferredDevice(target) } catch (e: Exception) {}
                    }
                }
                }, 700)
            }
        }
        val changed = (device?.id ?: -1) != currentDeviceId || (device?.type ?: -1) != currentDeviceType
        routedDeviceId = device?.id ?: -1
        routedTrack = audioTrack
        currentDeviceId = device?.id ?: -1
        currentDeviceType = device?.type ?: -1
        outputLabel = deviceLabel(device)
        if (announce && changed && isReady && !isPaused) {
            setStatus((if (faLang()) "خروجی صدا: " else "Audio output: ") + outputLabel)
        }
    }

    private fun startAudioRouting() {
        val am = getSystemService(AudioManager::class.java)
        prevAudioMode = am.mode
        currentDeviceId = -1
        currentDeviceType = -1
        routedDeviceId = Int.MIN_VALUE
        routedTrack = null
        lateCheckDoneForDevice = Int.MIN_VALUE
        if (deviceCallback == null) {
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) { scheduleRouting() }
                override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) { scheduleRouting() }
            }
            deviceCallback = cb
            try { am.registerAudioDeviceCallback(cb, mainHandler) } catch (e: Exception) {}
        }
        applyAudioRouting()
    }

    /** مسیریابی مجدد با تأخیر کوتاه (دی‌بانس وصل/قطع دستگاه) */
    private fun scheduleRouting() {
        routingRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { applyAudioRouting(announce = true) }
        routingRunnable = r
        mainHandler.postDelayed(r, 350)
    }

    private fun restoreAudioRouting() {
        val am = getSystemService(AudioManager::class.java)
        try { deviceCallback?.let { am.unregisterAudioDeviceCallback(it) } } catch (e: Exception) {}
        deviceCallback = null
        routingRunnable?.let { mainHandler.removeCallbacks(it) }
        routingRunnable = null
        try {
            if (audioChannel != "media") {
                if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
                am.mode = prevAudioMode
            }
        } catch (e: Exception) {}
        currentDeviceId = -1
        currentDeviceType = -1
        routedDeviceId = Int.MIN_VALUE
        routedTrack = null
        outputLabel = ""
    }

    private fun togglePaused() {
        if (!running) return
        isPaused = !isPaused
        if (isPaused) dubBuffer.clear()
        setStatus(when {
            isPaused && faLang() -> "دوبله موقتاً متوقف شد — برای ادامه مکث را بردارید"
            isPaused -> "Dubbing paused — resume when ready"
            faLang() -> "دوبله ادامه پیدا کرد"
            else -> "Dubbing resumed"
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopAll(); return START_NOT_STICKY }
        if (intent?.action == ACTION_TOGGLE_PAUSE) {
            // سرویس پیش‌زمینه است؛ برای مکث از اعلان/کاشی/شناور باید دوباره startForeground شود
            try {
                val text = status.ifEmpty { "همصدا" }
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(1, buildNotification(text), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                } else startForeground(1, buildNotification(text))
            } catch (e: Exception) {}
            if (running) togglePaused()
            else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel("dub") == null) {
            nm.createNotificationChannel(NotificationChannel("dub", "دوبله زنده", NotificationManager.IMPORTANCE_LOW))
        }
        val alreadyRunning = running
        val fgText = if (alreadyRunning && status.isNotEmpty()) status else "در حال اتصال…"
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, buildNotification(fgText), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(1, buildNotification(fgText))
        // شروع دوم (دابل‌تپ/شناور) نباید نخ ضبط و میکسر دوم بسازد و ضبط قبلی را پاک کند
        if (alreadyRunning) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent?.getParcelableExtra(EXTRA_DATA)
        if (data == null) { stopWithError("خطا: داده مجوز ضبط موجود نیست"); return START_NOT_STICKY }

        val prefs = getSharedPreferences("gld", MODE_PRIVATE)
        val apiKey = prefs.getString("apiKey", "") ?: ""
        targetLang = prefs.getString("target", "fa") ?: "fa"
        bufferMs = prefs.getInt("bufferMs", 1000)
        captionsEnabled = prefs.getBoolean("captions", true)
        liveDubGain = prefs.getInt("dubVol", 150) / 100f
        liveOrigMix = prefs.getInt("origMix", 0) / 100f
        liveSyncDelaySec = prefs.getFloat("syncDelay", 0f)
        liveSpeed = prefs.getInt("speedPct", 100) / 100f
        audioOutputMode = prefs.getString("audioOutput", "auto") ?: "auto"
        audioChannel = prefs.getString("audioChannel", "voice") ?: "voice"
        liveCaptionSize = prefs.getInt("captionSize", 17)
        liveSilenceGate = prefs.getBoolean("silenceGate", false)
        liveMuteDub = prefs.getBoolean("muteDub", false)
        // حجم صدای اصلی مدیا (مستقل از دوبله): پیش‌فرض ۵۰٪ تا صدای اصلی روی دوبله نیفتد؛
        // در کانال مدیا بهرهٔ دوبله به همان نسبت جبران می‌شود تا حجم دوبله عوض نشود
        try {
            val am = getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val pct = prefs.getInt("mediaVol", 50).coerceIn(0, 100)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (pct * max + 50) / 100, 0)
            liveDubCompensation = if (audioChannel == "media" && pct in 1..99)
                minOf(100f / pct, 2.5f) else 1f
        } catch (e: Exception) {}
        if (apiKey.isEmpty()) { stopWithError("خطا: API Key تنظیم نشده"); return START_NOT_STICKY }

        running = true; isRunning = true; isReady = false; isPaused = false; beepPlayed = false; setupDone = false
        sentChunks = 0; recvChunks = 0; skippedSilenceChunks = 0
        skippedSilenceSamples = 0; silenceHangoverUntil = 0; lastChunkSentAt = 0
        val langLabel = mapOf("fa" to "فارسی (FA)","en" to "English (EN)","ar" to "العربية","tr" to "Türkçe","es" to "Español","fr" to "Français","de" to "Deutsch","ru" to "Русский","zh-Hans" to "中文","ja" to "日本語","ko" to "한국어","hi" to "हिन्दी")[targetLang] ?: targetLang
        val toneLabel = mapOf("natural" to "طبیعی و انسانی","colloquial" to "محاوره‌ای","formal" to "رسمی","neutral" to "خنثی / آموزشی","cinematic" to "سینمایی","kids" to "کودک")[prefs.getString("tone","natural")] ?: ""
        SessionStore.begin(this, "دوبله همصدا", "زبان: $langLabel • لحن: $toneLabel")
        reconnectAttempts = 0; resumptionHandle = null
        cfgApiKey = apiKey; cfgPrefs = prefs
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, 10000)
        startTimeMs = System.currentTimeMillis()
        clearTranscript()
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Hamseda:Dub").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {}
        val autoStopMin = prefs.getInt("autoStopMin", 0)
        if (autoStopMin > 0) {
            val r = Runnable {
                stopAll()
                status = if (faLang()) "دوبله با تایمر توقف خودکار پایان یافت" else "Dubbing ended by the auto-stop timer"
            }
            autoStopRunnable = r
            mainHandler.postDelayed(r, autoStopMin * 60000L)
        }
        startAudioRouting()
        if (captionsEnabled) mainHandler.post { showOverlay() }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        try {
            projection = mpm.getMediaProjection(resultCode, data)
            if (projection == null) { stopWithError("خطا: مجوز ضبط صدا معتبر نیست؛ دوباره شروع کنید"); return START_NOT_STICKY }
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { mainHandler.post { stopAll() } }
            }, mainHandler)
            startMixer()
            connectWebSocket(apiKey, prefs)
            startCapture()
        } catch (e: Exception) {
            stopWithError("خطا در شروع ضبط صدا؛ دوباره شروع کنید")
            return START_NOT_STICKY
        }
        setStatus("در حال اتصال به Gemini…")
        // توکن MediaProjection یک‌بارمصرف است؛ restart خودکار سیستم بی‌فایده است
        return START_NOT_STICKY
    }

    // ---------- ضبط صدای داخلی + تغذیه خط تأخیر میکس ----------
    private fun startCapture() {
        val proj = projection ?: return
        // excludeUid: صدای خود همصدا (دوبله) دوباره ضبط و برای Gemini ارسال نشود
        val config = try {
            AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(Process.myUid())
                .build()
        } catch (e: Exception) {
            AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
        }
        val sampleRate = 44100
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(config)
            .setAudioFormat(AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minBuf, sampleRate))
            .build()
        audioRecord = record
        record.startRecording()
        captureThread = thread(name = "capture") {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) } catch (e: Exception) {}
            val resampler = Resampler(sampleRate, 16000)
            var chunkBuf = ByteArray(6400)
            var chunkSize = 0
            val buf = ShortArray(2048)
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n <= 0) { Thread.sleep(30); continue }
                delayLine.write(buf, n) // صدای اصلی برای میکس
                if (isPaused) { chunkSize = 0; continue }
                if (liveSilenceGate) {
                    // حذف سکوت برای صرفه‌جویی سهمیه: فقط وقتی صدا از آستانه رد شود ارسال ادامه دارد
                    var peak = 0
                    var sumSq = 0.0
                    for (i in 0 until n) {
                        val v = buf[i].toInt()
                        val a = if (v < 0) -v else v
                        if (a > peak) peak = a
                        sumSq += v.toDouble() * v
                    }
                    val rms = kotlin.math.sqrt(sumSq / n)
                    val now = System.currentTimeMillis()
                    if (rms > 140.0 || peak > 900) silenceHangoverUntil = now + 1500
                    if (now > silenceHangoverUntil) {
                        skippedSilenceSamples += n
                        skippedSilenceChunks = (skippedSilenceSamples / 4410).toInt()
                        // با صفرکردن chunkSize، تکهٔ ساکت فعلی (~۱٫۵KB) هرگز به ۳۲۰۰ بایت نمی‌رسد و ارسال نمی‌شود
                        chunkSize = 0
                        // ضربان نگه‌دارندهٔ اتصال هر ۴ ثانیه سکوت
                        if (now - lastChunkSentAt > 4000) sendAudio(ByteArray(3200))
                    }
                }
                val out16 = resampler.process(buf, n)
                if (chunkSize + out16.size * 2 > chunkBuf.size) {
                    chunkBuf = chunkBuf.copyOf(maxOf(chunkBuf.size * 2, chunkSize + out16.size * 2))
                }
                for (sample in out16) {
                    chunkBuf[chunkSize++] = (sample.toInt() and 0xFF).toByte()
                    chunkBuf[chunkSize++] = ((sample.toInt() shr 8) and 0xFF).toByte()
                }
                while (chunkSize >= 3200) {
                    sendAudio(chunkBuf.copyOfRange(0, 3200))
                    chunkSize -= 3200
                    if (chunkSize > 0) System.arraycopy(chunkBuf, 3200, chunkBuf, 0, chunkSize)
                }
            }
        }
    }

    /**
     * ری‌سمپلر باکیفیت: هنگام کاهش نرخ (۴۴٫۱k→۱۶k) میانگین‌گیری جعبه‌ای ضد aliasing،
     * هنگام افزایش نرخ (۲۴k→۴۴٫۱k) درون‌یابی مکعبی Catmull-Rom.
     */
    private class Resampler(private val inRate: Int, @Volatile var outRate: Int) {
        private val step: Double get() = inRate.toDouble() / outRate
        private var phase = 0.0
        fun process(input: ShortArray, count: Int): ShortArray {
            if (count <= 0) return ShortArray(0)
            val out = ArrayList<Short>(count * outRate / inRate + 8)
            var i = phase
            while (i < count) {
                val value: Double = if (step > 1.0) {
                    val radius = step / 2
                    val from = maxOf(0, (i - radius).toInt())
                    val to = minOf(count - 1, (i + radius).toInt())
                    var sum = 0.0
                    for (j in from..to) sum += input[j]
                    sum / (to - from + 1)
                } else {
                    val i0 = i.toInt(); val frac = i - i0
                    val p0 = input[maxOf(0, i0 - 1)].toDouble()
                    val p1 = input[i0].toDouble()
                    val p2 = input[minOf(count - 1, i0 + 1)].toDouble()
                    val p3 = input[minOf(count - 1, i0 + 2)].toDouble()
                    val f2 = frac * frac; val f3 = f2 * frac
                    0.5 * ((2 * p1) + (-p0 + p2) * frac +
                        (2 * p0 - 5 * p1 + 4 * p2 - p3) * f2 +
                        (-p0 + 3 * p1 - 3 * p2 + p3) * f3)
                }
                out.add(value.toInt().coerceIn(-32768, 32767).toShort())
                i += step
            }
            phase = i - count
            if (phase < 0) phase = 0.0
            return out.toShortArray()
        }
    }

    /** خط تأخیر حلقوی برای صدای اصلی (همگام‌سازی با دوبله) */
    private class DelayLine(private val capacity: Int) {
        private val buf = ShortArray(capacity)
        @Volatile private var writePos = 0L
        private var readPos = -1L
        @Synchronized fun write(data: ShortArray, count: Int) {
            for (i in 0 until count) { buf[(writePos % capacity).toInt()] = data[i]; writePos++ }
        }
        @Synchronized fun readInto(out: FloatArray, delaySamples: Int, gain: Float) {
            if (readPos < 0) readPos = writePos - delaySamples - out.size
            val expected = writePos - delaySamples - out.size
            if (readPos < expected - 2205 || readPos > expected + 2205) readPos = expected
            for (i in out.indices) {
                val idx = readPos + i
                out[i] = if (idx < 0 || idx >= writePos || writePos - idx > capacity) 0f
                         else buf[(idx % capacity).toInt()] / 32768f * gain
            }
            readPos += out.size
        }
        @Synchronized fun reset() { writePos = 0; readPos = -1 }
    }

    /** بافر صدای دوبله (نمونه‌های 44.1kHz آماده میکس) */
    private class DubBuffer {
        private val queue = java.util.ArrayDeque<ShortArray>()
        private var headOffset = 0
        @Volatile var total = 0; private set
        @Synchronized fun push(data: ShortArray) { queue.add(data); total += data.size }
        /** تعداد نمونهٔ واقعی خوانده‌شده را برمی‌گرداند (کمتر از out.size یعنی بافر خالی شده) */
        @Synchronized fun readInto(out: FloatArray, gain: Float): Int {
            var written = 0
            while (written < out.size && !queue.isEmpty()) {
                val head = queue.peek()!!
                val avail = head.size - headOffset
                val take = minOf(avail, out.size - written)
                for (j in 0 until take) out[written + j] = head[headOffset + j] / 32768f * gain
                written += take; headOffset += take; total -= take
                if (headOffset >= head.size) { queue.poll(); headOffset = 0 }
            }
            for (j in written until out.size) out[j] = 0f
            return written
        }
        @Synchronized fun clear() { queue.clear(); headOffset = 0; total = 0 }
        /** حذف قدیمی‌ترین نمونه‌ها برای همگام‌سازی دوباره وقتی سرعت کم باعث عقب‌افتادن زیاد شد */
        @Synchronized fun dropSamples(n: Int) {
            var remaining = n
            while (remaining > 0 && !queue.isEmpty()) {
                val head = queue.peek()!!
                val avail = head.size - headOffset
                val take = minOf(avail, remaining)
                headOffset += take; total -= take; remaining -= take
                if (headOffset >= head.size) { queue.poll(); headOffset = 0 }
            }
        }
    }

    private fun sendAudio(chunk: ByteArray) {
        lastChunkSentAt = System.currentTimeMillis()
        if (!setupDone || webSocket == null) { // در فاصله اتصال مجدد، صدا صف می‌شود تا از دست نرود
            synchronized(pendingChunks) { if (pendingChunks.size < 100) pendingChunks.add(chunk) }
            return
        }
        val ws = webSocket ?: return
        val msg = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject()
            .put("data", Base64.encodeToString(chunk, Base64.NO_WRAP))
            .put("mimeType", "audio/pcm;rate=16000")))
        if (ws.send(msg.toString())) sentChunks++
    }

    // ---------- اتصال Gemini Live ----------
    private fun connectWebSocket(apiKey: String, prefs: android.content.SharedPreferences) {
        val tone = prefs.getString("tone", "natural") ?: "natural"
        val model = prefs.getString("model", "gemini-4-live-translate") ?: "gemini-4-live-translate"
        val voiceMode = prefs.getString("voiceMode", "auto") ?: "auto"
        val voiceName = prefs.getString("voiceName", "Kore") ?: "Kore"
        val echo = prefs.getBoolean("echo", false)
        val custom = prefs.getString("customInstruction", "") ?: ""
        val langNames = mapOf("fa" to "Persian (Farsi)", "en" to "English", "ar" to "Arabic", "tr" to "Turkish", "es" to "Spanish", "fr" to "French", "de" to "German", "ru" to "Russian", "zh-Hans" to "Chinese", "ja" to "Japanese", "ko" to "Korean", "hi" to "Hindi")
        val tones = mapOf(
            "natural" to "Translate into natural spoken {LANG}, exactly as a professional human dubbing actor would say it. Preserve the speaker's emotion, energy, emphasis and natural pace. Never sound literal, written or robotic, and do not pause in the middle of a sentence.",
            "colloquial" to "Translate into informal, everyday spoken {LANG} like a native speaker chatting naturally. Preserve emotion and pace and keep delivery smooth without mid-sentence pauses.",
            "formal" to "Translate into formal, respectful spoken {LANG} as a professional presenter would deliver it, smoothly and naturally.",
            "neutral" to "Translate into clear, neutral spoken {LANG} suitable for educational content, with calm natural delivery.",
            "cinematic" to "Translate as cinematic dubbing into spoken {LANG}: preserve the acting, emotion and dramatic timing like a real film dubbing actor.",
            "kids" to "Translate into simple, warm spoken {LANG} suitable for children, with a friendly natural voice."
        )
        var instruction = (tones[tone] ?: tones["natural"]!!).replace("{LANG}", langNames[targetLang] ?: targetLang)
        val speedPct = prefs.getInt("speedPct", 100)
        if (speedPct < 95) instruction += " Speak slowly, clearly and calmly, with a measured pace and small pauses between sentences so every word is easy to follow."
        else if (speedPct > 108) instruction += " Speak at a brisk, energetic pace."
        if (custom.trim().isNotEmpty()) instruction += " " + custom.trim()
        val client = wsClient ?: OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build().also { wsClient = it }
        connectStartedAt = System.currentTimeMillis()
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=" + URLEncoder.encode(apiKey, "UTF-8")
        webSocket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val genConfig = JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                if (model.contains("translate")) {
                    genConfig.put("translationConfig", JSONObject()
                        .put("targetLanguageCode", targetLang)
                        .put("echoTargetLanguage", echo))
                }
                if (voiceMode == "preset") {
                    genConfig.put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                        .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))))
                }
                val setupObj = JSONObject()
                    .put("model", "models/$model")
                    .put("generationConfig", genConfig)
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject())
                    .put("sessionResumption", if (resumptionHandle != null) JSONObject().put("handle", resumptionHandle) else JSONObject())
                if (model.contains("translate")) {
                    setupObj.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction))))
                } else {
                    setupObj.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject()
                        .put("text", "You are a live dubbing interpreter. Translate everything you hear into ${langNames[targetLang]} immediately and speak only the translation. $instruction"))))
                }
                ws.send(JSONObject().put("setup", setupObj).toString())
            }
            override fun onMessage(ws: WebSocket, text: String) = handleMessage(text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handleMessage(bytes.utf8())
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (!running || webSocket !== ws) return
                webSocket = null
                val http = response?.code ?: 0
                if (http == 400 || http == 401 || http == 403 || http == 404) {
                    // کلید/مدل/منطقه رد شده؛ تلاش مجدد خودکار درستش نمی‌کند
                    val faLang = (getSharedPreferences("gld", MODE_PRIVATE).getString("appLang", "fa") ?: "fa") == "fa"
                    stopWithError(if (faLang) "اتصال رد شد (HTTP $http) — کلید API، مدل و VPN/شبکه را بررسی کنید"
                                  else "Connection rejected (HTTP $http) — check API key, model and VPN/network")
                } else scheduleReconnect() // خطای شبکه (مثل ping بدون pong) → اتصال مجدد خودکار
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (!running || webSocket !== ws) return
                webSocket = null
                if (code == 1007 || code == 1008) {
                    val faLang = (getSharedPreferences("gld", MODE_PRIVATE).getString("appLang", "fa") ?: "fa") == "fa"
                    val detail = reason.take(120)
                    stopWithError(if (faLang) "اتصال توسط سرور بسته شد ($code) $detail — کلید/مدل را بررسی کنید"
                                  else "Server closed the connection ($code) $detail — check key/model")
                } else scheduleReconnect()
            }
        })
    }

    /** بیپ آماده‌باش روی کانال مکالمه تا توسط ضبط صدای داخلی گرفته و برای Gemini ارسال نشود */
    private fun playReadyBeep() {
        try {
            val tg = android.media.ToneGenerator(if (audioChannel == "media") AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL, 95)
            tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 380)
            mainHandler.postDelayed({ try { tg.release() } catch (e: Exception) {} }, 700)
        } catch (e: Exception) {}
    }

    private val dubResampler = Resampler(24000, 44100)
    private fun handleMessage(text: String) {
        val msg = try { JSONObject(text) } catch (e: Exception) { return }
        msg.optJSONObject("sessionResumptionUpdate")?.optString("newHandle")?.let {
            if (it.isNotEmpty()) resumptionHandle = it
        }
        if (msg.has("goAway")) { forceReconnect(); return }
        if (msg.has("setupComplete")) {
            setupDone = true; reconnectAttempts = 0
            val firstReady = !beepPlayed
            isReady = true
            val faLang = (getSharedPreferences("gld", MODE_PRIVATE).getString("appLang", "fa") ?: "fa") == "fa"
            if (firstReady) {
                beepPlayed = true
                setStatus(if (faLang) "آماده است ✓ — حالا ویدئو را پلی کنید" else "Ready ✓ — now play the video")
                if (getSharedPreferences("gld", MODE_PRIVATE).getBoolean("beepReady", true)) playReadyBeep()
            } else {
                setStatus(if (faLang) "متصل شد ✓ — در حال دوبله" else "Connected ✓ — dubbing")
            }
            synchronized(pendingChunks) {
                val ws = webSocket
                while (!pendingChunks.isEmpty() && ws != null) {
                    val chunk = pendingChunks.poll()!!
                    val m = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject()
                        .put("data", Base64.encodeToString(chunk, Base64.NO_WRAP))
                        .put("mimeType", "audio/pcm;rate=16000")))
                    if (ws.send(m.toString())) sentChunks++
                }
            }
            return
        }
        val sc = msg.optJSONObject("serverContent") ?: return
        val outT = sc.optJSONObject("outputTranscription")?.optString("text")
        if (!outT.isNullOrEmpty()) {
            val elapsedMs = if (startTimeMs > 0) System.currentTimeMillis() - startTimeMs else 0
            appendTranscript(elapsedMs / 1000, outT)
            SessionStore.addCaption(elapsedMs, outT)
            if (captionsEnabled) mainHandler.post { updateCaption(outT) }
        }
        val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts") ?: return
        for (i in 0 until parts.length()) {
            val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data")
            if (!data.isNullOrEmpty() && !isPaused) {
                recvChunks++
                val raw = Base64.decode(data, Base64.DEFAULT)
                val shorts = ShortArray(raw.size / 2)
                for (j in shorts.indices) shorts[j] = ((raw[j * 2].toInt() and 0xFF) or ((raw[j * 2 + 1].toInt() and 0xFF) shl 8)).toShort()
                // اول صف پخش، بعد ضبط روی دیسک: نوشتن فایل روی نخ وب‌سوکت نباید
                // رسیدن صدا به بافر پخش را عقب بیندازد
                lastDubChunkAt = System.currentTimeMillis()
                // کنترل سرعت گفتار: نرخ خروجی ری‌سمپلر با سرعت انتخابی تنظیم می‌شود
                dubResampler.outRate = (44100 / liveSpeed.coerceIn(0.7f, 1.2f)).toInt()
                dubBuffer.push(dubResampler.process(shorts, shorts.size))
                SessionStore.writePcm(shorts, if (startTimeMs > 0) System.currentTimeMillis() - startTimeMs else 0)
            }
        }
    }

    // ---------- میکسر و پخش (دوبله + صدای اصلی، از اسپیکر اصلی) ----------
    private fun startMixer() {
        val minBuf = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(if (audioChannel == "media") AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder()
                .setSampleRate(44100)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            // بافر ترک نیم‌ثانیه: cushion اصلی در dubBuffer می‌ماند (قابل مدیریت و
            // بافرگیری مجدد) و تأخیر کلی کمتر می‌شود؛ بافر یک‌ثانیه‌ای قبلی فقط
            // تأخیر اضافه می‌کرد و جلوی بریده‌شدن را نمی‌گرفت
            .setBufferSizeInBytes(maxOf(minBuf, 44100))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack = track
        applyAudioRouting()
        mixThread = thread(name = "mixer") {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) } catch (e: Exception) {}
            val block = 2048
            val dubF = FloatArray(block); val origF = FloatArray(block); val outS = ShortArray(block)
            val targetSamples = 44100 * bufferMs / 1000
            // هدف بافرگیری مجدد وسط گفتار: حدود ۰٫۲۵ تا ۰٫۵ ثانیه
            val refillSamples = 44100 * (bufferMs / 2).coerceIn(250, 500) / 1000
            var started = false
            var rebuffering = false
            var rebufferSince = 0L
            val t0 = System.currentTimeMillis()
            while (running) {
                if (!started) {
                    if (dubBuffer.total >= targetSamples || System.currentTimeMillis() - t0 > 2500) { track.play(); started = true }
                    else { Thread.sleep(30); continue }
                }
                if (isPaused) { outS.fill(0); rebuffering = false } else {
                // بافرگیری مجدد: اگر بافر وسط گفتار خالی شد (چانک‌ها بریده‌بریده
                // می‌رسند)، به‌جای پخش تکه‌تکه با سکوت‌های وسط جمله، صبر کن تا
                // بافر دوباره پر شود و بعد پیوسته پخش کن. سکوت طبیعی بین جمله‌ها
                // (چانکی در ۲ ثانیهٔ اخیر نرسیده) بافرگیری را فعال نمی‌کند.
                val nowMs = System.currentTimeMillis()
                if (rebuffering && (dubBuffer.total >= refillSamples || nowMs - rebufferSince > 2500)) {
                    rebuffering = false
                }
                if (rebuffering) {
                    dubF.fill(0f)
                } else {
                    // سقف بهرهٔ کلی تا محدودکنندهٔ tanh اشباع و صدا خشن/بریده نشود
                    val gain = if (liveMuteDub) 0f else minOf(liveDubGain * liveDubCompensation, 2.2f)
                    val got = dubBuffer.readInto(dubF, gain)
                    if (got < block && nowMs - lastDubChunkAt < 2000) {
                        rebuffering = true
                        rebufferSince = nowMs
                    }
                }
                // اگر به‌خاطر سرعت کم، دوبله بیش از حد از تصویر عقب افتاد، به‌آرامی همگام شو
                if (dubBuffer.total > 44100 * 7) dubBuffer.dropSamples(dubBuffer.total - 44100 * 3)
                delayLine.readInto(origF, (liveSyncDelaySec * 44100).toInt(), liveOrigMix)
                for (i in 0 until block) {
                    // محدودکنندهٔ نرم tanh بالای ۰٫۸۵ به‌جای برش سخت (صدای تمیزتر هنگام تقویت)
                    val v = dubF[i] + origF[i]
                    val limited = when {
                        v > 0.85f -> 0.85f + (kotlin.math.tanh((v - 0.85f) / 0.15f) * 0.15f)
                        v < -0.85f -> -0.85f + (kotlin.math.tanh((v + 0.85f) / 0.15f) * 0.15f)
                        else -> v
                    }
                    outS[i] = (limited * 32767).toInt().toShort()
                }
                }
                var off = 0
                var writeRetries = 0
                while (off < block && running) {
                    val w = track.write(outS, off, block - off)
                    if (w <= 0) {
                        // بقیهٔ بلاک را دور نریز؛ چند بار دیگر تلاش کن
                        if (++writeRetries > 20) break
                        Thread.sleep(10); continue
                    }
                    off += w
                }
            }
        }
    }

    // ---------- زیرنویس شناور ----------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showOverlay() {
        if (overlayView != null) return
        windowManager = getSystemService(WindowManager::class.java)
        val tv = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = liveCaptionSize.toFloat()
            background = GradientDrawable().apply {
                setColor(0xCC0A0A14.toInt())
                cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(18), dp(10), dp(18), dp(10))
            maxWidth = (resources.displayMetrics.widthPixels * 0.92).toInt()
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
            textDirection = if (faLang()) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = 90 }
        try { windowManager?.addView(tv, params); overlayView = tv } catch (e: Exception) {}
    }
    private fun updateCaption(text: String) {
        overlayView?.textSize = liveCaptionSize.toFloat()
        overlayView?.text = text
    }
    private fun hideOverlay() {
        overlayView?.let { try { windowManager?.removeView(it) } catch (e: Exception) {} }
        overlayView = null
    }

    private fun stopAll() {
        if (!running && audioRecord == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
        val wasRunning = running
        running = false; isRunning = false; isReady = false; isPaused = false; setupDone = false
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
        try { wakeLock?.release() } catch (e: Exception) {}
        wakeLock = null
        if (wasRunning) {
            SessionStore.finish()
            val p = getSharedPreferences("gld", MODE_PRIVATE)
            if (p.getBoolean("autoSave", false) && SessionStore.hasAudio()) {
                val appCtx = applicationContext
                thread(name = "autosave") {
                    try { SessionStore.saveAudio(appCtx, "m4a"); SessionStore.saveSrt(appCtx) } catch (e: Exception) {}
                }
            }
        }
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.removeCallbacks(watchdogRunnable)
        try { webSocket?.close(1000, "stop") } catch (e: Exception) {}
        webSocket = null
        try { audioRecord?.stop(); audioRecord?.release() } catch (e: Exception) {}
        audioRecord = null
        try { audioTrack?.stop(); audioTrack?.release() } catch (e: Exception) {}
        audioTrack = null
        captureThread?.interrupt(); mixThread?.interrupt()
        dubBuffer.clear(); delayLine.reset()
        synchronized(pendingChunks) { pendingChunks.clear() }
        restoreAudioRouting()
        mainHandler.post { hideOverlay() }
        try { projection?.stop() } catch (e: Exception) {}
        projection = null
        status = "متوقف شد"; startTimeMs = 0
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { stopAll(); super.onDestroy() }
}
