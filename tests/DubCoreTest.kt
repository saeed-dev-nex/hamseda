package com.geminidub.app

// تست واحد منطق‌های حساس هستهٔ دوبله — روی JVM اجرا می‌شود:
// kotlinc DubCore.kt tests/DubCoreTest.kt -include-runtime -d /tmp/test.jar && java -jar /tmp/test.jar
private var passed = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) throw AssertionError("FAIL: $name")
    passed++; println("ok - $name")
}
private fun near(a: Float, b: Float) = kotlin.math.abs(a - b) < 0.001f

fun main() {
    // محدودکنندهٔ نرم (عین ۲٫۲٫۰)
    check("limiter passthrough", near(DubCore.limitSample(0.5f), 0.5f))
    check("limiter knee", near(DubCore.limitSample(0.85f), 0.85f))
    check("limiter ceiling", DubCore.limitSample(3f) <= 1.0f && DubCore.limitSample(3f) > 0.99f)
    check("limiter negative", DubCore.limitSample(-3f) >= -1.0f)

    // جبران بهره: ملایم، بدون اشباع
    check("comp voice channel = 1", DubCore.dubCompensation(50, false) == 1f)
    check("comp 100% = 1", DubCore.dubCompensation(100, true) == 1f)
    check("comp 50% sqrt2", near(DubCore.dubCompensation(50, true), 1.414f))
    check("comp cap 1.6", DubCore.dubCompensation(10, true) == 1.6f)
    check("gain default no saturation cap", DubCore.dubGain(1.5f, DubCore.dubCompensation(50, true), false) == 1.8f)
    check("gain mute", DubCore.dubGain(1.5f, 1.4f, true) == 0f)
    check("gain plain", near(DubCore.dubGain(1.5f, 1f, false), 1.5f))

    // اولویت هندزفری (عین ۲٫۲٫۰)
    check("priority BLE headset first", DubCore.headsetPriority(26) == 0)
    check("priority earpiece never", DubCore.headsetPriority(1) == 99)
    check("priority speaker never", DubCore.headsetPriority(2) == 99)
    check("priority wired", DubCore.headsetPriority(3) == 2)

    // تصمیم ردکردن مسیریابی تکراری
    check("skip same device+track, actual ok",
        DubCore.shouldSkipRouting(5, 5, true, false, 2, 2))
    check("no skip when system fell back to earpiece",
        !DubCore.shouldSkipRouting(5, 5, true, false, 1, 2))
    check("no skip when device changed",
        !DubCore.shouldSkipRouting(6, 5, true, false, 2, 2))
    check("no skip when track changed",
        !DubCore.shouldSkipRouting(5, 5, false, false, 2, 2))
    check("skip media channel same device",
        DubCore.shouldSkipRouting(-1, -1, true, true, null, null))

    // بازیابی پخش بعد از قطع هندزفری وسط دوبله (۲٫۴٫۱)
    check("recover bluetooth -> speaker",
        DubCore.shouldRecoverPlaybackAfterRemoval(8, 2, true))
    check("recover BLE headset -> media default (null)",
        DubCore.shouldRecoverPlaybackAfterRemoval(26, null, true))
    check("recover wired headset -> speaker",
        DubCore.shouldRecoverPlaybackAfterRemoval(3, 2, true))
    check("no recover when another headset takes over",
        !DubCore.shouldRecoverPlaybackAfterRemoval(8, 3, true))
    check("no recover when already on speaker",
        !DubCore.shouldRecoverPlaybackAfterRemoval(2, 2, true))
    check("no recover from earpiece",
        !DubCore.shouldRecoverPlaybackAfterRemoval(1, 2, true))
    check("no recover when not running",
        !DubCore.shouldRecoverPlaybackAfterRemoval(8, 2, false))
    check("no recover without previous device",
        !DubCore.shouldRecoverPlaybackAfterRemoval(null, 2, true))

    // بافر پخش: FIFO، خواندن جزئی با صفر، حذف قدیمی، پاک‌کردن
    val buf = DubBuffer()
    buf.push(shortArrayOf(1000, 2000, 3000)); buf.push(shortArrayOf(4000, 5000))
    check("buffer total", buf.total == 5)
    val out = FloatArray(4)
    check("buffer read count", buf.readInto(out, 1f) == 4)
    check("buffer FIFO order", near(out[0], 1000 / 32768f) && near(out[3], 4000 / 32768f))
    val out2 = FloatArray(4)
    check("buffer underrun partial (no hold, zero-fill)",
        buf.readInto(out2, 1f) == 1 && out2[1] == 0f && out2[3] == 0f)
    buf.push(shortArrayOf(1, 2, 3, 4, 5, 6)); buf.dropSamples(4)
    val out3 = FloatArray(2); buf.readInto(out3, 1f)
    check("buffer drop oldest", near(out3[0], 5 / 32768f))
    buf.clear(); check("buffer clear", buf.total == 0)

    // شبیه‌سازی میکسر: جملهٔ کوتاه بعد از سکوت نباید نگه داشته شود (رگرسیون ۲٫۳٫۲)
    val sim = DubBuffer(); sim.push(ShortArray(1000) { 8000 })
    val block = FloatArray(2048)
    val got = sim.readInto(block, 1.5f)
    check("short sentence plays immediately, rest silence", got == 1000 && block[1500] == 0f)

    // تجمیع زیرنویس SRT (عین ۲٫۲٫۰)
    check("caption merge close", DubCore.shouldMergeCaption(1000, 0, 20, 2000))
    check("caption no merge far", !DubCore.shouldMergeCaption(1000, 0, 20, 3000))
    check("caption no merge long span", !DubCore.shouldMergeCaption(6900, 0, 20, 7100))
    check("caption no merge long text", !DubCore.shouldMergeCaption(1000, 0, 100, 1500))

    println("ALL $passed TESTS PASSED")
}
