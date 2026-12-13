package com.fivecord.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import com.fivecord.R
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.util.LinkTouch

/**
 * 12Cord's in-app browser: links from chats open here (if "Open links in 12Cord" is on), in a
 * Material top bar with the page's title, reload, share and "open in browser". Discord links
 * still go to the matching screen in 12Cord.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
class WebPageActivity : TwelveActivity() {
    private var title by mutableStateOf("")
    private var url by mutableStateOf("")
    private var progress by mutableFloatStateOf(0f)
    private var web: WebView? = null
    private var canBack by mutableStateOf(false)

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        url = intent.dataString ?: run { finish(); return false }
        title = Uri.parse(url).host ?: url
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Content() {
        BackHandler(canBack) { web?.goBack() }
        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Uri.parse(url).host ?: "", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        },
                        navigationIcon = { IconButton(onClick = { finish() }) { Sym(R.drawable.mi_close) } },
                        actions = {
                            IconButton(onClick = { web?.reload() }) { Sym(R.drawable.mi_refresh) }
                            IconButton(onClick = {
                                Overlay.sheet(this@WebPageActivity, null, listOf(
                                    SheetItem("Open in browser", R.drawable.mi_open_in_new),
                                    SheetItem("Share link", R.drawable.mi_share),
                                    SheetItem("Copy link", R.drawable.mi_content_copy),
                                )) { pick ->
                                    when (pick.label) {
                                        "Open in browser" -> LinkTouch.openExternal(this@WebPageActivity, url)
                                        "Share link" -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
                                        "Copy link" -> (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Link", url))
                                    }
                                }
                            }) { Sym(R.drawable.mi_more_vert) }
                        },
                    )
                    AnimatedVisibility(progress in 0.01f..0.99f) {
                        LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
        ) { pad ->
            AndroidView(factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                            val u = req.url.toString()
                            if (!u.startsWith("http")) { LinkTouch.openExternal(this@WebPageActivity, u); return true }
                            return false
                        }
                        override fun onPageStarted(view: WebView, u: String, favicon: Bitmap?) { this@WebPageActivity.url = u; canBack = view.canGoBack() }
                        override fun onPageFinished(view: WebView, u: String) { canBack = view.canGoBack(); view.title?.let { if (it.isNotBlank()) this@WebPageActivity.title = it } }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, p: Int) { this@WebPageActivity.progress = p / 100f }
                        override fun onReceivedTitle(view: WebView, t: String?) { if (!t.isNullOrBlank()) this@WebPageActivity.title = t }
                    }
                    loadUrl(this@WebPageActivity.url)
                    web = this
                }
            }, modifier = Modifier.fillMaxSize().padding(pad).imePadding())
        }
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        @JvmStatic
        fun open(ctx: Context, url: String) {
            ctx.startActivity(Intent(ctx, WebPageActivity::class.java).setData(Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
