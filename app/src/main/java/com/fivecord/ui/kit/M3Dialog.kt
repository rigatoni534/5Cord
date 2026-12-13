@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fivecord.ui.kit

import android.content.Context
import android.content.DialogInterface
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The Material 3 Expressive dialog for code written against android.app.AlertDialog: the same
 * Builder calls (title, message, items, single / multi choice, a custom view, three buttons),
 * drawn by Compose so it matches every other dialog in 12Cord.
 *
 * [getButton] returns a stand-in Button: setEnabled / setOnClickListener on it work as with
 * AlertDialog (a click listener set there replaces the default "run and dismiss").
 */
class M3Dialog private constructor(private val b: Builder) : DialogInterface {
    private var window: OverlayWindow? = null
    private var shown = false
    private val checked = mutableStateListOf<Boolean>().apply { b.multi?.let { addAll(it.toList()) } }
    private var single by mutableIntStateOf(b.singleChecked)
    private val buttons = HashMap<Int, StandInButton>()
    private var dismissed = false

    /** A Button that only carries state for the Compose button drawn in its place. */
    inner class StandInButton(ctx: Context, val which: Int) : Button(ctx) {
        var on by mutableStateOf(true)
        var custom: View.OnClickListener? = null
        override fun setEnabled(enabled: Boolean) { super.setEnabled(enabled); on = enabled }
        override fun setOnClickListener(l: View.OnClickListener?) { custom = l }
        override fun performClick(): Boolean { click(which); return true }
    }

    fun getButton(which: Int): Button = buttons.getOrPut(which) { StandInButton(b.context, which) }

    /** For a multi-choice list (what AlertDialog's ListView.setItemChecked did). */
    fun setItemChecked(index: Int, on: Boolean) { if (index in checked.indices) checked[index] = on }

    fun isShowing() = shown && !dismissed

    fun show(): M3Dialog {
        if (shown) return this
        shown = true
        window = Overlay.show(b.context) { close -> Content(close) }.also { w ->
            w.setOnDismissListener {
                if (!dismissed) { dismissed = true; b.onDismiss?.onDismiss(this) }
            }
        }
        b.onShow?.onShow(this)
        lastShown = this
        return this
    }

    override fun dismiss() { window?.dismiss() }
    override fun cancel() { b.onCancel?.onCancel(this); dismiss() }

    private fun click(which: Int) {
        val btn = buttons[which]
        if (btn != null && !btn.on) return
        val custom = btn?.custom
        if (custom != null) { custom.onClick(btn); return }
        val l = when (which) {
            DialogInterface.BUTTON_POSITIVE -> b.positive?.second
            DialogInterface.BUTTON_NEGATIVE -> b.negative?.second
            else -> b.neutral?.second
        }
        dismiss()
        l?.onClick(this, which)
    }

