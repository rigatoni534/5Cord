@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fivecord.ui

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fivecord.App
import com.fivecord.R
import com.fivecord.model.User
import com.fivecord.net.ApiException
import com.fivecord.net.Http
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.positionOf
import com.fivecord.util.Qr
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Log in by scanning a QR code with Discord on another phone (Discord's remote auth).
 * This phone makes an RSA key, shows the code Discord's server gives it, and gets the token
 * back encrypted to that key once you approve on the other phone. No password is typed here.
 */
class QrLoginActivity : TwelveActivity() {

    private val main = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var keys: KeyPair? = null
    private var heartbeatMs = 40000L
    @Volatile private var done = false

    private var status by mutableStateOf("")
    private var code by mutableStateOf<Bitmap?>(null)
    private var who by mutableStateOf<Pair<String, String?>?>(null) // name, avatar url
    private var failed by mutableStateOf(false)

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        start()
        return true
    }

    @Composable
    override fun Content() {
        val scheme = MaterialTheme.colorScheme
        val scroll = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = { Text("Log in with QR code") },
                    navigationIcon = { IconButton(onClick = { finish() }) { Sym(R.drawable.mi_arrow_back) } },
                    scrollBehavior = scroll,
                )
            },
        ) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                // The code on white (scanners want dark-on-light), in a big soft square.
                Box(
                    Modifier.size(280.dp).clip(RoundedCornerShape(36.dp)).background(scheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = when { who != null -> 2; code != null && !failed -> 1; else -> 0 },
                        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.9f)) togetherWith fadeOut() },
                        label = "qr",
                    ) { s ->
                        when (s) {
                            1 -> Box(Modifier.size(248.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(12.dp)) {
                                code?.let {
                                    Image(it.asImageBitmap(), "QR code", filterQuality = FilterQuality.None,
                                        modifier = Modifier.fillMaxSize().testTag("qr_code"))
                                }
                            }
                            2 -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(132.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.primaryContainer))
                                    Avatar(who?.second, size = 112.dp, fallback = who?.first)
                                }
                                Spacer(Modifier.height(12.dp))
                                Text(who?.first ?: "", style = MaterialTheme.typography.titleLargeEmphasized,
                                    modifier = Modifier.testTag("qr_user"))
                            }
                            else -> if (failed) Sym(R.drawable.mi_qr_code_2, tint = scheme.onSurfaceVariant, modifier = Modifier.size(96.dp))
                            else LoadingIndicator(Modifier.size(72.dp))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text(status, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    color = if (failed) scheme.error else scheme.onSurface, modifier = Modifier.testTag("qr_status"))
                AnimatedVisibility(failed) {
                    Button(onClick = { start() }, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 16.dp).testTag("retry")) {
                        Sym(R.drawable.mi_refresh, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Get a new code")
                    }
                }
                Spacer(Modifier.height(28.dp))
                Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                    val steps = listOf(
                        R.drawable.mi_smartphone to "Open Discord on a phone where you're logged in",
                        R.drawable.mi_settings to "Go to Settings, then Scan QR Code",
                        R.drawable.mi_qr_code_scanner to "Point it at this code and approve the login",
                    )
                    steps.forEachIndexed { i, (icon, text) ->
                        Group(positionOf(i, steps.size), color = scheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).clip(MaterialShapes.Cookie6Sided.toShape()).background(scheme.secondaryContainer),
                                    contentAlignment = Alignment.Center) {
                                    Sym(icon, tint = scheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.size(16.dp))
                                Text(text, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    // ---- remote auth ---------------------------------------------------------------------

    private fun start() {
        done = false
        failed = false
        who = null
        code = null
        status = "Making a key…"
        Thread({
            try {
                if (keys == null) {
                    keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                }
                main.post { connect() }
            } catch (e: Exception) {
                fail("This phone couldn't make a key: " + e.message)
            }
        }, "qr-key").start()
    }

    private fun connect() {
        if (isFinishing) return
        status = "Connecting to Discord…"
        val req = Request.Builder().url(testUrl ?: URL).header("Origin", "https://discord.com").build()
        ws = Http.client(this).newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket != ws) return
                try { handle(JSONObject(text)) } catch (e: Exception) { Log.w(TAG, "message", e) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket == ws && !done) fail("Lost the connection to Discord. Try again.")
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket == ws && !done) fail(if (code == 4003) "The code expired." else "Discord closed the connection ($code).")
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
        })
    }

    /** Remote auth messages (on OkHttp's thread). */
    private fun handle(o: JSONObject) {
        val s = ws ?: return
        when (o.optString("op")) {
            "hello" -> {
                heartbeatMs = o.optLong("heartbeat_interval", 40000)
                main.postDelayed(heartbeat, heartbeatMs)
                val spki = Base64.encodeToString(keys!!.public.encoded, Base64.NO_WRAP)
                s.send(JSONObject().put("op", "init").put("encoded_public_key", spki).toString())
            }
            "nonce_proof" -> {
                val nonce = decrypt(o.getString("encrypted_nonce"))
                val hash = MessageDigest.getInstance("SHA-256").digest(nonce)
                val proof = Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                s.send(JSONObject().put("op", "nonce_proof").put("proof", proof).toString())
            }
            "pending_remote_init" -> {
                val link = "https://discord.com/ra/" + o.getString("fingerprint")
                lastLink = link
                val bm = Qr.bitmap(link, 512)
                main.post { code = bm; status = "Waiting for you to scan it…" }
            }
            "pending_ticket" -> {
                // "id:discriminator:avatar:username"
                val u = String(decrypt(o.getString("encrypted_user_payload")), Charsets.UTF_8).split(":", limit = 4)
                val name = if (u.size == 4) u[3] else ""
                val avatar = if (u.size == 4 && u[2].isNotEmpty() && u[2] != "0") "https://cdn.discordapp.com/avatars/${u[0]}/${u[2]}.png?size=256" else null
                main.post { who = name to avatar; status = "Approve the login on your other phone." }
            }
            "pending_login" -> finishLogin(o.getString("ticket"))
            "cancel" -> fail("The login was cancelled on the other phone.")
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            val s = ws
            if (s == null || done) return
            s.send("{\"op\":\"heartbeat\"}")
            main.postDelayed(this, heartbeatMs)
        }
    }

    private fun decrypt(b64: String): ByteArray {
        // RSA-OAEP with SHA-256 for both the hash and MGF1, as Discord uses (not the SHA-1 MGF1 default)
        val c = Cipher.getInstance("RSA/ECB/OAEPPadding")
        c.init(Cipher.DECRYPT_MODE, keys!!.private,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT))
        return c.doFinal(Base64.decode(b64, Base64.DEFAULT))
    }

    /** Trade the ticket for the encrypted token, decrypt it, check it, and log in. */
    private fun finishLogin(ticket: String) {
        done = true
        main.post { status = "Logging in…" }
        val s = ws
        ws = null
        s?.close(1000, null)
        Thread({
            try {
                val app = App.get(this)
                val r = app.api.execute("POST", "/users/@me/remote-auth/login", JSONObject().put("ticket", ticket).toString(), null)
                val token = String(decrypt(JSONObject(r).getString("encrypted_token")), Charsets.UTF_8)
                val me = app.api.execute("GET", "/users/@me", null, token)
                main.post {
                    try { app.login(token, User.parse(JSONObject(me))) } catch (e: Exception) { app.login(token) }
                    startActivity(Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    finish()
                }
            } catch (e: ApiException) {
                val body = e.body ?: ""
                fail(if (body.contains("captcha")) "Discord wants a captcha for this login, which 12Cord can't show. Use the Token tab instead."
                     else "Couldn't log in: " + e.userMessage())
            } catch (e: Exception) {
                fail("Couldn't log in: " + e.message)
            }
        }, "qr-login").start()
    }

    private fun fail(why: String) {
        main.post {
            if (isFinishing) return@post
            done = true
            main.removeCallbacks(heartbeat)
            val s = ws
            ws = null
            s?.close(1000, null)
            code = null
            who = null
            failed = true
            status = why
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        done = true
        main.removeCallbacks(heartbeat)
        val s = ws
        ws = null
        s?.close(1000, null)
    }

    companion object {
        private const val TAG = "12Cord/QrLogin"
        private const val URL = "wss://remote-auth-gateway.discord.gg/?v=2"
        /** Tests point this at a local mock. */
        @JvmField @Volatile var testUrl: String? = null
        /** Test hook: the QR link being shown. */
        @JvmField @Volatile var lastLink: String? = null
    }
}
