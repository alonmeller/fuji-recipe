package com.alon.fujirecipe

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Measured properties of a reference photo. */
data class Features(
    val meanLum: Float,          // 0..255
    val p2: Float, val p50: Float, val p98: Float,
    val contrast: Float,         // std of luminance, 0..~80
    val clipHi: Float,           // fraction of pixels >= 250
    val clipLo: Float,           // fraction of pixels <= 6
    val saturation: Float,       // mean HSV S of mid-tone pixels, 0..1
    val warmth: Float,           // mean (R-B)/255 of all pixels
    val warmthNeutral: Float,    // mean (R-B)/255 of low-saturation pixels
    val warmthShadows: Float,
    val warmthHighlights: Float,
    val greenTint: Float,        // (G - (R+B)/2)/255 of neutral pixels
    val blueSat: Float,          // mean S of blue-hued pixels
    val skinFrac: Float,         // fraction of skin-toned pixels
    val edge: Float,             // mean |laplacian|
    val noise: Float,            // residual std in flat areas
    val localContrast: Float     // mean |pixel - 5x5 mean|
) {
    val isMono get() = saturation < 0.045f
}

object Analyzer {

    fun measure(src: Bitmap): Features {
        val scale = 480f / max(src.width, src.height)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(8), (src.height * scale).toInt().coerceAtLeast(8), true) else src
        val w = bmp.width; val h = bmp.height; val n = w * h
        val px = IntArray(n); bmp.getPixels(px, 0, w, 0, 0, w, h)
        val lum = FloatArray(n)
        val hist = IntArray(256)
        var sumLum = 0.0; var clipHi = 0; var clipLo = 0
        var satSum = 0.0; var satCnt = 0
        var warmSum = 0.0; var warmNSum = 0.0; var warmNCnt = 0; var greenNSum = 0.0
        var warmShSum = 0.0; var warmShCnt = 0; var warmHiSum = 0.0; var warmHiCnt = 0
        var blueSatSum = 0.0; var blueCnt = 0; var skin = 0
        val hsv = FloatArray(3)
        for (i in 0 until n) {
            val c = px[i]
            val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            val l = 0.299f * r + 0.587f * g + 0.114f * b
            lum[i] = l; sumLum += l; hist[l.toInt().coerceIn(0, 255)]++
            if (l >= 250f) clipHi++; if (l <= 6f) clipLo++
            val warm = (r - b) / 255f
            warmSum += warm
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val s = hsv[1]; val hue = hsv[0]
            if (l in 40f..215f) { satSum += s; satCnt++ }
            if (s < 0.12f && l in 30f..235f) { warmNSum += warm; greenNSum += (g - (r + b) / 2f) / 255f; warmNCnt++ }
            if (l < 80f) { warmShSum += warm; warmShCnt++ }
            if (l > 170f) { warmHiSum += warm; warmHiCnt++ }
            if (hue in 190f..260f && l in 30f..230f) { blueSatSum += s; blueCnt++ }
            if (hue in 8f..40f && s in 0.15f..0.65f && l in 60f..230f) skin++
        }
        fun pct(p: Float): Float { var acc = 0; val target = (n * p).toInt(); for (i in 0..255) { acc += hist[i]; if (acc >= target) return i.toFloat() }; return 255f }
        val mean = (sumLum / n).toFloat()
        var varSum = 0.0; for (i in 0 until n) { val d = lum[i] - mean; varSum += d * d }
        val std = sqrt(varSum / n).toFloat()

