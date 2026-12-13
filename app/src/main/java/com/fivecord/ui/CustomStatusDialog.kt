package com.fivecord.ui

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fivecord.App
import com.fivecord.R
import com.fivecord.model.Emoji
import com.fivecord.model.Sticker
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.Sym

/** "Set a custom status": an emoji, a line of text and when to clear it, as a Material dialog. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
object CustomStatusDialog {
    private val CHOICES = listOf("Today", "4 hours", "1 hour", "30 minutes", "Don't clear")

    @JvmStatic
    fun show(act: Activity) {
        val store = App.get(act).store
        Overlay.show(act) { close ->
            var text by remember { mutableStateOf(store.myCustomText ?: "") }
            var emoji by remember { mutableStateOf(store.myCustomEmoji) }
            var after by remember { mutableIntStateOf(CHOICES.lastIndex) }
            AlertDialog(
                onDismissRequest = close,
                icon = { Sym(R.drawable.mi_mood) },
                title = { Text("Set a custom status") },
                text = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalIconButton(onClick = {
                                EmojiPicker(act, null, false, object : EmojiPicker.Listener {
                                    override fun onEmoji(e: Emoji) {
                                        if (e.isCustom) { Toast.makeText(act, "Pick a standard emoji for your status.", Toast.LENGTH_SHORT).show(); return }
                                        emoji = e.name
                                    }
                                    override fun onSticker(s: Sticker) {}
                                }).show()
                            }, modifier = Modifier.size(56.dp)) {
                                val e = emoji
                                if (e != null) Text(e, fontSize = 24.sp) else Sym(R.drawable.mi_add_reaction)
                            }
                            Spacer(Modifier.width(12.dp))
                            OutlinedTextField(text, { if (it.length <= 128) text = it }, singleLine = true,
                                placeholder = { Text("What's on your mind?") }, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Clear after", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CHOICES.forEachIndexed { i, c ->
                                FilterChip(selected = after == i, onClick = { after = i }, label = { Text(c) },
                                    leadingIcon = if (after == i) ({ Sym(R.drawable.mi_check, size = 18.dp) }) else null)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        close()
                        val t = text.trim().ifEmpty { null }
                        StatusSheet.setCustom(act, t, emoji, if (t == null && emoji == null) 0 else StatusSheet.expiry(after))
                    }) { Text("Save") }
                },
                dismissButton = {
                    Row {
                        if (store.myCustomText != null || store.myCustomEmoji != null)
                            TextButton(onClick = { close(); StatusSheet.setCustom(act, null, null, 0) }) { Text("Clear") }
                        TextButton(onClick = close) { Text("Cancel") }
                    }
                },
            )
        }
    }
}
