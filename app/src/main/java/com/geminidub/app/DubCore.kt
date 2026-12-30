package com.geminidub.app

import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * منطق خالص هستهٔ دوبله — جدا از اندروید تا با تست واحد روی JVM بررسی شود.
 * مقادیر و رفتارها همان نسخهٔ اثبات‌شدهٔ ۲٫۲٫۰ هستند، مگر جاهایی که صریح گفته شده.
 */
object DubCore {
    /** محدودکنندهٔ نرم tanh با زانوی ۰٫۸۵ و پهنای ۰٫۱۵ (عین ۲٫۲٫۰) */
    fun limitSample(v: Float): Float = when {
        v > 0.85f -> 0.85f + (tanh((v - 0.85f) / 0.15f) * 0.15f)
        v < -0.85f -> -0.85f + (tanh((v + 0.85f) / 0.15f) * 0.15f)
        else -> v
    }

    /**
     * جبران حجم دوبله در کانال مدیا وقتی صدای اصلی مدیا کم می‌شود.
     * نگاشت شاخص ولوم اندروید لگاریتمی است؛ جبران خطی 100/pct (نسخهٔ ۲٫۳٫۱)
     * بیش‌جبران می‌کرد و صدا را به اشباع می‌برد. ریشهٔ دوم ملایم‌تر است.
     */
    fun dubCompensation(mediaPct: Int, mediaChannel: Boolean): Float {
        if (!mediaChannel || mediaPct !in 1..99) return 1f
        return minOf(sqrt(100f / mediaPct), 1.6f)
    }

    /** بهرهٔ نهایی دوبله در میکسر؛ سقف ۱٫۸ تا محدودکننده اشباع نشود */
    fun dubGain(dubGainSetting: Float, compensation: Float, muteDub: Boolean): Float =
        if (muteDub) 0f else minOf(dubGainSetting * compensation, 1.8f)

    /** اولویت هندزفری‌ها (عدد کمتر = اولویت بالاتر)؛ ۹۹ یعنی هندزفری نیست (عین ۲٫۲٫۰) */
    fun headsetPriority(type: Int): Int = when (type) {
        26 -> 0 // TYPE_BLE_HEADSET
        7, 8 -> 1 // TYPE_BLUETOOTH_SCO, TYPE_BLUETOOTH_A2DP
        3 -> 2 // TYPE_WIRED_HEADSET
        4 -> 3 // TYPE_WIRED_HEADPHONES
        22 -> 4 // TYPE_USB_HEADSET
        23 -> 5 // TYPE_HEARING_AID
        27 -> 6 // TYPE_BLE_SPEAKER
        11 -> 7 // TYPE_USB_DEVICE
        9 -> 8 // TYPE_HDMI
        else -> 99
    }

    const val TYPE_BUILTIN_EARPIECE = 1
    const val TYPE_BUILTIN_SPEAKER = 2

    /**
     * آیا اعمال مسیریابی را می‌شود رد کرد؟ فقط وقتی دستگاه و ترک همان قبلی‌اند
     * و خروجی واقعی هم درست است. اگر سیستم مسیر را به اسپیکر مکالمه برگردانده
     * ولی هدف اسپیکر مکالمه نیست، باید دوباره اعمال شود (اصلاح باگ قفل‌شدن ۲٫۳٫۲).
     */
    fun shouldSkipRouting(
        targetDeviceId: Int, routedDeviceId: Int, sameTrack: Boolean,
        mediaChannel: Boolean, actualDeviceType: Int?, targetDeviceType: Int?
    ): Boolean {
        if (targetDeviceId != routedDeviceId || !sameTrack) return false
        if (mediaChannel) return true
        val target = targetDeviceType ?: TYPE_BUILTIN_SPEAKER
        if (actualDeviceType == TYPE_BUILTIN_EARPIECE && target != TYPE_BUILTIN_EARPIECE) return false
        return true
    }

    /**
     * آیا بعد از قطع دستگاه خروجی وسط دوبله، ترک پخش باید بازسازی شود؟ (۲٫۴٫۱)
     * فقط وقتی دستگاه قبلی هندزفری/ایرپاد بوده و مقصد جدید اسپیکر گوشی است
     * (در کانال مدیا مقصد null یعنی پیش‌فرض سیستم = اسپیکر). ترک پخشی که روی
     * خروجی بلوتوث باز شده، بعد از قطع آن روی بعضی گوشی‌ها با همان پیکربندی
     * قبلی به کار ادامه می‌دهد و صدا بریده‌بریده و نویزی می‌شود تا برنامه
     * ری‌استارت شود؛ بازسازی داخلی ترک همان ری‌استارت را فقط برای بخش پخش
     * انجام می‌دهد. اگر هندزفری دیگری مقصد باشد یا از اول روی اسپیکر بوده‌ایم،
     * مسیریابی معمولی کافی است و هیچ بازسازی‌ای لازم نیست.
     */
    fun shouldRecoverPlaybackAfterRemoval(
        previousDeviceType: Int?, newTargetType: Int?, running: Boolean
    ): Boolean {
        if (!running) return false
        val prev = previousDeviceType ?: return false
        if (headsetPriority(prev) >= 99) return false
        return newTargetType == null || newTargetType == TYPE_BUILTIN_SPEAKER
    }

    /** تجمیع زیرنویس برای SRT (عین ۲٫۲٫۰): فاصلهٔ کمتر از ۱۶۰۰ms و بازهٔ کمتر از ۷۰۰۰ms و سقف ۱۰۰ نویسه */
    fun shouldMergeCaption(prevEndMs: Long, prevStartMs: Long, prevTextLen: Int, newStartMs: Long): Boolean =
        newStartMs - prevEndMs < 1600 && newStartMs - prevStartMs < 7000 && prevTextLen < 100
}

/** بافر صدای دوبله (نمونه‌های 44.1kHz آمادهٔ میکس) — عین رفتار ۲٫۲٫۰ */
class DubBuffer {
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
    /** حذف قدیمی‌ترین نمونه‌ها برای همگام‌سازی دوباره وقتی دوبله بیش از حد عقب افتاد */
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
