package com.alon.fujirecipe

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---- palette: dark "film lab" look ----
private val Ink = Color(0xFF121212)
private val Panel = Color(0xFF1C1C1C)
private val Line = Color(0xFF2C2C2C)
private val Paper = Color(0xFFE8E2D3)
private val Dim = Color(0xFF9A948A)
private val Gold = Color(0xFFC9A04D)
private val Rust = Color(0xFFB85C38)

sealed class Screen {
    object Home : Screen()
    data class Edit(val recipe: Recipe, val bitmap: Bitmap?) : Screen()
    data class Walk(val recipe: Recipe) : Screen()
    object Settings : Screen()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sharedUri: Uri? = if (intent?.action == Intent.ACTION_SEND) intent.getParcelableExtra(Intent.EXTRA_STREAM) else null
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(
                    colorScheme = darkColorScheme(
                        background = Ink, surface = Panel, primary = Gold, onPrimary = Ink,
                        onBackground = Paper, onSurface = Paper, secondary = Rust, outline = Line
                    )
                ) { App(sharedUri) }
            }
        }
    }
}

@Composable
fun App(sharedUri: Uri?) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val recipes = remember { mutableStateListOf<Recipe>().also { it.addAll(store.load()) } }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var busy by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun analyze(uri: Uri) {
        scope.launch {
            busy = "קורא את התמונה…"
            try {
                val bmp = withContext(Dispatchers.IO) {
                    val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                    ImageDecoder.decodeBitmap(src) { d, info, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = false
                        val m = maxOf(info.size.width, info.size.height)
                        if (m > 1600) { val s = 1600f / m; d.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt()) }
                    }
                }
                val recipe = withContext(Dispatchers.IO) {
                    val f = Analyzer.measure(bmp)
                    val local = Analyzer.recipeFor(f)
                    if (store.useAi && store.apiKey.isNotBlank()) {
                        withContext(Dispatchers.Main) { busy = "Claude מנתח את התמונה…" }
                        try {
                            val ai = ClaudeApi.analyze(bmp, store.apiKey, store.model)
                            ai.notes = ai.notes + "\n\nמדידה מקומית: " + Analyzer.describe(f)
                            ai
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) { Toast.makeText(ctx, "AI נכשל, משתמש בניתוח מקומי: ${e.message}", Toast.LENGTH_LONG).show() }
                            local
                        }
                    } else local
                }
                screen = Screen.Edit(recipe, bmp)
            } catch (e: Exception) {
                Toast.makeText(ctx, "שגיאה: ${e.message}", Toast.LENGTH_LONG).show()
            } finally { busy = null }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) analyze(uri) }
    LaunchedEffect(sharedUri) { if (sharedUri != null) analyze(sharedUri) }

    Box(Modifier.fillMaxSize().background(Ink)) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(recipes,
                onPick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onOpen = { screen = Screen.Edit(it, null) },
                onSettings = { screen = Screen.Settings },
                onDelete = { recipes.remove(it); store.save(recipes) })
            is Screen.Edit -> EditScreen(s.recipe, s.bitmap, recipes, store,
                onBack = { screen = Screen.Home },
                onWalk = { screen = Screen.Walk(it) })
            is Screen.Walk -> WalkScreen(s.recipe, onBack = { screen = Screen.Edit(s.recipe, null) })
            Screen.Settings -> SettingsScreen(store, onBack = { screen = Screen.Home })
        }
        busy?.let {
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Gold)
                    Spacer(Modifier.height(16.dp))
                    Text(it, color = Paper)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ HOME
