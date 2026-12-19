package com.winlator.cmod.ui.inputcontrols

import com.winlator.cmod.ui.theme.ThemedTextButton
import com.winlator.cmod.ui.theme.ThemedButton as Button
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.EditText
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme
import com.winlator.cmod.ui.uiStr
import kotlin.math.roundToInt

object EditorChoices {
    private fun field(context: Context, color: Int, stroke: Int = 0xff404b5b.toInt()) =
        GradientDrawable().apply {
            val density = context.resources.displayMetrics.density
            setColor(color)
            cornerRadius = 12f * density
            setStroke(density.roundToInt(), stroke)
        }

    @JvmStatic fun styleTextField(input: EditText) {
        val accent = WinlatorLegacyTheme.primary(input.context)
        val fill = 0xff262e3b.toInt()
        input.backgroundTintList = null
        input.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), field(input.context, fill, accent))
            addState(intArrayOf(), field(input.context, fill))
        }
        input.setTextColor(0xffedf2fa.toInt())
        input.setHintTextColor(0xffa4afbf.toInt())
    }

    @JvmStatic fun install(spinner: Spinner, names: Array<String>) {
        val context = spinner.context
        val accent = WinlatorLegacyTheme.primary(context)
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
        val arrow = requireNotNull(context.getDrawable(R.drawable.editor_chevron_down))
        spinner.background = LayerDrawable(arrayOf(field(context, 0xff262e3b.toInt()), arrow)).apply {
            setLayerGravity(1, Gravity.END or Gravity.CENTER_VERTICAL)
            setLayerInsetEnd(1, dp(10))
        }
        spinner.setPaddingRelative(dp(12), 0, dp(34), 0)
        spinner.setPopupBackgroundDrawable(field(context, 0xff1a202a.toInt()))
        spinner.dropDownWidth = dp(232)
        spinner.adapter = object : ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, names) {
            private fun row(position: Int, recycled: View?, dropdown: Boolean): TextView {
                val active = dropdown && spinner.selectedItemPosition == position
                return ((recycled as? TextView) ?: TextView(context)).apply {
                    textSize = 14f
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    minHeight = dp(if (dropdown) 46 else 38)
                    val pad = if (dropdown) dp(12) else 0
                    setPadding(pad, 0, pad, 0)
                    setTextColor(if (active) accent else 0xffedf2fa.toInt())
                    text = if (active) "✓  " + names[position] else names[position]
                }
            }
            override fun getView(position: Int, convertView: View?, parent: ViewGroup) = row(position, convertView, false)
            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup) = row(position, convertView, true)
        }
    }

    @JvmStatic fun show(context: Context, title: String, names: Array<String>, checked: BooleanArray?,
                        multiple: Boolean, accept: java.util.function.Consumer<IntArray>) {
        val dialog = ComponentDialog(context)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setContentView(ComposeView(context).apply {
            setContent {
                WinZOverlayTheme {
                    val selection = remember { names.indices.filter { checked?.get(it) == true }.toMutableStateList() }
                    Surface(shape = MaterialTheme.shapes.extraLarge) {
                        Column(Modifier.width(360.dp).padding(16.dp)) {
                            Text(title, style = MaterialTheme.typography.titleLarge)
                            LazyColumn(Modifier.weight(1f, fill = false).padding(vertical = 8.dp)) {
                                itemsIndexed(names) { index, name ->
                                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                        if (multiple) {
                                            if (!selection.remove(index)) selection.add(index)
                                        } else {
                                            dialog.dismiss()
                                            accept.accept(intArrayOf(index))
                                        }
                                    }) {
                                        Text(name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                                        if (index in selection) Icon(Icons.Outlined.Check, null)
                                    }
                                }
                            }
                            Row(Modifier.align(Alignment.End)) {
                                ThemedTextButton(onClick = dialog::dismiss) { Text(uiStr(R.string.cancel)) }
                                if (multiple) Button(enabled = selection.isNotEmpty(), onClick = {
                                    dialog.dismiss()
                                    accept.accept(selection.sorted().toIntArray())
                                }) { Text(uiStr(R.string.layout_save)) }
                            }
                        }
                    }
                }
            }
        })
        dialog.show()
    }
}