        // edge energy (laplacian), noise (residual in flat 3x3 areas), local contrast (vs 5x5 mean)
        var edgeSum = 0.0; var edgeCnt = 0; var noiseSum = 0.0; var noiseCnt = 0; var lcSum = 0.0; var lcCnt = 0
        for (y in 2 until h - 2 step 2) for (x in 2 until w - 2 step 2) {
            val i = y * w + x
            val lap = 4 * lum[i] - lum[i - 1] - lum[i + 1] - lum[i - w] - lum[i + w]
            edgeSum += abs(lap); edgeCnt++
            var m = 0f; for (dy in -2..2) for (dx in -2..2) m += lum[i + dy * w + dx]; m /= 25f
            lcSum += abs(lum[i] - m); lcCnt++
            // flat area: low 3x3 range
            var mn = 255f; var mx = 0f
            for (dy in -1..1) for (dx in -1..1) { val v = lum[i + dy * w + dx]; if (v < mn) mn = v; if (v > mx) mx = v }
            if (mx - mn < 12f) { var m3 = 0f; for (dy in -1..1) for (dx in -1..1) m3 += lum[i + dy * w + dx]; m3 /= 9f; noiseSum += (lum[i] - m3) * (lum[i] - m3); noiseCnt++ }
        }
        return Features(
            meanLum = mean, p2 = pct(0.02f), p50 = pct(0.5f), p98 = pct(0.98f),
            contrast = std,
            clipHi = clipHi.toFloat() / n, clipLo = clipLo.toFloat() / n,
            saturation = if (satCnt > 0) (satSum / satCnt).toFloat() else 0f,
            warmth = (warmSum / n).toFloat(),
            warmthNeutral = if (warmNCnt > 0) (warmNSum / warmNCnt).toFloat() else (warmSum / n).toFloat(),
            warmthShadows = if (warmShCnt > 0) (warmShSum / warmShCnt).toFloat() else 0f,
            warmthHighlights = if (warmHiCnt > 0) (warmHiSum / warmHiCnt).toFloat() else 0f,
            greenTint = if (warmNCnt > 0) (greenNSum / warmNCnt).toFloat() else 0f,
            blueSat = if (blueCnt > n / 50) (blueSatSum / blueCnt).toFloat() else 0f,
            skinFrac = skin.toFloat() / n,
            edge = if (edgeCnt > 0) (edgeSum / edgeCnt).toFloat() else 0f,
            noise = if (noiseCnt > 0) sqrt(noiseSum / noiseCnt).toFloat() else 0f,
            localContrast = if (lcCnt > 0) (lcSum / lcCnt).toFloat() else 0f
        )
    }

    /** Film-simulation "fingerprints": saturation, contrast(std/60), warmth, shadow-vs-highlight warmth difference. */
    private class Profile(val name: String, val sat: Float, val con: Float, val warm: Float, val split: Float)
    private val profiles = listOf(
        Profile("PROVIA/STANDARD", 0.36f, 0.85f, 0.00f, 0.00f),
        Profile("Velvia/VIVID", 0.52f, 1.05f, 0.00f, 0.00f),
        Profile("ASTIA/SOFT", 0.33f, 0.70f, 0.03f, 0.00f),
        Profile("CLASSIC CHROME", 0.24f, 0.88f, -0.03f, -0.03f),
        Profile("REALA ACE", 0.38f, 0.92f, 0.00f, 0.00f),
        Profile("PRO Neg. Hi", 0.30f, 0.85f, 0.03f, 0.00f),
        Profile("PRO Neg. Std", 0.27f, 0.65f, 0.03f, 0.00f),
        Profile("CLASSIC Neg.", 0.30f, 0.95f, 0.06f, 0.08f),
        Profile("NOSTALGIC Neg.", 0.32f, 0.78f, 0.12f, 0.04f),
        Profile("ETERNA/CINEMA", 0.21f, 0.55f, 0.00f, 0.00f),
        Profile("ETERNA BLEACH BYPASS", 0.12f, 1.05f, 0.00f, 0.00f)
    )

    fun recipeFor(f: Features, name: String = "מתכון מהתמונה"): Recipe {
        val r = Recipe(name = name)
        val con = f.contrast / 60f
        val split = f.warmthHighlights - f.warmthShadows

        if (f.isMono) {
            r.filmSim = if (f.skinFrac > 0.08f) "ACROS+G" else "ACROS"
            r.monoWarmCool = (f.warmthNeutral * 400f).roundToInt().coerceIn(-18, 18)
            r.monoGreenMagenta = (-f.greenTint * 400f).roundToInt().coerceIn(-18, 18)
            r.colorChrome = "OFF"; r.colorChromeBlue = "OFF"
        } else {
            var best = profiles[0]; var bestD = Float.MAX_VALUE
            for (p in profiles) {
                val d = sq((f.saturation - p.sat) * 4f) + sq((con - p.con) * 1.2f) + sq((f.warmth - p.warm) * 6f) + sq((split - p.split) * 5f)
                if (d < bestD) { bestD = d; best = p }
            }
            r.filmSim = best.name
            // residual saturation relative to the chosen simulation
            r.color = ((f.saturation - best.sat) * 14f).roundToInt().coerceIn(-4, 4)
            r.colorChrome = when { f.saturation > 0.42f -> "STRONG"; f.saturation > 0.22f -> "WEAK"; else -> "OFF" }
            r.colorChromeBlue = if (f.blueSat > 0.45f) "WEAK" else "OFF"
            // white balance shift from residual tint in neutral areas
            val warmUnits = f.warmthNeutral * 60f
            r.wbShiftR = (warmUnits * 0.5f).roundToInt().coerceIn(-5, 5)
            r.wbShiftB = (-warmUnits * 0.5f).roundToInt().coerceIn(-5, 5)
        }

        // tone curve
        r.highlight = when {
            f.clipHi > 0.03f -> 1f
            f.p98 < 225f -> -2f
            f.p98 < 240f -> -1f
            else -> if (con > 1.0f) 0.5f else 0f
        }
        r.shadow = when {
            f.clipLo > 0.04f || f.p2 < 4f -> if (con > 1.0f) 2f else 1f
            f.p2 > 28f -> -2f
            f.p2 > 16f -> -1f
            else -> if (con > 1.1f) 1f else 0f
        }
        if (con < 0.6f) { r.highlight = min(r.highlight, -1f); r.shadow = min(r.shadow, -1f) }
        if (con > 1.25f) { r.highlight = max(r.highlight, 1f); r.shadow = max(r.shadow, 1f) }
        r.highlight = r.highlight.coerceIn(-2f, 4f); r.shadow = r.shadow.coerceIn(-2f, 4f)

        // detail
        r.sharpness = when { f.edge < 6f -> -3; f.edge < 9f -> -2; f.edge < 12f -> -1; f.edge < 17f -> 0; f.edge < 22f -> 1; else -> 2 }
        r.clarity = when { f.localContrast < 4f -> -3; f.localContrast < 6f -> -2; f.localContrast < 8f -> -1; f.localContrast < 12f -> 0; f.localContrast < 15f -> 2; else -> 3 }
        when {
            f.noise < 1.2f -> { r.grainRough = "OFF"; r.highIsoNr = 0 }
            f.noise < 2.4f -> { r.grainRough = "WEAK"; r.grainSize = "SMALL"; r.highIsoNr = -2 }
            f.noise < 3.6f -> { r.grainRough = "WEAK"; r.grainSize = "LARGE"; r.highIsoNr = -4 }
            else -> { r.grainRough = "STRONG"; r.grainSize = "LARGE"; r.highIsoNr = -4 }
        }

        // dynamic range & exposure
        r.dynamicRange = if (f.p98 < 232f && f.meanLum > 120f) "DR400" else "DR200"
        r.isoMin = if (r.dynamicRange == "DR400") 640 else 320
        r.exposureComp = when {
            f.meanLum > 160f -> "+2/3"; f.meanLum > 138f -> "+1/3"
            f.meanLum < 85f -> "-2/3"; f.meanLum < 105f -> "-1/3"; else -> "0"
        }
        r.notes = describe(f)
        return r
    }

    fun describe(f: Features): String {
        val sb = StringBuilder()
        sb.append(if (f.isMono) "תמונה מונוכרומטית. " else when {
            f.saturation > 0.42f -> "צבעים רוויים. "; f.saturation > 0.24f -> "רוויון בינוני. "; else -> "צבעים מעומעמים. " })
        sb.append(when { f.contrast > 70f -> "קונטרסט גבוה. "; f.contrast > 48f -> "קונטרסט בינוני. "; else -> "קונטרסט נמוך, מראה רך. " })
        sb.append(when { f.warmthNeutral > 0.05f -> "נטייה חמה. "; f.warmthNeutral < -0.05f -> "נטייה קרה. "; else -> "איזון לבן ניטרלי. " })
        if (f.p2 > 16f) sb.append("צללים פתוחים. ")
        if (f.clipHi > 0.03f) sb.append("היילייטים שרופים. ") else if (f.p98 < 228f) sb.append("היילייטים רכים. ")
        if (f.noise > 2.4f) sb.append("גרעין ניכר. ")
        if (f.skinFrac > 0.08f) sb.append("פורטרט. ")
        sb.append(String.format("(בהירות %.0f, רוויון %.2f, קונטרסט %.0f, חום %.2f, רעש %.1f)", f.meanLum, f.saturation, f.contrast, f.warmthNeutral, f.noise))
        return sb.toString()
    }

    private fun sq(x: Float) = x * x
}
