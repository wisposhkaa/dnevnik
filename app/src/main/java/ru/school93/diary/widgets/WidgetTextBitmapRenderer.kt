package ru.school93.diary.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

object WidgetTextBitmapRenderer {
    private val typefaceCache = ConcurrentHashMap<Int, Typeface>()

    private fun getFont(context: Context, @FontRes fontResId: Int): Typeface? =
        typefaceCache[fontResId] ?: runCatching {
            ResourcesCompat.getFont(context, fontResId)?.also { typefaceCache[fontResId] = it }
        }.getOrNull()

    /**
     * Renders [text] using app's bundled [fontResId] (Manrope) into a tightly cropped Bitmap
     * with matching density so `wrap_content` ImageViews display exact sp/dp size while keeping
     * RemoteViews IPC payloads minimal.
     */
    fun renderTextBitmap(
        context: Context,
        text: String,
        textSizeSp: Float,
        color: Int,
        @FontRes fontResId: Int,
        maxWidthDp: Int = 280
    ): Bitmap {
        val dm = context.resources.displayMetrics
        val renderScale = dm.scaledDensity.coerceIn(1.5f, 2.5f)
        val safeText = text.ifEmpty { " " }

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            this.textSize = textSizeSp * renderScale
            getFont(context, fontResId)?.let { this.typeface = it }
        }

        val maxWpx = (maxWidthDp * renderScale).coerceAtLeast(32f)
        val ellipsized = TextUtils.ellipsize(safeText, paint, maxWpx, TextUtils.TruncateAt.END).toString()
        val textW = ceil(paint.measureText(ellipsized).toDouble()).toInt().coerceAtLeast(2)

        val fm = paint.fontMetrics
        val textH = ceil((fm.descent - fm.ascent).toDouble()).toInt().coerceAtLeast(2)
        val padX = 2
        val padY = 2

        val bmp = Bitmap.createBitmap(textW + padX * 2, textH + padY * 2, Bitmap.Config.ARGB_8888)
        bmp.density = (renderScale * DisplayMetrics.DENSITY_DEFAULT).toInt().coerceAtLeast(DisplayMetrics.DENSITY_MEDIUM)

        val canvas = Canvas(bmp)
        canvas.drawText(ellipsized, padX.toFloat(), padY - fm.ascent, paint)
        return bmp
    }
}
