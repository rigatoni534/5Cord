@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fivecord.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.lifecycle.lifecycleScope
import com.fivecord.App
import com.fivecord.R
import com.fivecord.model.User
import com.fivecord.net.ApiException
import com.fivecord.ui.kit.GroupPosition
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.MorphShape
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Log in with email/phone + password (and a two-factor code if the account has one), by QR code,
 * or by pasting a token. The password is sent to Discord once and never stored; only the token
 * Discord returns is kept, verified with GET /users/@me first.
 */
class LoginActivity : TwelveActivity() {

    private enum class Step { Password, Token, Mfa }

    private var addMode = false
    private var step by mutableStateOf(Step.Password)
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf("")
    private var emailError by mutableStateOf<String?>(null)
    private var passwordError by mutableStateOf<String?>(null)
    private var mfaError by mutableStateOf<String?>(null)
    private var email by mutableStateOf("")
    private var password by mutableStateOf("")
    private var token by mutableStateOf("")
    private var mfaCode by mutableStateOf("")
    private var mfaHelp by mutableStateOf("")

    /** Two-factor step: ticket from /auth/login and the method in use (totp / sms / backup). */
    private var ticket: String? = null
    private var mfaType by mutableStateOf("totp")
    private var canTotp = false
    private var canSms = false
    private var canBackup = false

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        addMode = intent.getBooleanExtra(EXTRA_ADD_ACCOUNT, false)
        if (app.loggedIn() && !addMode) { openMain(); return false }
        lastCreated = this
        if (savedInstanceState?.getBoolean("token_mode") == true) step = Step.Token
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("token_mode", step == Step.Token)
    }

    // ---- UI ------------------------------------------------------------------------------

    @Composable
    override fun Content() {
        BackHandler(enabled = step == Step.Mfa) { leaveMfa() }
        val scheme = MaterialTheme.colorScheme
        Surface(color = scheme.surface, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.height(if (addMode) 56.dp else 40.dp))
                        Hero()
                        Spacer(Modifier.height(20.dp))
                        Text(
                            if (addMode) "Add an account" else "Welcome to 12Cord",
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("title"),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Log in with your Discord account",
                            style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        intent.getStringExtra(EXTRA_REASON)?.let { reason ->
                            Spacer(Modifier.height(16.dp))
                            Group(GroupPosition.Single, color = scheme.errorContainer, modifier = Modifier.testTag("reason")) {
                                Text(reason, color = scheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(16.dp))
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                        AnimatedContent(
                            targetState = step == Step.Mfa,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "login step",
                        ) { mfa ->
                            Column {
                                if (mfa) MfaStep() else {
                                    Tabs()
                                    Spacer(Modifier.height(16.dp))
                                    AnimatedContent(step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "mode") { s ->
                                        if (s == Step.Token) TokenStep() else PasswordStep()
                                    }
                                }
                            }
                        }
                        AnimatedVisibility(error.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Group(GroupPosition.Single, color = scheme.errorContainer, modifier = Modifier.padding(top = 16.dp)) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Sym(R.drawable.mi_warning_fill, tint = scheme.onErrorContainer)
                                    Spacer(Modifier.size(12.dp))
                                    Text(error, color = scheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.testTag("error"))
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                        Warning()
                        Spacer(Modifier.height(32.dp))
                    }
                }
                if (addMode) {
                    IconButton(onClick = { finish() }, modifier = Modifier.padding(4.dp).testTag("back")) {
                        Sym(R.drawable.mi_arrow_back)
                    }
                }
            }
        }
    }

    /** The app mark in a cookie that turns into a spinning burst while a request runs. */
    @Composable
    private fun Hero() {
        val scheme = MaterialTheme.colorScheme
        val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.SoftBurst) }
        val progress by animateFloatAsState(if (busy) 1f else 0f, MaterialTheme.motionScheme.slowSpatialSpec(), label = "hero")
        val spin = remember { Animatable(0f) }
        LaunchedEffect(busy) {
            if (busy) spin.animateTo(spin.value + 360f * 50, infiniteRepeatable(tween(4000 * 50, easing = LinearEasing), RepeatMode.Restart))
            else spin.animateTo(spin.value - spin.value % 360f + 360f, tween(900))
        }
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(112.dp)
                    .clip(MorphShape(morph, progress, spin.value % 360f))
                    .background(scheme.primaryContainer)
            )
            Sym(R.drawable.ic_launcher_monochrome, tint = scheme.onPrimaryContainer, modifier = Modifier.size(112.dp))
        }
    }

    @Composable
    private fun Tabs() {
        val options = listOf(Step.Password to "Email", Step.Token to "Token")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            options.forEachIndexed { i, (s, label) ->
                ToggleButton(
                    checked = step == s,
                    onCheckedChange = { setMode(s == Step.Token) },
                    modifier = Modifier.weight(1f).testTag(if (s == Step.Token) "tab_token" else "tab_password"),
                    shapes = if (i == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                ) {
                    Sym(if (s == Step.Token) R.drawable.mi_key else R.drawable.mi_mail, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(label)
                }
            }
        }
    }

    @Composable
    private fun PasswordStep() {
        var show by rememberSaveable { mutableStateOf(false) }
        Column {
            OutlinedTextField(
                value = email, onValueChange = { email = it; emailError = null },
                label = { Text("Email or phone number") },
                leadingIcon = { Sym(R.drawable.mi_alternate_email) },
                isError = emailError != null, supportingText = emailError?.let { { Text(it) } },
                singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().testTag("email"),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password, onValueChange = { password = it; passwordError = null },
                label = { Text("Password") },
                leadingIcon = { Sym(R.drawable.mi_password) },
                trailingIcon = {
                    IconButton(onClick = { show = !show }) {
                        Sym(if (show) R.drawable.mi_visibility_off else R.drawable.mi_visibility)
                    }
                },
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                isError = passwordError != null, supportingText = passwordError?.let { { Text(it) } },
                singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { passwordLogin() }),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().testTag("password"),
            )
            Text(stringResource(R.string.password_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp))
            Spacer(Modifier.height(20.dp))
            BigButton("Log in", "login_password") { passwordLogin() }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { startActivity(Intent(this@LoginActivity, QrLoginActivity::class.java)) },
                enabled = !busy, shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.MediumContentPadding,
                modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight).testTag("login_qr"),
            ) {
                Sym(R.drawable.mi_qr_code_2, modifier = Modifier.size(ButtonDefaults.MediumIconSize))
                Spacer(Modifier.size(ButtonDefaults.MediumIconSpacing))
                Text("Log in with QR code", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
            }
        }
    }

    @Composable
    private fun TokenStep() {
        var show by rememberSaveable { mutableStateOf(false) }
        Column {
            OutlinedTextField(
                value = token, onValueChange = { token = it; error = "" },
                label = { Text(stringResource(R.string.token_hint)) },
                leadingIcon = { Sym(R.drawable.mi_key) },
                trailingIcon = {
                    IconButton(onClick = { show = !show }, modifier = Modifier.testTag("show")) {
                        Sym(if (show) R.drawable.mi_visibility_off else R.drawable.mi_visibility)
                    }
                },
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { tokenLogin() }),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().testTag("token"),
            )
            Text(stringResource(R.string.token_help), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp))
            Spacer(Modifier.height(20.dp))
            BigButton("Log in", "login") { tokenLogin() }
        }
    }

    @Composable
    private fun MfaStep() {
        val focus = remember { FocusRequester() }
        LaunchedEffect(mfaType) { runCatching { focus.requestFocus() } }
        val backup = mfaType == "backup"
        Column {
            Text("Two-factor authentication", style = MaterialTheme.typography.titleLargeEmphasized)
            Spacer(Modifier.height(6.dp))
            Text(mfaHelp, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("mfa_help"))
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = mfaCode, onValueChange = { mfaCode = it; mfaError = null },
                label = { Text(if (backup) "Backup code" else "6-digit code") },
                placeholder = { Text(if (backup) "abcd1234" else "123456") },
                leadingIcon = { Sym(if (backup) R.drawable.mi_receipt_long else R.drawable.mi_fingerprint) },
                isError = mfaError != null, supportingText = mfaError?.let { { Text(it) } },
                singleLine = true, enabled = !busy,
                textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (backup) KeyboardType.Ascii else KeyboardType.NumberPassword,
                    autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitMfa() }),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("mfa_code"),
            )
            Spacer(Modifier.height(20.dp))
            BigButton("Verify", "mfa_verify") { submitMfa() }
            Spacer(Modifier.height(4.dp))
            if (canSms && !backup) {
                TextButton(onClick = { sendSms() }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("mfa_sms")) {
                    Sym(R.drawable.mi_smartphone, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(if (mfaType == "sms") "Text me a code" else "Text me a code instead")
                }
            }
            val other = if (backup) canTotp || canSms else canBackup
            if (other) {
                TextButton(onClick = { showMfa(if (backup) (if (canTotp) "totp" else "sms") else "backup") }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("mfa_switch")) {
                    Text(if (backup) (if (canTotp) "Use my authenticator app" else "Use SMS") else "Use a backup code")
                }
            }
            TextButton(onClick = { leaveMfa() }, modifier = Modifier.fillMaxWidth().testTag("mfa_back")) { Text("Back") }
        }
    }

    @Composable
    private fun BigButton(text: String, tag: String, onClick: () -> Unit) {
        Button(
            onClick = onClick, enabled = !busy, shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.MediumContentPadding,
            modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight).testTag(tag),
        ) {
            if (busy) LoadingIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onSurface)
            else {
                Sym(R.drawable.mi_login, modifier = Modifier.size(ButtonDefaults.MediumIconSize))
                Spacer(Modifier.size(ButtonDefaults.MediumIconSpacing))
                Text(text, style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
            }
        }
    }

    /** The ToS / token warning, folded to one line until tapped. */
    @Composable
    private fun Warning() {
        var open by rememberSaveable { mutableStateOf(false) }
        val scheme = MaterialTheme.colorScheme
        Group(GroupPosition.Single, color = scheme.surfaceContainerHigh, onClick = { open = !open },
            modifier = Modifier.testTag("warning")) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(MaterialShapes.Sunny.toShape()).background(scheme.tertiaryContainer),
                        contentAlignment = Alignment.Center) {
                        Sym(R.drawable.mi_shield, tint = scheme.onTertiaryContainer, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.size(14.dp))
                    Text("Before you log in", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
                    Sym(R.drawable.mi_expand_more, modifier = Modifier.graphicsLayer { rotationZ = turn })
                }
                AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Text(stringResource(R.string.login_warning), style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }

    // ---- actions ---------------------------------------------------------------------------

    fun setMode(tokenMode: Boolean) {
        step = if (tokenMode) Step.Token else Step.Password
        ticket = null
        error = ""
    }

    private fun start(): Boolean {
        if (busy) return false
        if (!app.isNetworkUp) {
            error = "No network connection. Connect to Wi-Fi or mobile data and try again."
            return false
        }
        busy = true
        error = ""
        return true
    }

    private fun stop(err: String?) {
        busy = false
        if (err != null) error = err
    }

    /** Runs a request off the main thread; the answer (or error text) comes back on it. */
    private fun call(method: String, path: String, body: JSONObject?, tok: String?, ok: (JSONObject) -> Unit) {
        lifecycleScope.launch {
            var err: String? = null
            val res = withContext(Dispatchers.IO) {
                try {
                    val r = App.get(this@LoginActivity).api.execute(method, path, body?.toString(), tok)
                    if (r.isEmpty()) JSONObject() else JSONObject(r)
                } catch (e: ApiException) {
                    err = errorText(e); null
                } catch (e: RuntimeException) {
                    err = "Could not set up a secure connection: " + e.message; null
                } catch (e: Exception) {
                    err = "Unexpected answer from Discord."; null
                }
            }
            if (isFinishing) return@launch
            if (err != null || res == null) stop(err) else ok(res)
        }
    }

    private fun tokenLogin() {
        val t = clean(token)
        if (t.length < 20 || t.contains(" ")) { error = "That doesn't look like a Discord token."; return }
        if (start()) verify(t)
    }

    /** Check a token with GET /users/@me, then log in with it. */
    private fun verify(t: String) {
        call("GET", "/users/@me", null, t) { o ->
            stop(null)
            app.login(t, User.parse(o))
            openMain()
        }
    }

    private fun passwordLogin() {
        val who = email.trim()
        if (who.isEmpty()) { emailError = "Enter your email or phone number"; return }
        if (password.isEmpty()) { passwordError = "Enter your password"; return }
        if (!start()) return
        val body = JSONObject().put("login", who).put("password", password).put("undelete", false)
            .put("login_source", JSONObject.NULL).put("gift_code_sku_id", JSONObject.NULL)
        call("POST", "/auth/login", body, null) { onLoginAnswer(it) }
    }

    private fun onLoginAnswer(o: JSONObject) {
        val t = if (o.isNull("token")) null else o.optString("token", "")
        if (!t.isNullOrEmpty()) { password = ""; verify(t); return }
        if (o.optBoolean("mfa", false) && o.optString("ticket", "").isNotEmpty()) {
            stop(null)
            password = ""
            ticket = o.optString("ticket")
            canTotp = o.optBoolean("totp", false)
            canSms = o.optBoolean("sms", false)
            canBackup = o.optBoolean("backup", false) || canTotp // TOTP accounts always have backup codes
            if (!canTotp && !canSms && !canBackup) {
                stop("This account only allows security-key logins, which 12Cord can't do. Use the Token tab instead.")
                return
            }
            showMfa(if (canTotp) "totp" else if (canSms) "sms" else "backup")
            return
        }
        stop("Discord didn't log you in. Try again, or use the Token tab.")
    }

    fun showMfa(type: String) {
        mfaType = type
        step = Step.Mfa
        mfaCode = ""
        mfaError = null
        error = ""
        mfaHelp = when (type) {
            "backup" -> "Enter one of your 8-character backup codes. Each code works once."
            "sms" -> "Tap \"Text me a code\", then enter the 6-digit code from the SMS."
            else -> "Enter the 6-digit code from your authenticator app."
        }
    }

    private fun leaveMfa() {
        ticket = null
        setMode(false)
    }

    private fun sendSms() {
        val tk = ticket ?: return
        if (!start()) return
        call("POST", "/auth/mfa/sms/send", JSONObject().put("ticket", tk), null) { o ->
            stop(null)
            if (mfaType != "sms") showMfa("sms")
            val phone = o.optString("phone", "")
            mfaHelp = "We sent a code to " + (if (phone.isEmpty()) "your phone" else phone) + ". Enter it below."
        }
    }

    private fun submitMfa() {
        val tk = ticket ?: return
        val code = mfaCode.replace(" ", "").replace("-", "")
        if (code.isEmpty()) { mfaError = "Enter the code"; return }
        if (mfaType != "backup" && code.length != 6) { mfaError = "The code has 6 digits"; return }
        if (!start()) return
        val body = JSONObject().put("code", code).put("ticket", tk)
            .put("login_source", JSONObject.NULL).put("gift_code_sku_id", JSONObject.NULL)
        call("POST", "/auth/mfa/$mfaType", body, null) { o ->
            val t = o.optString("token", "")
            if (t.isEmpty()) { stop("Discord didn't accept the code. Try again."); return@call }
            ticket = null
            verify(t)
        }
    }

    private fun openMain() {
        // Signed in from setup: go back to setup's next step.
        if (intent.getBooleanExtra(EXTRA_FROM_SETUP, false)) { finish(); return }
        val i = Intent(this, MainActivity::class.java)
        if (addMode) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
        finish()
    }

    /** For tests: the current error text. */
    val errorTextForTests: String get() = error

    companion object {
        const val EXTRA_REASON = "reason"
        /** Adding another account while logged in (multiple accounts). */
        const val EXTRA_ADD_ACCOUNT = "add_account"
        /** Opened from the setup flow's sign-in step. */
        const val EXTRA_FROM_SETUP = "from_setup"

        /** For tests. */
        @JvmField @Volatile var lastCreated: LoginActivity? = null

        @JvmStatic
        fun clean(token: String): String {
            var t = token.trim()
            if (t.length >= 2 && (t.startsWith("\"") && t.endsWith("\"") || t.startsWith("'") && t.endsWith("'"))) {
                t = t.substring(1, t.length - 1).trim()
            }
            if (t.regionMatches(0, "Authorization:", 0, 14, ignoreCase = true)) t = t.substring(14).trim()
            return t
        }

        /** Human text for a login error, using Discord's field errors when present. */
        @JvmStatic
        fun errorText(e: ApiException): String {
            val o = try { if (e.body != null && e.body.startsWith("{")) JSONObject(e.body) else null } catch (_: Exception) { null }
            if (o != null && o.has("captcha_key")) {
                return "Discord wants a captcha for this login, which 12Cord can't show. Log in with a token instead (Token tab), or try again later."
            }
            if (e.isUnauthorized) return "Discord rejected this token. Make sure you copied all of it."
            if (o != null) {
                firstFieldError(o.optJSONObject("errors"))?.let { return it }
                if (e.code == 60008) return "That code isn't right. Check it and try again."
                if (e.code == 50035 || e.status == 400) {
                    val m = o.optString("message", "")
                    if (m.isNotEmpty() && !m.startsWith("HTTP")) return m
                }
            }
            if (e.status == 400) return "Discord didn't accept that. Check what you typed."
            return e.userMessage() + if (e.isNetwork && e.message != null) "\n(" + e.message + ")" else ""
        }

        /** {"login":{"_errors":[{"message":"Login or password is invalid."}]}} -> the message. */
        @JvmStatic
        fun firstFieldError(errors: JSONObject?): String? {
            if (errors == null) return null
            errors.optJSONArray("_errors")?.optJSONObject(0)?.optString("message", "")?.let { if (it.isNotEmpty()) return it }
            for (k in errors.keys()) firstFieldError(errors.optJSONObject(k))?.let { return it }
            return null
        }
    }
}
