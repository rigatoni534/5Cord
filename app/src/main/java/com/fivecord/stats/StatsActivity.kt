package com.fivecord.stats

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.fivecord.R
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.GroupPosition
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.kit.ShapeIcon
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.SwitchRow
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.glassOn
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.kit.swipeRightToLeave
import java.text.DateFormat
import java.util.Calendar

/**
 * Your 12Cord in numbers: big expressive tiles for messages, call time and uploads, a week of
 * messages as springy bars, then everything else as a grouped list. All counted on this phone.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
class StatsActivity : TwelveActivity() {
    @Composable
    override fun Content() {
        @Suppress("UNUSED_VARIABLE") val v = Stats.version.intValue
        val scheme = MaterialTheme.colorScheme
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection).swipeRightToLeave { finish(); overridePendingTransition(0, 0) },
            containerColor = if (glassOn) Color.Transparent else scheme.surface,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text("Your stats") },
                    subtitle = { Text(sinceLine()) },
                    navigationIcon = { IconButton(onClick = { finish() }) { Sym(R.drawable.mi_arrow_back) } },
                    actions = {
                        IconButton(onClick = {
                            Overlay.sheet(this@StatsActivity, "Usage stats", listOf(SheetItem("Reset all stats", R.drawable.mi_delete, danger = true))) {
                                Stats.reset(this@StatsActivity)
                            }
                        }) { Sym(R.drawable.mi_more_vert) }
                    },
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                )
            },
        ) { pad ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 32.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Hero(Modifier.weight(1f), R.drawable.mi_send, MaterialShapes.Cookie9Sided, "%,d".format(Stats.get(Stats.MESSAGES)), "messages sent",
                            scheme.primaryContainer, scheme.onPrimaryContainer)
                        Hero(Modifier.weight(1f), R.drawable.mi_call, MaterialShapes.Clover4Leaf, Stats.duration(Stats.get(Stats.CALL_MS)), "in calls",
                            scheme.tertiaryContainer, scheme.onTertiaryContainer)
                    }
                    Spacer(Modifier.height(12.dp))
                    Hero(Modifier.fillMaxWidth(), R.drawable.mi_upload, MaterialShapes.SoftBurst, Stats.bytes(Stats.get(Stats.BYTES)),
                        "uploaded in ${"%,d".format(Stats.get(Stats.FILES))} files", scheme.secondaryContainer, scheme.onSecondaryContainer)
                    Spacer(Modifier.height(20.dp))
                    Week()
                    Spacer(Modifier.height(20.dp))
                }
                val rows = listOf(
                    Triple(R.drawable.mi_keyboard, "Characters typed", "%,d".format(Stats.get(Stats.CHARS))),
                    Triple(R.drawable.mi_add_reaction, "Reactions added", "%,d".format(Stats.get(Stats.REACTIONS))),
                    Triple(R.drawable.mi_call, "Calls", "%,d".format(Stats.get(Stats.CALLS))),
                    Triple(R.drawable.mi_timer, "Time in 12Cord", Stats.duration(Stats.get(Stats.APP_MS))),
                    Triple(R.drawable.mi_open_in_new, "Times opened", "%,d".format(Stats.get(Stats.OPENS))),
                    Triple(R.drawable.mi_calendar_month, "Days used", "%,d".format(Stats.daysActive())),
                    Triple(R.drawable.mi_today, "Messages today", "%,d".format(Stats.today(Stats.MESSAGES))),
                )
                items(rows.size) { i ->
                    val (icon, label, value) = rows[i]
                    Group(positionOf(i, rows.size)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Sym(icon, tint = scheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(value, style = MaterialTheme.typography.titleMedium, color = scheme.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(GroupGap))
                }
                item {
                    Spacer(Modifier.height(20.dp))
                    SwitchRow(GroupPosition.Single, "Keep usage stats", "Counted only on this phone; nothing is sent anywhere.",
                        R.drawable.mi_insights, Stats.enabled()) { Stats.setEnabled(this@StatsActivity, it) }
                }
            }
        }
    }

    private fun sinceLine(): String {
        val s = Stats.since()
        return if (s == 0L) "Counting starts now" else "Since " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(s)
    }

    @Composable
    private fun Hero(modifier: Modifier, @DrawableRes icon: Int, shape: RoundedPolygon, value: String, label: String, bg: Color, fg: Color) {
        Column(modifier.clip(RoundedCornerShape(28.dp)).background(bg).padding(20.dp)) {
            ShapeIcon(icon, shape, size = 44.dp, container = fg, content = bg)
            Spacer(Modifier.height(16.dp))
            Text(value, style = MaterialTheme.typography.headlineMediumEmphasized, color = fg, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.8f))
        }
    }

    /** The last seven days of messages as bars that spring up. */
    @Composable
    private fun Week() {
        val scheme = MaterialTheme.colorScheme
        val days = remember(Stats.version.intValue) { Stats.lastDays(Stats.MESSAGES, 7) }
        val max = (days.maxOrNull() ?: 0L).coerceAtLeast(1L)
        val names = remember {
            val c = Calendar.getInstance(); c.add(Calendar.DAY_OF_YEAR, -6)
            List(7) { val n = c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.NARROW_FORMAT, java.util.Locale.getDefault()) ?: ""; c.add(Calendar.DAY_OF_YEAR, 1); n }
        }
        Group(GroupPosition.Single) {
            Text("This week", style = MaterialTheme.typography.titleMedium)
            Text("Messages sent each day", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                days.forEachIndexed { i, n ->
                    val target = n.toFloat() / max
                    val h by animateFloatAsState(target, MaterialTheme.motionScheme.slowSpatialSpec(), label = "bar$i")
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        if (n > 0) Text(n.toString(), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        Box(Modifier.fillMaxWidth().fillMaxHeight((0.04f + 0.8f * h).coerceIn(0.04f, 0.84f))
                            .clip(RoundedCornerShape(12.dp)).background(if (i == 6) scheme.primary else scheme.primaryContainer))
                        Spacer(Modifier.height(6.dp))
                        Text(names[i], style = MaterialTheme.typography.labelMedium, color = if (i == 6) scheme.primary else scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
