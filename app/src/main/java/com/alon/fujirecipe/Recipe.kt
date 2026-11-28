package com.alon.fujirecipe

import org.json.JSONObject

/** All film simulations of the X-S20, in menu order. */
val FILM_SIMS = listOf(
    "PROVIA/STANDARD", "Velvia/VIVID", "ASTIA/SOFT", "CLASSIC CHROME", "REALA ACE",
    "PRO Neg. Hi", "PRO Neg. Std", "CLASSIC Neg.", "NOSTALGIC Neg.", "ETERNA/CINEMA",
    "ETERNA BLEACH BYPASS", "ACROS", "ACROS+Ye", "ACROS+R", "ACROS+G",
    "MONOCHROME", "MONOCHROME+Ye", "MONOCHROME+R", "MONOCHROME+G", "SEPIA"
)
val GRAIN_ROUGH = listOf("OFF", "WEAK", "STRONG")
val GRAIN_SIZE = listOf("SMALL", "LARGE")
val OFF_WEAK_STRONG = listOf("OFF", "WEAK", "STRONG")
val WB_MODES = listOf(
    "AUTO", "WHITE PRIORITY", "AMBIENCE PRIORITY", "DAYLIGHT", "SHADE", "FLUORESCENT 1",
    "FLUORESCENT 2", "FLUORESCENT 3", "INCANDESCENT", "COLOR TEMPERATURE"
)
val DR_MODES = listOf("AUTO", "DR100", "DR200", "DR400")
val D_RANGE_PRIORITY = listOf("OFF", "WEAK", "STRONG", "AUTO")
val IMAGE_QUALITY = listOf("FINE", "FINE+RAW", "NORMAL", "NORMAL+RAW", "RAW")
val SLOTS = listOf("C1", "C2", "C3", "C4")

fun String.isMono() = startsWith("ACROS") || startsWith("MONOCHROME") || this == "SEPIA"

/**
 * One recipe, with every field that lives in MENU > IMAGE QUALITY SETTING of the X-S20,
 * plus the exposure settings that are saved into a custom slot together with it.
 */
