package com.winlator.cmod.store

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.winlator.cmod.R
import com.winlator.cmod.store.epic.EpicLibraryScreen
import com.winlator.cmod.store.steam.JobLine
import com.winlator.cmod.store.steam.SteamInstaller
import com.winlator.cmod.store.steam.SteamLibraryScreen
import com.winlator.cmod.ui.Motion
import com.winlator.cmod.ui.MotionKind
import com.winlator.cmod.ui.bottomNavigationContentInset
import com.winlator.cmod.ui.theme.ThemedText as Text
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.theme.appearanceBorder
import com.winlator.cmod.ui.theme.appearanceSurfaceEffect
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

class StoresFragment : Fragment() {
    private var selected by mutableStateOf<Store?>(null)

    fun isPicker() = selected == null

    fun handleBack(): Boolean {
        if (selected == null) return false
        selected = null
        return true
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, saved: Bundle?): View =
        ComposeView(requireContext()).apply { setContent { WinZTheme { StoresScreen(selected) { selected = it } } } }

    override fun onResume() {
        super.onResume()
        (activity as? androidx.appcompat.app.AppCompatActivity)?.supportActionBar?.title = uiStr(R.string.l_st_stores)
    }
}

@Composable
private fun StoresScreen(store: Store?, select: (Store?) -> Unit) {
    val context = LocalContext.current
    BackHandler(enabled = store != null) { select(null) }
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val activity = context as? com.winlator.cmod.MainActivity
    if (landscape) com.winlator.cmod.ui.KeepLandscapeChromeHidden(activity)
    DisposableEffect(activity, landscape) {
        if (!landscape) activity?.setMainToolbarVisible(false)
        onDispose { if (!landscape) activity?.setMainToolbarVisible(true) }
    }
    AnimatedContent(store, Modifier.fillMaxSize(), transitionSpec = {
        val direction = if (targetState == null) -1 else 1
        slideInHorizontally(Motion.tween(MotionKind.TAB_IN)) { it * direction } togetherWith
            slideOutHorizontally(Motion.tween(MotionKind.TAB_OUT)) { -it * direction }
    }, label = "Store") { selected ->
        if (selected == null) {
            StorePicker { select(it) }
        } else {
            StoreTheme(selected) {
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { select(null) }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.l_lib_back))
                        }
                        Text(selected.title, style = MaterialTheme.typography.titleMedium)
                    }
                    when (selected) {
                        Store.STEAM -> SteamLibraryScreen(Modifier.weight(1f))
                        Store.EPIC -> EpicLibraryScreen(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun StorePicker(onPick: (Store) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp + bottomNavigationContentInset()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(uiStr(R.string.l_st_stores), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(uiStr(R.string.l_st_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StoreCard(Store.STEAM, "Steam", uiStr(R.string.l_st_steam_desc), Color(0xFF1B2838), Color(0xFF66C0F4)) { onPick(Store.STEAM) }
        StoreCard(Store.EPIC, "Epic Games Store", uiStr(R.string.l_st_epic_desc), Color(0xFF121212), Color(0xFFF5F5F5)) { onPick(Store.EPIC) }
    }
}

@Composable
private fun StoreCard(store: Store, title: String, desc: String, bg: Color, accent: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = bg, modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(MaterialTheme.shapes.medium), border = appearanceBorder(null)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            StoreIcon(store, 52.dp, accent)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(desc, color = Color.White.copy(alpha = .72f), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun CreateAccountLink(store: Store) {
    val context = LocalContext.current
    TextButton(onClick = {
        val url = when (store) {
            Store.STEAM -> "https://store.steampowered.com/join/"
            Store.EPIC -> "https://www.epicgames.com/id/register"
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, uiStr(R.string.l_pre_no_browser_to_open_the_link), android.widget.Toast.LENGTH_SHORT).show()
        }
    }) { Text(uiStr(R.string.store_create_account)) }
}

@Composable
internal fun StoreGameRow(title: String, artwork: String?, detail: String, installed: Boolean,
                         job: SteamInstaller.Job?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val cover = rememberArtwork(artwork)
    Surface(modifier = Modifier.fillMaxWidth().appearanceSurfaceEffect(shape).clip(shape).clickable(onClick = onClick),
        color = colors.surface, shape = shape, border = appearanceBorder(BorderStroke(1.dp, colors.outlineVariant))) {
        Box {
            cover?.let { Image(it.asImageBitmap(), null, Modifier.matchParentSize().alpha(.36f), contentScale = ContentScale.Crop) }
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                listOf(colors.surface.copy(alpha = .3f), colors.surface.copy(alpha = .96f), colors.surface))))
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.widthIn(max = 380.dp).fillMaxWidth(.36f).aspectRatio(2f).clip(MaterialTheme.shapes.small).background(colors.surfaceVariant)) {
                    cover?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (job != null && job.phase != SteamInstaller.Phase.DONE) JobLine(job)
                    else {
                        if (detail.isNotBlank()) Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (installed) Text(uiStr(R.string.l_sts_installed), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    }
                }
            }
        }
    }
}

/**
 * The stores' own icons, taken from their sites (the site icon, else Google's copy of it) and kept
 * in files/store_icons so they show offline too. Until then the store's first letter.
 */
internal object StoreIcons {
    // Sharp copies of the stores' logos (Wikimedia renders them as PNG at any size); the site icon as a fallback.
    private val urls = mapOf(
        Store.STEAM to listOf("https://commons.wikimedia.org/wiki/Special:FilePath/Steam_icon_logo.svg?width=256",
            "https://www.google.com/s2/favicons?domain=store.steampowered.com&sz=256"),
        Store.EPIC to listOf("https://commons.wikimedia.org/wiki/Special:FilePath/Epic_Games_logo.svg?width=256",
            "https://www.google.com/s2/favicons?domain=store.epicgames.com&sz=256"),
    )
    private val memory = HashMap<Store, Bitmap>()

    fun cached(store: Store): Bitmap? = synchronized(memory) { memory[store] }

    fun load(context: android.content.Context, store: Store): Bitmap? {
        cached(store)?.let { return it }
        val file = java.io.File(context.filesDir, "store_icons2/${store.name}.png")
        var bmp = if (file.isFile) BitmapFactory.decodeFile(file.path) else null
        if (bmp == null) {
            var best: Pair<ByteArray, Bitmap>? = null
            for (u in urls[store].orEmpty()) {
                val bytes = runCatching {
                    StoreNet.client.newCall(Request.Builder().url(u).header("User-Agent", "YurNLator/1.0 (Android; github.com/YurNayt/YurNLator)").build())
                        .execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
                }.getOrNull() ?: continue
                val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                if (best == null || b.width > best.second.width) best = bytes to b
                if (b.width >= 128) break
            }
            best?.let { (bytes, b) ->
                runCatching { file.parentFile?.mkdirs(); file.writeBytes(bytes) }
                bmp = b
            }
        }
        bmp?.let { synchronized(memory) { memory[store] = it } }
        return bmp
    }
}

@Composable
internal fun StoreIcon(store: Store, size: androidx.compose.ui.unit.Dp, accent: Color) {
    val context = LocalContext.current
    val bitmap by produceState(StoreIcons.cached(store), store) {
        if (value == null) value = withContext(Dispatchers.IO) { StoreIcons.load(context, store) }
    }
    val shape = RoundedCornerShape(size * 0.26f)
    val b = bitmap
    if (b != null) {
        Box(Modifier.size(size).background(Color.White.copy(alpha = .92f), shape), contentAlignment = Alignment.Center) {
            Image(b.asImageBitmap(), store.title, Modifier.size(size * 0.8f), contentScale = ContentScale.Fit)
        }
    } else {
        Box(Modifier.size(size).background(accent.copy(alpha = .16f), shape), contentAlignment = Alignment.Center) {
            Text(store.title.take(1), color = accent, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** Pictures of the stores, cached in memory (a few dozen headers). */
internal object ImageCache {
    val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(url: String): Bitmap? {
        memory.get(url)?.let { return it }
        val bytes = runCatching {
            StoreNet.client.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        }.getOrNull() ?: return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 480) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        memory.put(url, bmp)
        return bmp
    }
}

@Composable
private fun rememberArtwork(url: String?): Bitmap? = androidx.compose.runtime.key(url) {
    val bitmap by produceState<Bitmap?>(url?.let { ImageCache.memory.get(it) }, url) {
        if (url != null && value == null) value = withContext(Dispatchers.IO) { ImageCache.load(url) }
    }
    bitmap
}

@Composable
internal fun RemoteImage(url: String?, modifier: Modifier) {
    val bitmap = rememberArtwork(url)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
