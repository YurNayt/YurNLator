package com.winlator.cmod.ui.settings

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.uiStr

object AboutComposeDialog {
    @JvmStatic
    fun show(context: Context) {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        val dialog = ComponentDialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ComposeView(context).apply {
            setContent {
                WinZOverlayTheme { AboutContent(version, dialog::dismiss) }
            }
        })
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.5f)
        }
        dialog.show()
    }
}

@Composable
private fun AboutContent(version: String?, onClose: () -> Unit) {
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
        SettingsCard {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("YurNLator", style = MaterialTheme.typography.headlineSmall)
                        version?.let {
                            Text(
                                "${uiStr(R.string.version)} $it",
                                modifier = Modifier.heightIn(min = 40.dp)
                                    .padding(vertical = 9.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    AndroidView(
                        modifier = Modifier.size(56.dp),
                        factory = { context ->
                            ImageView(context).apply {
                                contentDescription = "YurNLator"
                                setImageResource(R.mipmap.ic_launcher)
                            }
                        }
                    )
                }
                AboutLinks("""<a href="https://github.com/YurNayt/YurNLator">github.com/YurNayt/YurNLator</a>""")
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(uiStr(R.string.credits_and_third_party_apps), style = MaterialTheme.typography.titleSmall)
                    AboutLinks(creditsHtml)
                    Text(uiStr(R.string.glibc_exp_edition), style = MaterialTheme.typography.titleSmall)
                    AboutLinks("""longjunyu2's <a href="https://github.com/longjunyu2/winlator/tree/use-glibc-instead-of-proot">(GLIBC Fork)</a>""")
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) {
                    Text(uiStr(R.string.l_qm_close))
                }
            }
        }
    }
}

@Composable
private fun AboutLinks(html: String) {
    val linkColor = MaterialTheme.colorScheme.primary
    val text = remember(html, linkColor) {
        AnnotatedString.fromHtml(
            html,
            linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        )
    }
    androidx.compose.material3.Text(text, style = MaterialTheme.typography.bodyMedium)
}

private val creditsHtml = """
    Winlator by brunodev85 (<a href="https://github.com/brunodev85/winlator">github.com/brunodev85/winlator</a>)<br />
    Winlator CMOD by coffincolors (<a href="https://github.com/coffincolors/winlator">github.com/coffincolors/winlator</a>)<br />
    Winlator Ludashi by StevenMX, pipetto-crypto (<a href="https://github.com/StevenMXZ/Winlator-Ludashi">Fork</a>, <a href="https://github.com/Pipetto-crypto/winlator">Fork</a>)<br />
    Bannerlator by The412Banner (<a href="https://github.com/The412Banner/bannerlator">github.com/The412Banner/bannerlator</a>)<br />
    GameNative (<a href="https://github.com/utkarshdalal/GameNative">github.com/utkarshdalal/GameNative</a>)<br />
    Big Picture Mode Music by<br />
    Dale Melvin Blevens III (Fumer)<br />
    ---<br />
    Termux Package(<a href="https://github.com/termux/termux-packages">github.com/termux/termux-package</a>)<br />
    Wine (<a href="https://www.winehq.org">winehq.org</a>)<br />
    Box64 (<a href="https://github.com/ptitSeb/box64">github.com/ptitSeb/box64</a>)<br />
    Mesa (Turnip/Zink/Wrapper) (<a href="https://github.com/xMeM/mesa/tree/wrapper">github.com/xMeM/mesa</a>)<br />
    DXVK (<a href="https://github.com/doitsujin/dxvk">github.com/doitsujin/dxvk</a>)<br />
    VKD3D (<a href="https://gitlab.winehq.org/wine/vkd3d">gitlab.winehq.org/wine/vkd3d</a>)<br />
    D8VK (<a href="https://github.com/AlpyneDreams/d8vk">github.com/AlpyneDreams/d8vk</a>)<br />
    CNC DDraw (<a href="https://github.com/FunkyFr3sh/cnc-ddraw">github.com/FunkyFr3sh/cnc-ddraw</a>)<br />
    dxwrapper (<a href="https://github.com/elishacloud/dxwrapper">github.com/elishacloud/dxwrapper</a>)<br />
    FEX-Emu (<a href="https://github.com/FEX-Emu/FEX">github.com/FEX-Emu/FEX</a>)<br />
    libadrenotools (<a href="https://github.com/bylaws/libadrenotools">github.com/bylaws/libadrenotools</a>)
""".trimIndent()