    @Composable
    private fun Content(close: () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { if (b.cancelable) cancel() },
            icon = b.icon.takeIf { it != 0 }?.let { ic -> { ShapeIcon(ic, MaterialShapes.Cookie9Sided, size = 56.dp) } },
            title = b.title?.let { t -> { Text(t.toString(), style = MaterialTheme.typography.headlineSmallEmphasized) } },
            text = if (b.message == null && b.items == null && b.view == null) null else ({
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    b.message?.let { Text(it.toString(), style = MaterialTheme.typography.bodyMedium) }
                    b.items?.let { items -> ItemList(items) }
                    b.view?.let { v ->
                        AndroidView(factory = { (v.parent as? ViewGroup)?.removeView(v); v }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }),
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.neutral?.let { (t, _) -> DialogButton(t, DialogInterface.BUTTON_NEUTRAL, scheme.primary) }
                    b.negative?.let { (t, _) -> DialogButton(t, DialogInterface.BUTTON_NEGATIVE, scheme.primary) }
                    b.positive?.let { (t, _) ->
                        val danger = BottomSheetDanger.matches(t.toString())
                        DialogButton(t, DialogInterface.BUTTON_POSITIVE, if (danger) scheme.error else scheme.primary)
                    }
                    if (b.positive == null && b.negative == null && b.neutral == null && b.items != null && b.mode == Mode.Plain)
                        TextButton(onClick = { cancel() }) { Text("Cancel") }
                }
            },
        )
    }

    @Composable
    private fun DialogButton(text: CharSequence, which: Int, color: Color) {
        val btn = getButton(which) as StandInButton
        TextButton(onClick = { click(which) }, enabled = btn.on, modifier = Modifier.testTag(
            when (which) { DialogInterface.BUTTON_POSITIVE -> "dialog_positive"; DialogInterface.BUTTON_NEGATIVE -> "dialog_negative"; else -> "dialog_neutral" })) {
            Text(text.toString(), color = if (btn.on) color else Color.Unspecified)
        }
    }

    @Composable
    private fun ItemList(items: Array<out CharSequence>) {
        items.forEachIndexed { i, label ->
            val rowMod = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            when (b.mode) {
                Mode.Plain -> Group(positionOf(i, items.size), Modifier.testTag("dialog_item_$i"),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    onClick = { dismiss(); b.itemsListener?.onClick(this, i) }) {
                    Text(label.toString(), style = MaterialTheme.typography.bodyLarge)
                }
                Mode.Single -> Row(rowMod.selectable(single == i, role = Role.RadioButton) {
                    single = i
                    b.itemsListener?.onClick(this, i)
                }.padding(vertical = 10.dp, horizontal = 4.dp).testTag("dialog_item_$i"), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = single == i, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(label.toString(), style = MaterialTheme.typography.bodyLarge)
                }
                Mode.Multi -> Row(rowMod.toggleable(checked.getOrElse(i) { false }, role = Role.Checkbox) { on ->
                    if (i in checked.indices) checked[i] = on
                    b.multi?.let { if (i < it.size) it[i] = on }
                    b.multiListener?.onClick(this, i, on)
                }.padding(vertical = 10.dp, horizontal = 4.dp).testTag("dialog_item_$i"), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked.getOrElse(i) { false }, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text(label.toString(), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }

    enum class Mode { Plain, Single, Multi }

    /** The same calls as AlertDialog.Builder. */
    class Builder(val context: Context) {
        internal var title: CharSequence? = null
        internal var message: CharSequence? = null
        internal var icon = 0
        internal var view: View? = null
        internal var items: Array<out CharSequence>? = null
        internal var itemsListener: DialogInterface.OnClickListener? = null
        internal var mode = Mode.Plain
        internal var singleChecked = -1
        internal var multi: BooleanArray? = null
        internal var multiListener: DialogInterface.OnMultiChoiceClickListener? = null
        internal var positive: Pair<CharSequence, DialogInterface.OnClickListener?>? = null
        internal var negative: Pair<CharSequence, DialogInterface.OnClickListener?>? = null
        internal var neutral: Pair<CharSequence, DialogInterface.OnClickListener?>? = null
        internal var cancelable = true
        internal var onDismiss: DialogInterface.OnDismissListener? = null
        internal var onCancel: DialogInterface.OnCancelListener? = null
        internal var onShow: DialogInterface.OnShowListener? = null

        private fun str(id: Int) = context.getString(id)

        fun setTitle(t: CharSequence?) = apply { title = t }
        fun setTitle(id: Int) = apply { title = str(id) }
        fun setMessage(m: CharSequence?) = apply { message = m }
        fun setMessage(id: Int) = apply { message = str(id) }
        /** A Material Symbols icon (R.drawable.mi_*), shown in a cookie above the title. */
        fun setIcon(id: Int) = apply { icon = id }
        fun setView(v: View?) = apply { view = v }
        fun setItems(i: Array<out CharSequence>, l: DialogInterface.OnClickListener?) = apply { items = i; itemsListener = l; mode = Mode.Plain }
        fun setSingleChoiceItems(i: Array<out CharSequence>, checkedItem: Int, l: DialogInterface.OnClickListener?) =
            apply { items = i; singleChecked = checkedItem; itemsListener = l; mode = Mode.Single }
        fun setMultiChoiceItems(i: Array<out CharSequence>, checkedItems: BooleanArray?, l: DialogInterface.OnMultiChoiceClickListener?) =
            apply { items = i; multi = checkedItems ?: BooleanArray(i.size); multiListener = l; mode = Mode.Multi }
        fun setPositiveButton(t: CharSequence, l: DialogInterface.OnClickListener?) = apply { positive = t to l }
        fun setPositiveButton(id: Int, l: DialogInterface.OnClickListener?) = apply { positive = str(id) to l }
        fun setNegativeButton(t: CharSequence, l: DialogInterface.OnClickListener?) = apply { negative = t to l }
        fun setNegativeButton(id: Int, l: DialogInterface.OnClickListener?) = apply { negative = str(id) to l }
        fun setNeutralButton(t: CharSequence, l: DialogInterface.OnClickListener?) = apply { neutral = t to l }
        fun setNeutralButton(id: Int, l: DialogInterface.OnClickListener?) = apply { neutral = str(id) to l }
        fun setCancelable(c: Boolean) = apply { cancelable = c }
        fun setOnDismissListener(l: DialogInterface.OnDismissListener?) = apply { onDismiss = l }
        fun setOnCancelListener(l: DialogInterface.OnCancelListener?) = apply { onCancel = l }
        fun create(): M3Dialog = M3Dialog(this)
        fun show(): M3Dialog = create().show()
    }

    /** AlertDialog code sets this after create(). */
    fun setOnShowListener(l: DialogInterface.OnShowListener?) { b.onShow = l }
    fun setOnDismissListener(l: DialogInterface.OnDismissListener?) { b.onDismiss = l }
    fun setCanceledOnTouchOutside(c: Boolean) { b.cancelable = c }

    companion object {
        /** For tests: the dialog shown most recently. */
        @JvmField @Volatile var lastShown: M3Dialog? = null
        const val BUTTON_POSITIVE = DialogInterface.BUTTON_POSITIVE
        const val BUTTON_NEGATIVE = DialogInterface.BUTTON_NEGATIVE
        const val BUTTON_NEUTRAL = DialogInterface.BUTTON_NEUTRAL
    }
}

/** Destructive words: those actions are drawn in the error color. */
internal object BottomSheetDanger {
    fun matches(label: String): Boolean = com.fivecord.ui.BottomSheet.isDangerLabel(label)
}