@Composable
fun HomeScreen(recipes: List<Recipe>, onPick: () -> Unit, onOpen: (Recipe) -> Unit, onSettings: () -> Unit, onDelete: (Recipe) -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("מתכון פוג'י", color = Paper, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("FUJIFILM X-S20 · IMAGE QUALITY SETTING", color = Dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, null, tint = Dim) }
        }
        Button(onClick = onPick, Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(56.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
            Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(10.dp))
            Text("בחר תמונת ייחוס", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        // slot overview
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SLOTS.forEach { slot ->
                val r = recipes.firstOrNull { it.slot == slot }
                Column(Modifier.weight(1f).background(Panel, RoundedCornerShape(10.dp)).border(1.dp, if (r != null) Gold else Line, RoundedCornerShape(10.dp))
                    .clickable(enabled = r != null) { r?.let(onOpen) }.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(slot, color = if (r != null) Gold else Dim, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text(r?.name ?: "ריק", color = if (r != null) Paper else Dim, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        if (recipes.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("עדיין אין מתכונים.\nבחר תמונה שאתה אוהב, והאפליקציה תמדוד אותה ותציע הגדרות למצלמה.", color = Dim, textAlign = TextAlign.Center, lineHeight = 24.sp)
            }
        } else LazyColumn(contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(recipes.sortedByDescending { it.createdAt }, key = { it.id }) { r ->
                Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).clickable { onOpen(r) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, color = Paper, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("${r.filmSim} · WB R${Recipe.fmt(r.wbShiftR)} B${Recipe.fmt(r.wbShiftB)} · H${Recipe.fmtF(r.highlight)} S${Recipe.fmtF(r.shadow)}", color = Dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                    if (r.slot.isNotEmpty()) Text(r.slot, color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.background(Gold, CircleShape).padding(8.dp, 4.dp))
                    IconButton(onClick = { onDelete(r) }) { Icon(Icons.Default.DeleteOutline, null, tint = Dim) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ EDIT
@Composable
fun EditScreen(initial: Recipe, bitmap: Bitmap?, recipes: MutableList<Recipe>, store: Store, onBack: () -> Unit, onWalk: (Recipe) -> Unit) {
    val ctx = LocalContext.current
    var r by remember { mutableStateOf(initial.copy()) }
    var saved by remember { mutableStateOf(recipes.any { it.id == initial.id }) }
    fun update(f: Recipe.() -> Unit) { r = r.copy().apply(f); saved = false }
    fun save() {
        val idx = recipes.indexOfFirst { it.id == r.id }
        if (idx >= 0) recipes[idx] = r else recipes.add(r)
        if (r.slot.isNotEmpty()) store.assignSlot(recipes, r, r.slot) else store.save(recipes)
        saved = true; Toast.makeText(ctx, "נשמר", Toast.LENGTH_SHORT).show()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(if (saved) "מתכון" else "מתכון (לא נשמר)", onBack) {
            IconButton(onClick = {
                val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, r.toShareText()) }
                ctx.startActivity(Intent.createChooser(i, "שתף מתכון"))
            }) { Icon(Icons.Default.Share, null, tint = Dim) }
            IconButton(onClick = { save() }) { Icon(Icons.Default.Save, null, tint = Gold) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth().height(220.dp).background(Panel, RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(r.name, { v -> update { name = v } }, Modifier.fillMaxWidth(), label = { Text("שם המתכון") }, singleLine = true, colors = fieldColors())
            Spacer(Modifier.height(12.dp))
            Text("סלוט במצלמה", color = Dim, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SLOTS.forEach { s ->
                    FilterChip(selected = r.slot == s, onClick = { update { slot = if (slot == s) "" else s } }, label = { Text(s, fontFamily = FontFamily.Monospace) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Gold, selectedLabelColor = Ink, labelColor = Paper))
                }
            }
            if (r.notes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(r.notes, color = Dim, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp)).padding(12.dp))
            }
            Spacer(Modifier.height(16.dp))
            SectionTitle("IMAGE QUALITY SETTING")
            ChoiceRow("IMAGE QUALITY", r.imageQuality, IMAGE_QUALITY) { v -> update { imageQuality = v } }
            ChoiceRow("FILM SIMULATION", r.filmSim, FILM_SIMS) { v -> update { filmSim = v } }
            if (r.filmSim.isMono() && r.filmSim != "SEPIA") {
                StepRow("MONO COLOR  WC", r.monoWarmCool, -18, 18, 1) { v -> update { monoWarmCool = v } }
                StepRow("MONO COLOR  MG", r.monoGreenMagenta, -18, 18, 1) { v -> update { monoGreenMagenta = v } }
            }
            ChoiceRow("GRAIN ROUGHNESS", r.grainRough, GRAIN_ROUGH) { v -> update { grainRough = v } }
            if (r.grainRough != "OFF") ChoiceRow("GRAIN SIZE", r.grainSize, GRAIN_SIZE) { v -> update { grainSize = v } }
            ChoiceRow("COLOR CHROME EFFECT", r.colorChrome, OFF_WEAK_STRONG) { v -> update { colorChrome = v } }
            ChoiceRow("COLOR CHROME FX BLUE", r.colorChromeBlue, OFF_WEAK_STRONG) { v -> update { colorChromeBlue = v } }
            ChoiceRow("WHITE BALANCE", r.wbMode, WB_MODES) { v -> update { wbMode = v } }
            if (r.wbMode == "COLOR TEMPERATURE") StepRow("KELVIN", r.wbKelvin, 2500, 10000, 100) { v -> update { wbKelvin = v } }
            StepRow("WB SHIFT  R", r.wbShiftR, -9, 9, 1) { v -> update { wbShiftR = v } }
            StepRow("WB SHIFT  B", r.wbShiftB, -9, 9, 1) { v -> update { wbShiftB = v } }
            ChoiceRow("DYNAMIC RANGE", r.dynamicRange, DR_MODES) { v -> update { dynamicRange = v; if (v == "DR400" && isoMin < 640) isoMin = 640 else if (v == "DR200" && isoMin < 320) isoMin = 320 } }
            ChoiceRow("D RANGE PRIORITY", r.dRangePriority, D_RANGE_PRIORITY) { v -> update { dRangePriority = v } }
            HalfStepRow("TONE  HIGHLIGHT", r.highlight) { v -> update { highlight = v } }
            HalfStepRow("TONE  SHADOW", r.shadow) { v -> update { shadow = v } }
            if (!r.filmSim.isMono()) StepRow("COLOR", r.color, -4, 4, 1) { v -> update { color = v } }
            StepRow("SHARPNESS", r.sharpness, -4, 4, 1) { v -> update { sharpness = v } }
            StepRow("HIGH ISO NR", r.highIsoNr, -4, 4, 1) { v -> update { highIsoNr = v } }
            StepRow("CLARITY", r.clarity, -5, 5, 1) { v -> update { clarity = v } }
            Spacer(Modifier.height(16.dp))
            SectionTitle("חשיפה (נשמר יחד בסלוט)")
            ChoiceRow("ISO MIN", r.isoMin.toString(), listOf("160", "320", "640", "800", "1600")) { v -> update { isoMin = v.toInt() } }
            ChoiceRow("ISO MAX", r.isoMax.toString(), listOf("1600", "3200", "6400", "12800")) { v -> update { isoMax = v.toInt() } }
            ChoiceRow("EXPOSURE COMP.", r.exposureComp, listOf("-1", "-2/3", "-1/3", "0", "+1/3", "+2/3", "+1", "+1 1/3")) { v -> update { exposureComp = v } }
            Spacer(Modifier.height(24.dp))
        }
        Row(Modifier.fillMaxWidth().padding(20.dp, 10.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { save() }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(12.dp)) { Text("שמור", color = Paper) }
            Button(onClick = { save(); onWalk(r) }, Modifier.weight(2f).height(52.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
                Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("העבר למצלמה", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ------------------------------------------------------------------ WALKTHROUGH
@Composable
fun WalkScreen(r: Recipe, onBack: () -> Unit) {
    val steps = remember(r) { r.toSteps() }
    var i by remember { mutableIntStateOf(-1) } // -1 = intro
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(if (r.slot.isNotEmpty()) "טעינה ל-${r.slot}" else "טעינה למצלמה", onBack) {}
        if (i < 0) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text("לפני שמתחילים", color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(
                    "פוג'יפילם לא פתחה לאפליקציות חיצוניות דרך לכתוב הגדרות לסלוטים C1–C4 דרך Bluetooth או Wi-Fi. גם האפליקציה הרשמית XApp לא יודעת לעשות את זה, וגם Fuji Recipe ו-FujiStyle רק מציגות את המתכון על המסך. " +
                    "לכן האפליקציה מעבירה אותך סעיף-סעיף, בדיוק בסדר של תפריט IMAGE QUALITY SETTING במצלמה, ואתה מקיש את הערכים.\n\n" +
                    "אפשרות נוספת לגיבוי: בתוכנת X Acquire למחשב (USB) אפשר לשמור ולטעון את כל הגדרות המצלמה, כולל C1–C4, כקובץ.",
                    color = Paper, lineHeight = 24.sp)
                Spacer(Modifier.height(20.dp))
                Text("במצלמה:", color = Dim)
                listOf(
                    "1. סובב את חוגת המצב ל-${r.slot.ifEmpty { "C1–C4" }}.",
                    "2. לחץ MENU/OK ועבור ללשונית IMAGE QUALITY SETTING (האייקון הראשון).",
                    "3. עבור כאן סעיף-סעיף עם כפתור 'הבא' וקבע כל ערך.",
                    "4. בסוף: EDIT/SAVE CUSTOM SETTING → ${r.slot.ifEmpty { "הסלוט" }} → SAVE CURRENT SETTINGS, ושנה שם ל-\"${r.name}\".",
                    "5. ודא ש-AUTO UPDATE CUSTOM SETTING על DISABLE, כדי ששינוי מקרי לא ידרוס את המתכון."
                ).forEach { Text(it, color = Paper, lineHeight = 26.sp) }
            }
        } else {
            val (k, v) = steps[i]
            Column(Modifier.weight(1f).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("${i + 1} / ${steps.size}", color = Dim, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(24.dp))
                Text(k, color = Gold, fontSize = 18.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Text(v, color = Paper, fontSize = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 44.sp)
                Spacer(Modifier.height(16.dp))
                Text(hintFor(k), color = Dim, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 20.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(20.dp, 10.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { if (i >= 0) i-- }, Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(12.dp), enabled = i >= 0) { Text("הקודם", color = Paper) }
            Button(onClick = { if (i < steps.size - 1) i++ else { Toast.makeText(ctx, "סיימת! עכשיו EDIT/SAVE CUSTOM SETTING במצלמה", Toast.LENGTH_LONG).show(); onBack() } },
                Modifier.weight(2f).height(52.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
                Text(if (i < 0) "התחל" else if (i < steps.size - 1) "הבא" else "סיום", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

fun hintFor(k: String) = when (k) {
    "IMAGE QUALITY" -> "FINE+RAW שומר גם RAW, כדי שתוכל להמיר במצלמה למתכון אחר אחר כך."
    "SELECT JPEG/HEIF" -> "ב-HEIF סעיף CLARITY מנוטרל, לכן JPEG."
    "MONOCHROMATIC COLOR" -> "WC = חם/קר (שמאל-ימין), MG = ירוק/מג'נטה (למעלה-למטה)."
    "WHITE BALANCE" -> "בחר את המצב, לחץ MENU/OK ואז הזז את הנקודה בצירי R (אדום) ו-B (כחול)."
    "DYNAMIC RANGE" -> "DR200 דורש ISO 320 ומעלה, DR400 דורש ISO 640 ומעלה."
    "D RANGE PRIORITY" -> "חייב להיות OFF, אחרת המצלמה דורסת את TONE CURVE ואת DYNAMIC RANGE."
    "TONE CURVE" -> "H = היילייטים, S = צללים. ערך שלילי מרכך, חיובי מקשיח."
    "CLARITY" -> "ערך שונה מ-0 מאריך את זמן השמירה של כל תמונה."
    "ISO (AUTO)" -> "SHOOTING SETTING → ISO AUTO SETTING. MIN SHUTTER מומלץ 1/125."
    "EXPOSURE COMP." -> "חוגת פיצוי החשיפה, או הגלגלת האחורית."
    else -> ""
}

// ------------------------------------------------------------------ SETTINGS
@Composable
fun SettingsScreen(store: Store, onBack: () -> Unit) {
    var useAi by remember { mutableStateOf(store.useAi) }
    var key by remember { mutableStateOf(store.apiKey) }
    var model by remember { mutableStateOf(store.model) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("הגדרות", onBack) {}
        Column(Modifier.padding(20.dp)) {
            Text("מנוע הניתוח", color = Gold, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("ללא מפתח: האפליקציה מודדת את התמונה בעצמה (רוויון, קונטרסט, חום, גרעין, חדות) ובוחרת את הסימולציה הקרובה ביותר. עובד גם בלי אינטרנט.\n\nעם מפתח Claude API: התמונה נשלחת ל-Claude, שמזהה את הלוק בצורה הרבה יותר מדויקת ומוסיף הסבר.", color = Dim, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(useAi, { useAi = it; store.useAi = it }, colors = SwitchDefaults.colors(checkedThumbColor = Ink, checkedTrackColor = Gold))
                Spacer(Modifier.width(12.dp)); Text("השתמש ב-Claude לניתוח", color = Paper)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(key, { key = it; store.apiKey = it }, Modifier.fillMaxWidth(), label = { Text("Anthropic API key (sk-ant-…)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), colors = fieldColors())
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(model, { model = it; store.model = it }, Modifier.fillMaxWidth(), label = { Text("מודל") }, singleLine = true, colors = fieldColors())
            Spacer(Modifier.height(24.dp))
            Text("המפתח נשמר רק בטלפון. מפתח מקבלים ב-console.anthropic.com.", color = Dim, fontSize = 12.sp)
        }
    }
}

// ------------------------------------------------------------------ widgets
@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Paper) }
        Text(title, color = Paper, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, color = Gold, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(bottom = 6.dp))
    HorizontalDivider(color = Line)
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(focusedBorderColor = Gold, unfocusedBorderColor = Line, focusedLabelColor = Gold, unfocusedLabelColor = Dim, cursorColor = Gold, focusedTextColor = Paper, unfocusedTextColor = Paper)

@Composable
fun RowShell(label: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        content()
    }
    HorizontalDivider(color = Line)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceRow(label: String, value: String, options: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    RowShell(label) {
        Box {
            Row(Modifier.clickable { open = true }.padding(8.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, color = Paper, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Default.ArrowDropDown, null, tint = Dim)
            }
            DropdownMenu(open, { open = false }, Modifier.background(Panel)) {
                options.forEach { o -> DropdownMenuItem(text = { Text(o, color = if (o == value) Gold else Paper) }, onClick = { onChange(o); open = false }) }
            }
        }
    }
}

@Composable
fun StepRow(label: String, value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    RowShell(label) {
        IconButton(onClick = { onChange((value - step).coerceAtLeast(min)) }) { Icon(Icons.Default.Remove, null, tint = Dim) }
        Text(Recipe.fmt(value), color = Paper, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
        IconButton(onClick = { onChange((value + step).coerceAtMost(max)) }) { Icon(Icons.Default.Add, null, tint = Dim) }
    }
}

@Composable
fun HalfStepRow(label: String, value: Float, onChange: (Float) -> Unit) {
    RowShell(label) {
        IconButton(onClick = { onChange((value - 0.5f).coerceAtLeast(-2f)) }) { Icon(Icons.Default.Remove, null, tint = Dim) }
        Text(Recipe.fmtF(value), color = Paper, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
        IconButton(onClick = { onChange((value + 0.5f).coerceAtMost(4f)) }) { Icon(Icons.Default.Add, null, tint = Dim) }
    }
}
