package com.alon.fujirecipe

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/** Optional AI mode: sends the reference photo to Claude and asks for a recipe as JSON. */
object ClaudeApi {

    private const val PROMPT = """You are an expert on FUJIFILM X-S20 film-simulation recipes.
Look at this reference photo and produce the in-camera recipe (MENU > IMAGE QUALITY SETTING) that would make an X-S20 JPEG look as close as possible to it.
Reply with ONLY a JSON object, no prose, with exactly these keys:
filmSim (one of: PROVIA/STANDARD, Velvia/VIVID, ASTIA/SOFT, CLASSIC CHROME, REALA ACE, PRO Neg. Hi, PRO Neg. Std, CLASSIC Neg., NOSTALGIC Neg., ETERNA/CINEMA, ETERNA BLEACH BYPASS, ACROS, ACROS+Ye, ACROS+R, ACROS+G, MONOCHROME, MONOCHROME+Ye, MONOCHROME+R, MONOCHROME+G, SEPIA),
monoWarmCool (int -18..18), monoGreenMagenta (int -18..18),
grainRough (OFF|WEAK|STRONG), grainSize (SMALL|LARGE),
colorChrome (OFF|WEAK|STRONG), colorChromeBlue (OFF|WEAK|STRONG),
wbMode (AUTO|DAYLIGHT|SHADE|COLOR TEMPERATURE|...), wbKelvin (int), wbShiftR (int -9..9), wbShiftB (int -9..9),
dynamicRange (AUTO|DR100|DR200|DR400), dRangePriority (OFF|WEAK|STRONG|AUTO),
highlight (number -2..4, step 0.5), shadow (number -2..4, step 0.5),
color (int -4..4), sharpness (int -4..4), highIsoNr (int -4..4), clarity (int -5..5),
isoMin (int), isoMax (int), exposureComp (string like "+1/3"),
name (short recipe name in Hebrew), notes (2-3 sentences in Hebrew: what defines the look, which light it needs, what cannot be reproduced in-camera)."""

    fun analyze(bitmap: Bitmap, apiKey: String, model: String): Recipe {
        val scale = 1024f / max(bitmap.width, bitmap.height)
        val b = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
        val bos = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        val data = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)

        val body = JSONObject().apply {
            put("model", model)
            put("max_tokens", 1024)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray()
                    .put(JSONObject().apply {
                        put("type", "image")
                        put("source", JSONObject().apply { put("type", "base64"); put("media_type", "image/jpeg"); put("data", data) })
                    })
                    .put(JSONObject().apply { put("type", "text"); put("text", PROMPT) }))
            }))
        }
        val conn = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 30000; readTimeout = 90000
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-api-key", apiKey.trim())
            setRequestProperty("anthropic-version", "2023-06-01")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().readText()
        if (code !in 200..299) throw RuntimeException("API $code: ${text.take(300)}")
        val content = JSONObject(text).getJSONArray("content")
        var reply = ""
        for (i in 0 until content.length()) if (content.getJSONObject(i).optString("type") == "text") reply += content.getJSONObject(i).optString("text")
        val start = reply.indexOf('{'); val end = reply.lastIndexOf('}')
        if (start < 0 || end < 0) throw RuntimeException("לא התקבל JSON: ${reply.take(200)}")
        val o = JSONObject(reply.substring(start, end + 1))
        if (!o.has("imageQuality")) o.put("imageQuality", "FINE+RAW")
        val r = Recipe.fromJson(o)
        if (r.filmSim !in FILM_SIMS) r.filmSim = "PROVIA/STANDARD"
        return r
    }
}
