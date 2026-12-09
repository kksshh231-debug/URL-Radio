/*
 * WidgetImages.kt
 * The pictures a widget draws itself, and the cover it has to fetch first
 *
 * A launcher view cannot use the app's Compose theme, so every colour the widget shows is
 * painted here: the circular play / stop button in the theme's accent colour, the small
 * icons (previous, next, heart) in the theme's text colours, and - for a podcast - the
 * cover, downloaded once and kept in the app's cache so the next update needs no network.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.core.content.ContextCompat
import com.jamal2367.urlradio.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/* Small shapes drawn into bitmaps, sized in dp. */
object WidgetImages {

    private val tag: String = WidgetImages::class.java.simpleName

    /* One dp-to-px per update is plenty; the density never changes within a widget update */
    private fun px(context: Context, dp: Int): Int =
        (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)


    /*
     * The round play / stop button: a wash of the accent colour with the icon on top. The wash
     * is the same 33% the app's mini player uses, so the widget's button and the player's
     * button are the same button in two places.
     */
    fun playButton(
        context: Context,
        iconRes: Int,
        colors: WidgetColors,
        isPlaying: Boolean,
        sizeDp: Int,
    ): Bitmap {
        val size: Int = px(context, sizeDp)
        val bitmap: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val wash: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(colors.accent, WASH_ALPHA)
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, wash)
        drawIcon(context, canvas, if (isPlaying) R.drawable.ic_widget_stop_24dp else iconRes, colors.accent, size, ICON_IN_BUTTON)
        return bitmap
    }


    /* A lone icon (previous, next, heart) on a transparent square; fill leaves room around it */
    fun icon(context: Context, iconRes: Int, color: Int, sizeDp: Int, fill: Float = 1f): Bitmap {
        val size: Int = px(context, sizeDp)
        val bitmap: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawIcon(context, Canvas(bitmap), iconRes, color, size, fill)
        return bitmap
    }


    private fun drawIcon(context: Context, canvas: Canvas, iconRes: Int, color: Int, size: Int, fill: Float) {
        val drawable: Drawable = ContextCompat.getDrawable(context, iconRes) ?: return
        drawable.setTint(color)
        val iconSize: Int = (size * fill).toInt()
        val inset: Int = (size - iconSize) / 2
        drawable.setBounds(inset, inset, inset + iconSize, inset + iconSize)
        drawable.draw(canvas)
    }


    /* How much of the button the icon fills, and how strong its wash is (33% of 255) */
    private const val ICON_IN_BUTTON: Float = 0.5f
    private const val WASH_ALPHA: Int = 85


    /* A logo the app stores on the device: decoded at the size the widget shows it, centre-cropped */
    fun localLogo(context: Context, image: String, sizePx: Int): Bitmap? = try {
        val uri = android.net.Uri.parse(image)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?.let { square(it, sizePx) }
    } catch (e: Exception) {
        Log.w(tag, "Unable to load the widget logo: $e")
        null
    }


    /* Scales a picture into a square tile, cropping the longer side rather than stretching it */
    private fun square(source: Bitmap, sizePx: Int): Bitmap {
        val edge: Int = minOf(source.width, source.height).coerceAtLeast(1)
        val left: Int = (source.width - edge) / 2
        val top: Int = (source.height - edge) / 2
        val square: Bitmap = Bitmap.createBitmap(source, left, top, edge, edge)
        if (square === source) {
            return Bitmap.createScaledBitmap(source, sizePx, sizePx, true)
        }
        val scaled: Bitmap = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        square.recycle()
        return scaled
    }


    /* Draws a downloaded cover into the square tile, cropping rather than stretching it */
    private fun drawCover(source: Bitmap, sizePx: Int): Bitmap {
        val bitmap: Bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val edge: Int = minOf(source.width, source.height).coerceAtLeast(1)
        val sourceRect = Rect(
            (source.width - edge) / 2,
            (source.height - edge) / 2,
            (source.width + edge) / 2,
            (source.height + edge) / 2,
        )
        Canvas(bitmap).drawBitmap(source, sourceRect, RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        return bitmap
    }


    /*
     * A podcast cover is a picture on the internet, and a widget update must not wait for one.
     * The first update draws the default image and asks for the cover in the background; once
     * it has arrived the widgets redraw themselves (the callback). The file is kept in the
     * app's cache, so a later update - or a restarted phone - draws it without a network.
     */
    object Cover {

        private val tag: String = Cover::class.java.simpleName
        private const val FOLDER: String = "widget-covers"
        private const val KEEP: Int = 8
        private const val CONNECT_TIMEOUT_MS: Int = 5000
        private const val READ_TIMEOUT_MS: Int = 8000

        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "widget-cover").apply { isDaemon = true }
        }
        private val memory = ConcurrentHashMap<String, Bitmap>()
        private val pending: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

        fun isRemote(image: String): Boolean =
            image.startsWith("http://", ignoreCase = true) || image.startsWith("https://", ignoreCase = true)

        /* The cover already on this device, or null while it still has to be fetched */
        fun cached(context: Context, image: String, sizePx: Int): Bitmap? {
            memory[image]?.let { return it }
            val file: File = file(context, image)
            if (!file.exists()) return null
            val decoded: Bitmap = try {
                BitmapFactory.decodeFile(file.absolutePath) ?: return null
            } catch (e: Exception) {
                Log.w(tag, "Unable to read a cached cover: $e")
                return null
            }
            val cover: Bitmap = drawCover(decoded, sizePx)
            memory[image] = cover
            return cover
        }

        /* Fetches a cover that is not on the device yet, then calls onReady on the main thread */
        fun fetch(context: Context, image: String, sizePx: Int, onReady: () -> Unit) {
            if (!pending.add(image)) return
            val application: Context = context.applicationContext
            executor.execute {
                try {
                    val source: Bitmap = download(image) ?: return@execute
                    write(application, image, source)
                    memory[image] = drawCover(source, sizePx)
                    onReady()
                } catch (e: Exception) {
                    Log.w(tag, "Unable to fetch a cover: $e")
                } finally {
                    pending.remove(image)
                }
            }
        }


        private fun download(image: String): Bitmap? {
            val connection: HttpURLConnection = (URL(image).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "URLRadio-widget")
            }
            return try {
                if (connection.responseCode !in 200..299) return null
                connection.inputStream.use { stream ->
                    val bytes: ByteArray = stream.readBytes()
                    if (bytes.size > MAX_BYTES) return null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            } finally {
                connection.disconnect()
            }
        }

        private fun write(context: Context, image: String, source: Bitmap) {
            val folder: File = folder(context).apply { mkdirs() }
            // keep the folder small: a few covers are all a home screen can show
            folder.listFiles()?.sortedBy { it.lastModified() }?.dropLast(KEEP - 1)?.forEach { it.delete() }
            try {
                file(context, image).outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (e: Exception) {
                Log.w(tag, "Unable to cache a cover: $e")
            }
        }

        private fun folder(context: Context): File = File(context.cacheDir, FOLDER)

        private fun file(context: Context, image: String): File =
            File(folder(context), "${image.hashCode().toUInt().toString(16)}.img")

        /* 4 MB is far more than any cover needs - a guard against a wrong address */
        private const val MAX_BYTES: Int = 4 * 1024 * 1024
    }
}
