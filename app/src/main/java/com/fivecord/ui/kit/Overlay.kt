@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fivecord.ui.kit

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import com.fivecord.R
import com.fivecord.ui.theme.ThemeSettings
import com.fivecord.ui.theme.TwelveTheme

/**
 * Shows Compose sheets and dialogs from any screen, Java ones included, so every menu, context
 * menu and dialog in 12Cord is the same Material 3 Expressive design. The content runs in a
 * see-through window of its own (a ComponentDialog gives Compose its lifecycle and back handling);
 * it closes when the content calls close.
 */
class OverlayWindow(context: Context) : ComponentDialog(context, R.style.Theme_Twelve_Overlay) {
    var content: @Composable (close: () -> Unit) -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.let { w ->
            WindowCompat.setDecorFitsSystemWindows(w, false)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val view = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { TwelveTheme { content { dismiss() } } }
        }
        setContentView(view)
    }
}

object Overlay {
    /** For tests: the overlay shown most recently. */
    @JvmField @Volatile var lastShown: OverlayWindow? = null

    @JvmStatic
    fun show(context: Context, content: @Composable (close: () -> Unit) -> Unit): OverlayWindow {
        ThemeSettings.current = ThemeSettings.load(context)
        val w = OverlayWindow(context)
        w.content = content
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return w
        w.show()
        lastShown = w
        return w
    }

    /** A long-press menu or action list as the shared [ActionSheet]. */
    @JvmStatic
    fun sheet(context: Context, title: String?, items: List<SheetItem>, onPick: (SheetItem) -> Unit): OverlayWindow =
        show(context) { close ->
            val host = androidx.compose.runtime.remember {
                SheetHost().apply { show(title, items) { item -> onPick(item) } }
            }
            ActionSheet(host)
            // The sheet hides itself on a pick or a swipe down; then the window goes too.
            androidx.compose.runtime.LaunchedEffect(host.visible) { if (!host.visible) close() }
        }
}
