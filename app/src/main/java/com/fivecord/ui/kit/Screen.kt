@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fivecord.ui.kit

import androidx.core.graphics.drawable.toBitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fivecord.App
import com.fivecord.Store
import com.fivecord.model.Emoji
import com.fivecord.model.Message
import com.fivecord.ui.theme.ThemeSettings
import com.fivecord.ui.theme.TwelveTheme
import com.fivecord.util.Palette
import kotlinx.coroutines.launch

/** Every 12Cord screen: edge to edge, Material 3 Expressive, the current theme. */
abstract class TwelveActivity : ComponentActivity() {
    val app: App get() = App.get(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        Palette.refreshDynamic(this)
        ThemeSettings.current = ThemeSettings.load(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!beforeContent(savedInstanceState)) return
        setContent {
            TwelveTheme {
                val s = ThemeSettings.current
                // Home has its own switch (and needs the backdrop for the glass tab bar); other screens follow "Other pages".
                val on = s.glass && if (glassHome) (s.glassHome || s.glassTabBar) else s.glassPages
                val surfaces = !s.faithfulGlass && (if (glassHome) s.glassHome else true)
                GlassRoot(on, surfaces = surfaces, shapes = glassHome || s.glassShapes) { Content() }
            }
        }
    }

    /** True for Home (the main screen), whose liquid glass has its own setting. */
    protected open val glassHome: Boolean get() = false

    /** Runs before the content is set; return false to stop (e.g. after finish()). */
    protected open fun beforeContent(savedInstanceState: Bundle?): Boolean = true

    @Composable
    abstract fun Content()
}

/**
 * A number that changes whenever the Store reports something (other than message traffic, unless
 * [messages]); read it in a composable to recompute what you show from the Store.
 */
@Composable
fun rememberStoreTick(messages: Boolean = false, typing: Boolean = false): Int {
    var tick by remember { mutableIntStateOf(0) }
    val store = App.get().store
    DisposableEffect(store) {
        val l = object : Store.Listener() {
            override fun onStateChanged() { tick++ }
            override fun onGuildsChanged() { tick++ }
            override fun onChannelsChanged(guildId: String?) { tick++ }
            override fun onUnreadChanged() { tick++ }
            override fun onMembersLoaded(guildId: String?) { tick++ }
            override fun onEmojisChanged(guildId: String?) { tick++ }
            override fun onMemberList(guildId: String?) { tick++ }
            override fun onPresence(userId: String?) { tick++ }
            override fun onRelationships() { tick++ }
            override fun onChannelCounts(channelId: String?) { tick++ }
            override fun onTyping(channelId: String?) { if (typing) tick++ }
            override fun onMessageCreate(m: Message?) { if (messages) tick++ }
            override fun onMessageUpdate(m: Message?, hasContent: Boolean) { if (messages) tick++ }
            override fun onMessageDelete(channelId: String?, messageId: String?) { if (messages) tick++ }
            override fun onReaction(channelId: String?, messageId: String?, emoji: Emoji?, userId: String?, kind: Int,
                                    burst: Boolean, burstColors: IntArray?) { if (messages) tick++ }
        }
        store.addListener(l)
        onDispose { store.removeListener(l) }
    }
    return tick
}

/** One choice in an [ActionSheet]. */
data class SheetItem(
    val label: String,
    @param:DrawableRes val icon: Int,
    val danger: Boolean = false,
    val subtitle: String? = null,
    val key: String = label,
    /** A ready-made icon (a status dot, say) used instead of [icon]. */
    val drawable: android.graphics.drawable.Drawable? = null,
    /** Shown filled: the option that's on (Material Symbols filled = on, outlined = off). */
    val selected: Boolean = false,
)

/** State for showing an [ActionSheet] from anywhere in a screen. */
class SheetHost {
    var title by mutableStateOf<String?>(null)
    var items by mutableStateOf<List<SheetItem>>(emptyList())
    var onPick: (SheetItem) -> Unit = {}
    var visible by mutableStateOf(false)
    var header: (@Composable () -> Unit)? = null

    fun show(title: String?, items: List<SheetItem>, header: (@Composable () -> Unit)? = null, onPick: (SheetItem) -> Unit) {
        this.title = title
        this.items = items
        this.header = header
        this.onPick = onPick
        visible = true
    }
}

@Composable
fun rememberSheetHost() = remember { SheetHost() }

/** A Material 3 bottom sheet with one grouped list of actions (long-press menus). */
@Composable
fun ActionSheet(host: SheetHost) {
    if (!host.visible) return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = { host.visible = false }, sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
        ) {
            host.header?.invoke()
            host.title?.let {
                Text(it, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, bottom = 12.dp))
            }
            val items = host.items
            items.forEachIndexed { i, item ->
                Group(positionOf(i, items.size), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    onClick = {
                        scope.launch { state.hide() }.invokeOnCompletion {
                            host.visible = false
                            host.onPick(item)
                        }
                    }) {
                    val c = if (item.danger) MaterialTheme.colorScheme.error else Color.Unspecified
                    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        val d = item.drawable
                        if (d != null) {
                            val bmp = remember(d) { d.toBitmap(66, 66).asImageBitmap() }
                            androidx.compose.foundation.Image(bmp, null, Modifier.size(22.dp))
                        } else if (item.icon != 0) {
                            Sym(if (item.selected) rememberFilled(item.icon) else item.icon,
                                tint = when { item.danger -> MaterialTheme.colorScheme.error; item.selected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant },
                                size = 22.dp)
                        } else Spacer(Modifier.size(22.dp))
                        Spacer(Modifier.padding(start = 16.dp))
                        Column {
                            Text(item.label, style = MaterialTheme.typography.bodyLarge, color = c)
                            item.subtitle?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
