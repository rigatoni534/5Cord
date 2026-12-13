package com.fivecord.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.fivecord.App
import com.fivecord.R
import com.fivecord.model.Channel
import com.fivecord.ui.ChatActivity
import com.fivecord.ui.MainActivity
import com.fivecord.util.Markdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What a widget shows for one conversation, read from the Store (the offline copy when 12Cord isn't open). */
private class Convo(val id: String, val guildId: String?, val title: String, val unread: Boolean, val avatar: Bitmap?)

private fun recentConvos(context: Context, n: Int): List<Convo> {
    val app = App.get(context)
    val store = app.store
    val list = store.privates.filter { !it.isRequest && it.lastMessageId != null }
        .sortedWith { a, b -> com.fivecord.util.Snowflake.compare(b.lastMessageId, a.lastMessageId) }
        .take(n)
    return list.map { c ->
        val url = when {
            c.type == Channel.DM && c.recipients.isNotEmpty() -> c.recipients[0].avatarOrDefault(128)
            else -> null
        }
        Convo(c.id, c.guildId, c.title(), c.isUnread && !c.muted, url?.let { app.images.peek(it) })
    }
}

private fun chatIntent(context: Context, c: Convo, call: Boolean = false): Intent =
    ChatActivity.intent(context, c.id, c.guildId, c.title).putExtra(ChatActivity.EXTRA_CALL, call)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

@Composable
private fun AvatarBubble(c: Convo, size: Int) {
    Box(GlanceModifier.size(size.dp).cornerRadius((size / 2).dp).background(GlanceTheme.colors.primaryContainer),
        contentAlignment = Alignment.Center) {
        if (c.avatar != null) Image(ImageProvider(c.avatar), c.title, GlanceModifier.size(size.dp).cornerRadius((size / 2).dp))
        else Text(c.title.take(1).uppercase(), style = TextStyle(color = GlanceTheme.colors.onPrimaryContainer, fontSize = (size / 2.4).sp,
            fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Header(title: String, icon: Int) {
    Row(GlanceModifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(icon), null, GlanceModifier.size(18.dp))
        Spacer(GlanceModifier.width(8.dp))
        Text(title, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Empty(context: Context) {
    Text(if (App.get(context).loggedIn()) "No conversations yet" else "Sign in to 12Cord",
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
        modifier = GlanceModifier.clickable(actionStartActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))))
}

/** Recent messages: your latest DMs, unread ones marked, tap to open. */
class RecentWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val convos = recentConvos(context, 8)
        provideContent {
            GlanceTheme {
                Column(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(GlanceTheme.colors.widgetBackground).padding(14.dp)) {
                    Header("Messages", R.drawable.mi_chat_bubble_fill)
                    if (convos.isEmpty()) Empty(context)
                    LazyColumn {
                        items(convos, itemId = { it.id.hashCode().toLong() }) { c ->
                            Column {
                                Row(GlanceModifier.fillMaxWidth().cornerRadius(18.dp).background(GlanceTheme.colors.secondaryContainer)
                                    .padding(horizontal = 10.dp, vertical = 8.dp).clickable(actionStartActivity(chatIntent(context, c))),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    AvatarBubble(c, 32)
                                    Spacer(GlanceModifier.width(10.dp))
                                    Text(c.title, maxLines = 1, modifier = GlanceModifier.defaultWeight(),
                                        style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = 14.sp,
                                            fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal))
                                    if (c.unread) Box(GlanceModifier.size(10.dp).cornerRadius(5.dp).background(GlanceTheme.colors.primary)) {}
                                }
                                Spacer(GlanceModifier.height(4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Quick DM / quick call: four people you talk to most recently, one tap to message (or ring) them. */
open class PeopleWidget(private val call: Boolean) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val convos = recentConvos(context, 4)
        provideContent {
            GlanceTheme {
                Column(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(GlanceTheme.colors.widgetBackground).padding(14.dp)) {
                    Header(if (call) "Quick call" else "Quick DM", if (call) R.drawable.mi_call_fill else R.drawable.mi_send_fill)
                    if (convos.isEmpty()) Empty(context)
                    Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        for (c in convos) {
                            Column(GlanceModifier.defaultWeight().clickable(actionStartActivity(chatIntent(context, c, call))),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    AvatarBubble(c, 48)
                                    if (call) Box(GlanceModifier.size(20.dp).cornerRadius(10.dp).background(GlanceTheme.colors.primary),
                                        contentAlignment = Alignment.Center) {
                                        Image(ImageProvider(R.drawable.mi_call_fill), null, GlanceModifier.size(12.dp))
                                    }
                                }
                                Spacer(GlanceModifier.height(4.dp))
                                Text(c.title, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp))
                            }
                        }
                    }
                }
            }
        }
    }
}

class QuickDmWidget : PeopleWidget(false)
class QuickCallWidget : PeopleWidget(true)

class RecentWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = RecentWidget() }
class QuickDmWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickDmWidget() }
class QuickCallWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickCallWidget() }

/** Refreshes every 12Cord widget (after the app goes to the background, or a background check). */
object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @JvmStatic
    fun refresh(context: Context) {
        val c = context.applicationContext
        scope.launch {
            runCatching {
                RecentWidget().updateAll(c)
                QuickDmWidget().updateAll(c)
                QuickCallWidget().updateAll(c)
            }
        }
    }
}
