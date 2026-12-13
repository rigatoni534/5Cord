package com.fivecord.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fivecord.App
import com.fivecord.R
import com.fivecord.model.Channel
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.OverlayWindow
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.positionOf

/** The quick switcher drawn as a Material search view dropping from the top of the screen. */
object SwitcherUi {
    @JvmStatic
    fun show(act: Activity, title: String, navigate: Boolean, picked: Switcher.Picked?): OverlayWindow {
        val store = App.get(act).store
        return Overlay.show(act) { close ->
            var query by remember { mutableStateOf("") }
            var shown by remember { mutableStateOf(false) }
            val rows = remember(query) { Switcher.search(store, query, navigate) }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { shown = true }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).clickable(interactionSource = null, indication = null) { close() }) {
                AnimatedVisibility(shown, enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Top) + fadeIn()) {
                    Surface(
                        Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null) {},
                        shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.statusBarsPadding().imePadding().padding(bottom = 12.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 24.dp, top = 12.dp, bottom = 8.dp))
                            TextField(query, { query = it }, singleLine = true,
                                placeholder = { Text("Search channels, DMs and servers") },
                                leadingIcon = { IconButton(onClick = close) { Sym(R.drawable.mi_arrow_back) } },
                                trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Sym(R.drawable.mi_close) } }) else null,
                                shape = RoundedCornerShape(28.dp),
                                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus).testTag("switcher_query"))
                            LaunchedEffect(Unit) { focus.requestFocus() }
                            LazyColumn(Modifier.heightIn(max = 420.dp), contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                                if (rows.isEmpty()) item {
                                    Text(if (query.isBlank()) "Nothing unread. Type to find a place." else "No matches",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                                }
                                itemsIndexed(rows) { i, r ->
                                    Group(positionOf(i, rows.size), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                                        onClick = { close(); Switcher.go(act, r, navigate, picked) }) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val c = r.channel
                                            val icon = when {
                                                c == null -> R.drawable.mi_dns
                                                c.type == Channel.DM -> R.drawable.mi_person
                                                c.type == Channel.GROUP_DM -> R.drawable.mi_group
                                                c.isForum -> R.drawable.mi_forum
                                                c.isThread -> R.drawable.mi_subdirectory_arrow_right
                                                else -> R.drawable.mi_tag
                                            }
                                            Sym(icon, tint = MaterialTheme.colorScheme.primary, filled = c?.isUnread == true)
                                            Spacer(Modifier.width(16.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                r.sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
