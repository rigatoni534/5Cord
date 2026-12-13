package com.fivecord.setup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.fivecord.App
import com.fivecord.R
import com.fivecord.stats.Stats
import com.fivecord.ui.Effects
import com.fivecord.ui.EffectName
import com.fivecord.ui.LoginActivity
import com.fivecord.ui.MainActivity
import com.fivecord.ui.TypingIndicator
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupPosition
import com.fivecord.ui.kit.ShapeIcon
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.SwitchRow
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.theme.ThemeMode
import com.fivecord.ui.theme.ThemeSettings
import kotlinx.coroutines.delay

private enum class StepId { Welcome, SignIn, Look, Glass, Effects, Notifications, Stats, Done }

private class Step(val id: StepId, val title: String, val body: String, @param:DrawableRes val icon: Int, val shape: RoundedPolygon)

/**
 * 12Cord's setup, in the style of Pastaboard's (and a Pixel's): a calm welcome over slowly
 * morphing outlined shapes, then one step per screen (a playful shape, the words on the left,
 * a few big choices) with a wavy progress line and Back / Next along the bottom. Sign in, pick a
 * look and liquid glass, chat effects, background notifications and usage stats.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
class SetupActivity : TwelveActivity() {
    private var loggedIn by mutableStateOf(false)

    private val steps = listOf(
        Step(StepId.Welcome, "Welcome", "", R.drawable.mi_forum, MaterialShapes.Cookie9Sided),
        Step(StepId.SignIn, "Sign in to Discord", "12Cord talks to Discord directly. Your token stays on this phone, " +
            "stored privately; nothing goes through anyone else's servers.", R.drawable.mi_login, MaterialShapes.Clover4Leaf),
        Step(StepId.Look, "Pick a look", "Light or dark, and colors from your wallpaper. There's lots more in Settings → Appearance.",
            R.drawable.mi_palette, MaterialShapes.Cookie6Sided),
        Step(StepId.Glass, "Try liquid glass", "Bars, cards and the tab bar can turn to glass that bends and blurs colorful shapes " +
            "behind them. Fine-tune it later in Appearance.", R.drawable.mi_auto_awesome, MaterialShapes.Flower),
        Step(StepId.Effects, "Make chats yours", "How people typing looks, and a little flair on names. Only you see these.",
            R.drawable.mi_mood, MaterialShapes.Puffy),
        Step(StepId.Notifications, "Stay in the loop", "12Cord checks for new DMs and mentions in the background about every " +
            "15 minutes, without an ongoing notification. While it's open, messages arrive instantly.", R.drawable.mi_notifications, MaterialShapes.SoftBurst),
        Step(StepId.Stats, "Your stats", "12Cord can count what you do (messages sent, time in calls, megabytes uploaded) and " +
            "show it in You → Your stats. It stays on this phone.", R.drawable.mi_insights, MaterialShapes.Clover8Leaf),
        Step(StepId.Done, "You're all set", "Swipe right in a chat to get back to your servers and DMs. Have fun!",
            R.drawable.mi_celebration, MaterialShapes.Sunny),
    )

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        loggedIn = app.loggedIn()
        return true
    }

    override fun onResume() {
        super.onResume()
        loggedIn = app.loggedIn()
    }

    private fun finishSetup() {
        markDone(this)
        if (app.loggedIn()) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        else startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    @Composable
    override fun Content() {
        var index by rememberSaveable { mutableIntStateOf(0) }
        // Signing in is skipped once you're signed in.
        fun skip(i: Int) = steps[i].id == StepId.SignIn && loggedIn
        fun next(from: Int): Int { var i = from + 1; while (i < steps.lastIndex && skip(i)) i++; return i.coerceAtMost(steps.lastIndex) }
        fun previous(from: Int): Int { var i = from - 1; while (i > 0 && skip(i)) i--; return i.coerceAtLeast(0) }
        LaunchedEffect(loggedIn, index) { if (skip(index)) index = next(index) }
        BackHandler(index > 0) { index = previous(index) }
        val motion = MaterialTheme.motionScheme
        AnimatedContent(index, transitionSpec = {
            val forward = targetState > initialState
            (slideInHorizontally(motion.defaultSpatialSpec()) { if (forward) it / 3 else -it / 3 } + fadeIn(motion.defaultEffectsSpec()))
                .togetherWith(slideOutHorizontally(motion.fastSpatialSpec()) { if (forward) -it / 4 else it / 4 } + fadeOut(motion.fastEffectsSpec()))
        }, label = "setupStep") { i ->
            if (i == 0) Welcome(onStart = { index = next(0) }, onSkip = { finishSetup() })
            else StepPage(i, onBack = { index = previous(i) }, onNext = {
                when (steps[i].id) {
                    StepId.SignIn -> startActivity(Intent(this@SetupActivity, LoginActivity::class.java).putExtra(LoginActivity.EXTRA_FROM_SETUP, true))
                    StepId.Notifications -> {
                        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            && app.prefs.notificationsEnabled()) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
                        index = next(i)
                    }
                    StepId.Done -> finishSetup()
                    else -> index = next(i)
                }
            })
        }
    }

    // ---- welcome ---------------------------------------------------------------------------------

    @Composable
    private fun Welcome(onStart: () -> Unit, onSkip: () -> Unit) {
        val haptics = LocalHapticFeedback.current
        val scheme = MaterialTheme.colorScheme
        var privacy by rememberSaveable { mutableStateOf(false) }
        val chevron by animateFloatAsState(if (privacy) 90f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "chevron")
        Box(Modifier.fillMaxSize().background(scheme.surface)) {
            Lines(Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 32.dp, vertical = 16.dp)) {
                Spacer(Modifier.weight(1f))
                Text("Welcome to\n12Cord", style = MaterialTheme.typography.displayMediumEmphasized, color = scheme.onSurface)
                Spacer(Modifier.height(32.dp))
                WelcomeRow(R.drawable.mi_forum, "A Material 3 Expressive Discord client")
                WelcomeRow(R.drawable.mi_bolt, "Light, fast, and made for your phone")
                WelcomeRow(R.drawable.mi_lock, "Privacy", onClick = { privacy = !privacy }) {
                    Sym(R.drawable.mi_keyboard_arrow_right, tint = scheme.onSurfaceVariant, modifier = Modifier.graphicsLayer { rotationZ = chevron })
                }
                AnimatedVisibility(privacy) {
                    Text("12Cord only talks to Discord. Your login token is stored privately on this phone. Usage stats never leave it. " +
                        "12Cord isn't made by Discord, and third-party clients are against Discord's terms.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 40.dp, bottom = 8.dp))
                }
                Spacer(Modifier.height(40.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onSkip) { Text("Skip") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onStart() }, shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.height(56.dp)) { Text("Get started", style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }

    @Composable
    private fun WelcomeRow(@DrawableRes icon: Int, text: String, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Sym(icon, tint = MaterialTheme.colorScheme.primary, size = 22.dp, filled = true)
            Spacer(Modifier.width(18.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
    }

    /** Thin outlined shapes behind the welcome: a big arc, and a scalloped shape that slowly turns and morphs. */
    @Composable
    private fun Lines(modifier: Modifier) {
        val scheme = MaterialTheme.colorScheme
        val shapes = remember { listOf(MaterialShapes.Cookie12Sided, MaterialShapes.Flower, MaterialShapes.Clover8Leaf, MaterialShapes.SoftBurst, MaterialShapes.Cookie9Sided) }
        var at by remember { mutableIntStateOf(0) }
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(2600)
                progress.snapTo(0f)
                progress.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 60f))
                at = (at + 1) % shapes.size
                progress.snapTo(0f)
            }
        }
        val morph = remember(at) { Morph(shapes[at], shapes[(at + 1) % shapes.size]) }
        val turn by rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "turnA")
        Canvas(modifier) {
            val w = size.width; val h = size.height
            drawCircle(scheme.outlineVariant, radius = w * 1.05f, center = Offset(w * 1.02f, h * 0.98f), style = Stroke(1.5.dp.toPx()))
            drawCircle(scheme.outlineVariant, radius = w * 0.35f, center = Offset(-w * 0.05f, h * 1.02f), style = Stroke(1.5.dp.toPx()))
            val s = w * 0.62f
            val path = morph.toPath(progress.value).asComposePath()
            path.transform(Matrix().apply { scale(s, s) })
            translate(w * 0.31f, h * 0.08f) {
                rotate(turn, Offset(s / 2, s / 2)) { drawPath(path, scheme.primary, style = Stroke(2.dp.toPx())) }
            }
        }
    }

    // ---- steps -----------------------------------------------------------------------------------

    @Composable
    private fun StepPage(i: Int, onBack: () -> Unit, onNext: () -> Unit) {
        val step = steps[i]
        val scheme = MaterialTheme.colorScheme
        Column(Modifier.fillMaxSize().background(scheme.surface).safeDrawingPadding()) {
            LinearWavyProgressIndicator(progress = { i / steps.lastIndex.toFloat() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Spacer(Modifier.height(24.dp))
                val spin by rememberInfiniteTransition(label = "icon").animateFloat(-6f, 6f,
                    infiniteRepeatable(tween(2400), androidx.compose.animation.core.RepeatMode.Reverse), label = "iconTurn")
                ShapeIcon(step.icon, step.shape, Modifier.graphicsLayer { rotationZ = spin }, size = 96.dp)
                Spacer(Modifier.height(28.dp))
                Text(step.title, style = MaterialTheme.typography.headlineLargeEmphasized)
                Spacer(Modifier.height(12.dp))
                Text(step.body, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(28.dp))
                StepContent(step.id)
                Spacer(Modifier.height(24.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Back") }
                Spacer(Modifier.weight(1f))
                Button(onClick = onNext, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(56.dp)) {
                    Text(when (step.id) { StepId.SignIn -> "Sign in"; StepId.Done -> "Start chatting"; else -> "Next" },
                        style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    @Composable
    private fun StepContent(id: StepId) {
        val scheme = MaterialTheme.colorScheme
        val s = ThemeSettings.current
        fun set(n: ThemeSettings) = ThemeSettings.save(this, n)
        when (id) {
            StepId.Look -> {
                Group(GroupPosition.First) {
                    Text("Theme", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    val modes = listOf(Triple(ThemeMode.System, "System", R.drawable.mi_brightness_auto),
                        Triple(ThemeMode.Light, "Light", R.drawable.mi_light_mode), Triple(ThemeMode.Dark, "Dark", R.drawable.mi_dark_mode))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        modes.forEachIndexed { i, (m, label, icon) ->
                            ToggleButton(checked = s.mode == m, onCheckedChange = { set(s.copy(mode = m)) }, modifier = Modifier.weight(1f),
                                shapes = when (i) { 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes() }) {
                                Sym(icon, size = 18.dp, filled = s.mode == m); Spacer(Modifier.width(6.dp)); Text(label, maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                SwitchRow(GroupPosition.Middle, "Material You", "Colors from your wallpaper", R.drawable.mi_wallpaper, s.dynamic) { set(s.copy(dynamic = it)) }
                Spacer(Modifier.height(2.dp))
                SwitchRow(GroupPosition.Last, "Pure black", "Black backgrounds in the dark theme", R.drawable.mi_contrast, s.amoled) { set(s.copy(amoled = it)) }
            }
            StepId.Glass -> {
                SwitchRow(GroupPosition.First, "Liquid glass", "Turn it on to see it right here", R.drawable.mi_auto_awesome, s.glass) { set(s.copy(glass = it)) }
                Spacer(Modifier.height(2.dp))
                SwitchRow(GroupPosition.Last, "Rainbow edges", "Colorful fringes where the glass bends", R.drawable.mi_looks, s.glassRainbow,
                    enabled = s.glass) { set(s.copy(glassRainbow = it)) }
            }
            StepId.Effects -> {
                Effects.ensure()
                Group(GroupPosition.First) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Typing indicator", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TypingIndicator(Effects.typing)
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (e in Effects.Typing.entries) FilterChip(e == Effects.typing, { Effects.typing = e; Effects.save(this@SetupActivity) }, { Text(e.label) })
                    }
                }
                Spacer(Modifier.height(2.dp))
                Group(GroupPosition.Last) {
                    Text("Name effect", style = MaterialTheme.typography.titleMedium)
                    EffectName(app.store.me?.displayName() ?: "Your name", scheme.primary, MaterialTheme.typography.headlineSmall, mine = true, effect = Effects.name)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (e in Effects.Name.entries) FilterChip(e == Effects.name, { Effects.name = e; Effects.save(this@SetupActivity) }, { Text(e.label) })
                    }
                }
            }
            StepId.Notifications -> {
                var on by remember { mutableStateOf(app.prefs.notificationsEnabled()) }
                SwitchRow(GroupPosition.Single, "Check in the background", "DMs and mentions while 12Cord is closed", R.drawable.mi_notifications, on) {
                    on = it; app.prefs.setNotificationsEnabled(it); app.syncService()
                }
            }
            StepId.Stats -> {
                var on by remember { mutableStateOf(Stats.enabled()) }
                SwitchRow(GroupPosition.First, "Keep usage stats", "Only on this phone", R.drawable.mi_insights, on) { on = it; Stats.setEnabled(this@SetupActivity, it) }
                Spacer(Modifier.height(2.dp))
                Group(GroupPosition.Last, color = scheme.surfaceContainerHigh) {
                    for ((icon, text) in listOf(R.drawable.mi_send to "Messages sent and characters typed", R.drawable.mi_call to "Time in calls",
                        R.drawable.mi_upload to "Files and megabytes uploaded", R.drawable.mi_timer to "Time in 12Cord and days used")) {
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Sym(icon, tint = scheme.primary, size = 20.dp); Spacer(Modifier.width(14.dp)); Text(text, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            else -> {}
        }
    }

    companion object {
        private const val KEY = "setup_v2_done"

        @JvmStatic fun done(c: Context) = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE).getBoolean(KEY, false)
        @JvmStatic fun markDone(c: Context) { c.getSharedPreferences("fivecord", Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply() }
    }
}
