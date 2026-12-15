package com.winlator.cmod.ui.inputcontrols

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.winlator.cmod.R
import com.winlator.cmod.inputcontrols.ControlElement
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.widget.InputControlsView
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

object ControlIcons {
    private const val FIRST = 100
    private val symbols = intArrayOf(R.drawable.ic_fm_gamepad, R.drawable.ic_sidebar_keyboard,
        R.drawable.ui_ic_menu, R.drawable.ui_ic_back, R.drawable.ui_ic_m_play, R.drawable.ui_ic_m_pause,
        R.drawable.ui_ic_search, R.drawable.ui_ic_m_add, R.drawable.ic_settings, R.drawable.ic_sidebar_power)

    @JvmStatic fun symbol(context: Context, id: Int): Bitmap? {
        val drawable = context.getDrawable(symbols.getOrNull(id - FIRST) ?: return null) ?: return null
        return Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, 128, 128)
            drawable.draw(Canvas(it))
        }
    }

    private const val COLUMNS = 5
    private data class Tile(val id: Int = 0, val file: File? = null)
    private class Holder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        var loading: Job? = null
    }

    @JvmStatic fun bind(activity: AppCompatActivity, grid: RecyclerView, dir: File, controls: InputControlsView,
                        element: ControlElement, overrideIcon: java.util.function.IntConsumer) {
        val accent = WinlatorLegacyTheme.primary(activity)
        fun dp(n: Int) = (n * activity.resources.displayMetrics.density).roundToInt()
        val stock = symbols.indices.map { Tile(FIRST + it) } + activity.assets.list("inputcontrols/icons")
            .orEmpty().mapNotNull { it.substringBeforeLast('.').toIntOrNull() }.sorted().map { Tile(it) }
        val custom = dir.listFiles().orEmpty().filter {
            it.isFile && it.extension.equals("png", true) && !it.name.startsWith("override_")
        }.sortedByDescending { it.lastModified() }.map { Tile(file = it) }
        val tiles = if (custom.isEmpty()) stock else stock + Tile() + custom
        grid.layoutManager = GridLayoutManager(activity, COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (position == stock.size) COLUMNS else 1
            }
        }
        grid.setOnTouchListener { view, event ->
            view.parent.requestDisallowInterceptTouchEvent(event.actionMasked != android.view.MotionEvent.ACTION_UP &&
                event.actionMasked != android.view.MotionEvent.ACTION_CANCEL)
            false
        }
        grid.adapter = object : RecyclerView.Adapter<Holder>() {
            override fun getItemCount() = tiles.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(ImageView(activity).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { setMargins(dp(2),dp(2),dp(2),dp(2)) }
                setPadding(dp(10), dp(10), dp(10), dp(10))
                scaleType = ImageView.ScaleType.FIT_CENTER
            })
            override fun onViewRecycled(holder: Holder) { holder.loading?.cancel() }
            override fun onBindViewHolder(holder: Holder, position: Int) {
                val tile = tiles[position]
                val image = holder.image
                holder.loading?.cancel()
                image.setImageDrawable(null)
                image.clearColorFilter()
                image.setOnLongClickListener(null)
                image.setOnClickListener(null)
                image.background = null
                image.contentDescription = null
                image.layoutParams.height = dp(if (position == stock.size) 16 else 52)
                image.requestLayout()
                if (position == stock.size) return
                val path = tile.file?.absolutePath
                val selected = if (path == null) element.customIconPath == null && element.iconId.toInt() == tile.id
                    else element.customIconPath == path
                image.contentDescription = uiStr(R.string.icon) + " " + (tile.file?.name ?: tile.id)
                image.background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (selected) 0xff374557.toInt() else 0xff262e3b.toInt())
                    if (selected) setStroke(dp(2), accent)
                }
                if (path == null) {
                    image.setImageBitmap(controls.getIcon(tile.id.toByte()))
                    image.setColorFilter(if (selected) accent else 0xffdee7f5.toInt())
                    image.setOnLongClickListener { overrideIcon.accept(tile.id); true }
                } else {
                    holder.loading = activity.lifecycleScope.launch {
                        val bitmap = withContext(Dispatchers.IO) { thumbnail(path) }
                        image.setImageBitmap(bitmap)
                        if (bitmap != null && isDark(bitmap)) image.setColorFilter(0xffdee7f5.toInt())
                    }
                }
                image.setOnClickListener {
                    element.setCustomIconPath(path)
                    element.setIconId(tile.id)
                    controls.invalidate()
                    notifyDataSetChanged()
                }
            }
        }
        val selected = tiles.indexOfFirst { it.file?.absolutePath == element.customIconPath && it.id == element.iconId.toInt() }
        if (selected >= 0) grid.scrollToPosition(selected)
    }

    private fun isDark(bitmap: Bitmap): Boolean {
        var light = 0
        var count = 0
        for (x in 0 until bitmap.width step 5) for (y in 0 until bitmap.height step 5) {
            val pixel = bitmap.getPixel(x, y)
            if (pixel ushr 24 < 64) continue
            light += android.graphics.Color.red(pixel) + android.graphics.Color.green(pixel) + android.graphics.Color.blue(pixel)
            count++
        }
        return count > 0 && light / count < 180
    }

    private fun thumbnail(path: String): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth !in 1..8192 || opts.outHeight !in 1..8192) return null
        opts.inJustDecodeBounds = false
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 384) opts.inSampleSize *= 2
        return BitmapFactory.decodeFile(path, opts)
    }

    @JvmStatic fun importZip(activity: AppCompatActivity, uri: Uri, dir: File, refresh: Runnable) {
        activity.lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) {
                var imported = 0
                val temp = runCatching { File.createTempFile("icon", ".tmp", activity.cacheDir) }.getOrNull() ?: return@withContext 0
                try {
                    check(dir.isDirectory || dir.mkdirs())
                    ZipInputStream(checkNotNull(activity.contentResolver.openInputStream(uri)).buffered()).use { zip ->
                        val buffer = ByteArray(16384)
                        var total = 0L
                        repeat(512) {
                            ensureActive()
                            if (imported == 256) return@use
                            val entry = zip.nextEntry ?: return@use
                            var size = 0
                            temp.outputStream().use { out ->
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    total += n
                                    size += n
                                    if (total > 128L * 1024 * 1024) break
                                    if (size <= 8 * 1024 * 1024) out.write(buffer, 0, n)
                                }
                            }
                            if (total > 128L * 1024 * 1024) return@use
                            if (!entry.isDirectory && size in 1..8388608 && !entry.name.startsWith("__MACOSX/")) {
                                val bitmap = thumbnail(temp.path) ?: return@repeat
                                val dest = File.createTempFile("import_", ".png", dir)
                                try {
                                    dest.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                                    imported++
                                } catch (e: Exception) {
                                    dest.delete()
                                    throw e
                                } finally { bitmap.recycle() }
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { android.util.Log.w("ControlIcons", "Archive import stopped", e) }
                finally { temp.delete() }
                imported
            }
            Toast.makeText(activity, if (count > 0) uiStr(R.string.icons_imported, count)
                else uiStr(R.string.unable_to_set_icon), Toast.LENGTH_LONG).show()
            if (!activity.isFinishing) refresh.run()
        }
    }
}