data class Recipe(
    var name: String = "מתכון חדש",
    var slot: String = "",                 // "" or C1..C4
    var imageQuality: String = "FINE+RAW",
    var filmSim: String = "CLASSIC CHROME",
    var monoWarmCool: Int = 0,             // -18..+18 (ACROS / MONOCHROME only)
    var monoGreenMagenta: Int = 0,         // -18..+18
    var grainRough: String = "WEAK",
    var grainSize: String = "SMALL",
    var colorChrome: String = "WEAK",
    var colorChromeBlue: String = "OFF",
    var wbMode: String = "AUTO",
    var wbKelvin: Int = 5500,              // only when wbMode == COLOR TEMPERATURE
    var wbShiftR: Int = 0,                 // -9..+9
    var wbShiftB: Int = 0,                 // -9..+9
    var dynamicRange: String = "DR200",
    var dRangePriority: String = "OFF",
    var highlight: Float = 0f,             // -2..+4 in 0.5 steps
    var shadow: Float = 0f,                // -2..+4
    var color: Int = 0,                    // -4..+4
    var sharpness: Int = 0,                // -4..+4
    var highIsoNr: Int = -4,               // -4..+4
    var clarity: Int = 0,                  // -5..+5
    var isoMin: Int = 320,
    var isoMax: Int = 6400,
    var exposureComp: String = "0",        // e.g. "+1/3"
    var notes: String = "",
    var createdAt: Long = System.currentTimeMillis(),
    var id: String = java.util.UUID.randomUUID().toString()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("slot", slot); put("imageQuality", imageQuality)
        put("filmSim", filmSim); put("monoWarmCool", monoWarmCool); put("monoGreenMagenta", monoGreenMagenta)
        put("grainRough", grainRough); put("grainSize", grainSize); put("colorChrome", colorChrome)
        put("colorChromeBlue", colorChromeBlue); put("wbMode", wbMode); put("wbKelvin", wbKelvin)
        put("wbShiftR", wbShiftR); put("wbShiftB", wbShiftB); put("dynamicRange", dynamicRange)
        put("dRangePriority", dRangePriority); put("highlight", highlight.toDouble()); put("shadow", shadow.toDouble())
        put("color", color); put("sharpness", sharpness); put("highIsoNr", highIsoNr); put("clarity", clarity)
        put("isoMin", isoMin); put("isoMax", isoMax); put("exposureComp", exposureComp); put("notes", notes)
        put("createdAt", createdAt)
    }

    /** The recipe as a checklist in exact X-S20 menu order. */
    fun toSteps(): List<Pair<String, String>> {
        val s = mutableListOf<Pair<String, String>>()
        s += "IMAGE SIZE" to "L 3:2"
        s += "IMAGE QUALITY" to imageQuality
        if (imageQuality.contains("RAW")) s += "RAW RECORDING" to "LOSSLESS COMPRESSED"
        s += "SELECT JPEG/HEIF" to "JPEG"
        s += "FILM SIMULATION" to filmSim
        if (filmSim.isMono() && filmSim != "SEPIA")
            s += "MONOCHROMATIC COLOR" to "WC ${fmt(monoWarmCool)}  /  MG ${fmt(monoGreenMagenta)}"
        s += "GRAIN EFFECT" to (if (grainRough == "OFF") "OFF" else "$grainRough / $grainSize")
        s += "COLOR CHROME EFFECT" to colorChrome
        s += "COLOR CHROME FX BLUE" to colorChromeBlue
        val wb = if (wbMode == "COLOR TEMPERATURE") "${wbKelvin}K" else wbMode
        s += "WHITE BALANCE" to "$wb   ·   R ${fmt(wbShiftR)}  B ${fmt(wbShiftB)}"
        s += "DYNAMIC RANGE" to dynamicRange
        s += "D RANGE PRIORITY" to dRangePriority
        s += "TONE CURVE" to "H ${fmtF(highlight)}  /  S ${fmtF(shadow)}"
        s += "COLOR" to (if (filmSim.isMono()) "— (לא פעיל במונוכרום)" else fmt(color))
        s += "SHARPNESS" to fmt(sharpness)
        s += "HIGH ISO NR" to fmt(highIsoNr)
        s += "CLARITY" to fmt(clarity)
        s += "LONG EXPOSURE NR" to "OFF"
        s += "LENS MODULATION OPT." to "ON"
        s += "COLOR SPACE" to "sRGB"
        s += "ISO (AUTO)" to "$isoMin – $isoMax"
        s += "EXPOSURE COMP." to exposureComp
        return s
    }

    fun toShareText(): String {
        val sb = StringBuilder("$name  (FUJIFILM X-S20)\n")
        if (slot.isNotEmpty()) sb.append("סלוט: $slot\n")
        sb.append("\n")
        toSteps().forEach { (k, v) -> sb.append("$k: $v\n") }
        if (notes.isNotBlank()) sb.append("\nהערות: $notes\n")
        return sb.toString()
    }

    companion object {
        fun fmt(v: Int) = if (v > 0) "+$v" else "$v"
        fun fmtF(v: Float): String {
            val s = if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
            return if (v > 0) "+$s" else s
        }

        fun fromJson(o: JSONObject) = Recipe(
            id = o.optString("id", java.util.UUID.randomUUID().toString()),
            name = o.optString("name", "מתכון"),
            slot = o.optString("slot", ""),
            imageQuality = o.optString("imageQuality", "FINE+RAW"),
            filmSim = o.optString("filmSim", "PROVIA/STANDARD"),
            monoWarmCool = o.optInt("monoWarmCool", 0),
            monoGreenMagenta = o.optInt("monoGreenMagenta", 0),
            grainRough = o.optString("grainRough", "OFF"),
            grainSize = o.optString("grainSize", "SMALL"),
            colorChrome = o.optString("colorChrome", "OFF"),
            colorChromeBlue = o.optString("colorChromeBlue", "OFF"),
            wbMode = o.optString("wbMode", "AUTO"),
            wbKelvin = o.optInt("wbKelvin", 5500),
            wbShiftR = o.optInt("wbShiftR", 0),
            wbShiftB = o.optInt("wbShiftB", 0),
            dynamicRange = o.optString("dynamicRange", "AUTO"),
            dRangePriority = o.optString("dRangePriority", "OFF"),
            highlight = o.optDouble("highlight", 0.0).toFloat(),
            shadow = o.optDouble("shadow", 0.0).toFloat(),
            color = o.optInt("color", 0),
            sharpness = o.optInt("sharpness", 0),
            highIsoNr = o.optInt("highIsoNr", 0),
            clarity = o.optInt("clarity", 0),
            isoMin = o.optInt("isoMin", 160),
            isoMax = o.optInt("isoMax", 6400),
            exposureComp = o.optString("exposureComp", "0"),
            notes = o.optString("notes", ""),
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
    }
}
