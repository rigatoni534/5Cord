package com.fivecord.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fivecord.App
import com.fivecord.R
import com.fivecord.net.Api
import com.fivecord.net.ApiException
import com.fivecord.net.Http
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Activities people often play together (Discord's own and popular ones). */
data class ActivityApp(val id: String, val name: String)

/**
 * Discord Activities: an app's web page from <id>.discordsays.com, run in a frame inside a small
 * host page, with 12Cord answering the Embedded App SDK's messages the way the Discord app does
 * (handshake, channel info, sign-in with your consent, participants). Nothing happens without
 * you: authorizing an activity always asks first.
 */
@OptIn(ExperimentalMaterial3Api::class)
class ActivityHostActivity : TwelveActivity() {
    private lateinit var appId: String
    private var appName by mutableStateOf("Activity")
    private var channelId: String? = null
    private var guildId: String? = null
    private lateinit var instanceId: String
    private val frameId = UUID.randomUUID().toString()
    private var web: WebView? = null
    private var consent by mutableStateOf<Pair<JSONObject, String?>?>(null)

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        appId = intent.getStringExtra(EXTRA_APP) ?: run { finish(); return false }
        appName = intent.getStringExtra(EXTRA_NAME) ?: "Activity"
        channelId = intent.getStringExtra(EXTRA_CHANNEL)
        guildId = intent.getStringExtra(EXTRA_GUILD)
        instanceId = intent.getStringExtra(EXTRA_INSTANCE) ?: ("i-" + UUID.randomUUID())
        return true
    }

    private fun frameUrl(): String = Uri.parse("https://$appId.discordsays.com/").buildUpon()
        .appendQueryParameter("instance_id", instanceId)
        .appendQueryParameter("location_id", (if (guildId != null) "gc-$guildId-" else "pc-") + (channelId ?: ""))
        .appendQueryParameter("launch_id", UUID.randomUUID().toString())
        .appendQueryParameter("channel_id", channelId ?: "")
        .appendQueryParameter("frame_id", frameId)
        .appendQueryParameter("platform", "mobile")
        .apply { if (guildId != null) appendQueryParameter("guild_id", guildId) }
        .build().toString()

    private fun hostPage(): String = """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000}iframe{border:0;width:100%;height:100%}</style></head>
        <body><iframe id="f" allow="autoplay; encrypted-media; clipboard-write" src="${frameUrl()}"></iframe>
        <script>
          var f = document.getElementById('f');
          window.addEventListener('message', function (e) {
            if (e.source !== f.contentWindow) return;
            try { TwelveHost.fromFrame(JSON.stringify(e.data)); } catch (x) {}
          });
          function toFrame(s) { f.contentWindow.postMessage(JSON.parse(s), '*'); }
        </script></body></html>
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    @Composable
    override fun Content() {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(appName) },
                    navigationIcon = { IconButton(onClick = { finish() }) { Sym(R.drawable.mi_close) } },
                    actions = { IconButton(onClick = { web?.loadDataWithBaseURL(BASE, hostPage(), "text/html", "utf-8", null) }) { Sym(R.drawable.mi_refresh) } },
                )
            },
        ) { pad ->
            AndroidView(factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    addJavascriptInterface(Bridge(), "TwelveHost")
                    loadDataWithBaseURL(BASE, hostPage(), "text/html", "utf-8", null)
                    web = this
                }
            }, modifier = Modifier.fillMaxSize().padding(pad))
        }
        consent?.let { (args, nonce) ->
            val scopes = scopesOf(args)
            AlertDialog(
                onDismissRequest = { consent = null; error("AUTHORIZE", nonce, 5000, "User cancelled") },
                icon = { Sym(R.drawable.mi_shield_person) },
                title = { Text("Let $appName use your account?") },
                text = {
                    Column {
                        Text("It's asking for: " + scopes.joinToString(", ") { scopeLabel(it) } + ".")
                        Spacer(Modifier.height(8.dp))
                        Text("You can remove it any time in Discord's Authorized Apps.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { Button(onClick = { consent = null; authorize(args, nonce) }) { Text("Authorize") } },
                dismissButton = { TextButton(onClick = { consent = null; error("AUTHORIZE", nonce, 5000, "User cancelled") }) { Text("Cancel") } },
            )
        }
    }

    override fun onDestroy() {
        web?.destroy(); web = null
        super.onDestroy()
    }

    // ---- the Embedded App SDK protocol -------------------------------------------------------------

    private inner class Bridge {
        @JavascriptInterface
        fun fromFrame(json: String) { runOnUiThread { handle(json) } }
    }

    private fun send(op: Int, payload: JSONObject) {
        val s = JSONArray().put(op).put(payload).toString()
        web?.evaluateJavascript("toFrame(" + JSONObject.quote(s) + ")", null)
    }

    private fun reply(cmd: String, nonce: String?, data: Any?) =
        send(1, JSONObject().put("cmd", cmd).put("nonce", nonce ?: JSONObject.NULL).put("evt", JSONObject.NULL).put("data", data ?: JSONObject.NULL))

    private fun error(cmd: String, nonce: String?, code: Int, message: String) =
        send(1, JSONObject().put("cmd", cmd).put("nonce", nonce ?: JSONObject.NULL).put("evt", "ERROR")
            .put("data", JSONObject().put("code", code).put("message", message)))

    private fun handle(json: String) {
        val a = try { JSONArray(json) } catch (_: Exception) { return }
        val op = a.optInt(0, -1)
        val p = a.optJSONObject(1) ?: JSONObject()
        when (op) {
            0 -> send(1, JSONObject().put("cmd", "DISPATCH").put("evt", "READY").put("nonce", JSONObject.NULL).put("data", JSONObject()
                .put("v", 1).put("config", JSONObject().put("cdn_host", "cdn.discordapp.com").put("api_endpoint", "//discord.com/api")
                    .put("environment", "production"))))
            2 -> finish() // the activity asked to close
            1 -> command(p.optString("cmd"), p.optJSONObject("args") ?: JSONObject(), p.optString("nonce", null))
        }
    }

    private fun command(cmd: String, args: JSONObject, nonce: String?) {
        val store = App.get(this).store
        when (cmd) {
            "AUTHORIZE" -> consent = args to nonce
            "AUTHENTICATE" -> authenticate(args.optString("access_token"), nonce)
            "GET_CHANNEL" -> {
                val c = store.channel(args.optString("channel_id", channelId))
                if (c == null) error(cmd, nonce, 4005, "Unknown channel")
                else reply(cmd, nonce, JSONObject().put("id", c.id).put("type", c.type).put("guild_id", c.guildId ?: JSONObject.NULL)
                    .put("name", c.name ?: c.title()).put("voice_states", JSONArray()).put("messages", JSONArray()))
            }
            "GET_INSTANCE_CONNECTED_PARTICIPANTS" -> {
                val me = store.me
                val list = JSONArray()
                if (me != null) list.put(JSONObject().put("id", me.id).put("username", me.username).put("global_name", me.displayName())
                    .put("discriminator", me.discriminator ?: "0").put("avatar", JSONObject.NULL).put("bot", false).put("flags", 0))
                reply(cmd, nonce, JSONObject().put("participants", list))
            }
            "GET_PLATFORM_BEHAVIORS" -> reply(cmd, nonce, JSONObject().put("iosKeyboardResizesView", false))
            "SUBSCRIBE", "UNSUBSCRIBE", "SET_ACTIVITY", "CAPTURE_LOG", "SET_ORIENTATION_LOCK_STATE", "SET_CONFIG",
            "ENCOURAGE_HW_ACCELERATION", "USER_SETTINGS_GET_LOCALE" -> reply(cmd, nonce,
                if (cmd == "USER_SETTINGS_GET_LOCALE") JSONObject().put("locale", java.util.Locale.getDefault().toLanguageTag()) else JSONObject())
            "OPEN_EXTERNAL_LINK" -> { com.fivecord.util.LinkTouch.open(this, args.optString("url")); reply(cmd, nonce, JSONObject().put("opened", true)) }
            else -> error(cmd, nonce, 4006, "12Cord doesn't support $cmd yet")
        }
    }

    private fun scopesOf(args: JSONObject): List<String> {
        val s = args.opt("scope")
        return when (s) {
            is JSONArray -> (0 until s.length()).map { s.optString(it) }
            is String -> s.split(' ', ',').filter { it.isNotBlank() }
            else -> listOf("identify")
        }
    }

    private fun scopeLabel(s: String) = when (s) {
        "identify" -> "your username and picture"
        "guilds" -> "the servers you're in"
        "guilds.members.read" -> "your server profiles"
        "rpc.activities.write" -> "showing what you're doing"
        "rpc.voice.read" -> "your voice settings"
        "applications.commands" -> "commands"
        else -> s
    }

    /** POST /oauth2/authorize on your behalf (after you said yes), and hand the code to the activity. */
    private fun authorize(args: JSONObject, nonce: String?) {
        val q = Uri.Builder().appendQueryParameter("client_id", args.optString("client_id", appId))
            .appendQueryParameter("response_type", args.optString("response_type", "code"))
            .appendQueryParameter("scope", scopesOf(args).joinToString(" "))
            .apply { if (args.has("state")) appendQueryParameter("state", args.optString("state")) }
            .build().encodedQuery
        App.get(this).api.post("/oauth2/authorize?$q", JSONObject().put("authorize", true).put("permissions", "0"), object : Api.Callback {
            override fun onResult(body: String) {
                val loc = try { JSONObject(body).optString("location") } catch (_: Exception) { "" }
                val code = Uri.parse(loc).getQueryParameter("code")
                if (code == null) error("AUTHORIZE", nonce, 5000, "No code") else reply("AUTHORIZE", nonce, JSONObject().put("code", code))
            }
            override fun onError(e: ApiException) { error("AUTHORIZE", nonce, 5000, e.userMessage()) }
        })
    }

    /** The activity got a token from its own server: check it with Discord (as the app would) and pass the answer back. */
    private fun authenticate(token: String, nonce: String?) {
        if (token.isEmpty()) { error("AUTHENTICATE", nonce, 4009, "No access token"); return }
        Thread {
            try {
                val r = Http.client(this).newCall(Request.Builder().url("https://discord.com/api/v9/oauth2/@me")
                    .header("Authorization", "Bearer $token").build()).execute()
                val body = r.body?.string() ?: ""
                val ok = r.isSuccessful
                r.close()
                runOnUiThread {
                    if (!ok) error("AUTHENTICATE", nonce, 4009, "Discord didn't accept the token")
                    else reply("AUTHENTICATE", nonce, JSONObject(body).put("access_token", token))
                }
            } catch (e: Exception) { runOnUiThread { error("AUTHENTICATE", nonce, 5000, e.message ?: "Network error") } }
        }.start()
    }

    companion object {
        private const val BASE = "https://discord.com/activities/"
        const val EXTRA_APP = "app_id"
        const val EXTRA_NAME = "app_name"
        const val EXTRA_CHANNEL = "channel_id"
        const val EXTRA_GUILD = "guild_id"
        const val EXTRA_INSTANCE = "instance_id"

        val POPULAR = listOf(
            ActivityApp("880218394199220334", "Watch Together"),
            ActivityApp("945737671223947305", "Putt Party"),
            ActivityApp("1007373802981822582", "Gartic Phone"),
            ActivityApp("832012774040141894", "Chess in the Park"),
            ActivityApp("832013003968348200", "Checkers in the Park"),
            ActivityApp("755827207812677713", "Poker Night"),
            ActivityApp("902271654783242291", "Sketch Heads"),
            ActivityApp("879863686565621790", "Letter League"),
            ActivityApp("852509694341283871", "SpellCast"),
            ActivityApp("832025144389533716", "Blazing 8s"),
            ActivityApp("903769130790969345", "Land-io"),
            ActivityApp("947957217959759964", "Bobble League"),
            ActivityApp("950505761862189096", "Know What I Meme"),
        )

        @JvmStatic
        fun launch(act: Activity, app: ActivityApp, channelId: String?, guildId: String?) {
            act.startActivity(Intent(act, ActivityHostActivity::class.java).putExtra(EXTRA_APP, app.id).putExtra(EXTRA_NAME, app.name)
                .putExtra(EXTRA_CHANNEL, channelId).putExtra(EXTRA_GUILD, guildId))
        }

        /** The Activities picker: popular activities, opened in this channel. */
        @JvmStatic
        fun pick(act: Activity, channelId: String?, guildId: String?) {
            Overlay.sheet(act, "Activities", POPULAR.map { SheetItem(it.name, R.drawable.mi_sports_esports, key = it.id) }) { pick ->
                POPULAR.firstOrNull { it.id == pick.key }?.let { launch(act, it, channelId, guildId) }
            }
        }
    }
}
