package ru.school93.diary.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import ru.school93.diary.MainActivity
import ru.school93.diary.R
import ru.school93.diary.ui.ThemePrefs

class QuickNextHwWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            updateSingle(context, appWidgetManager, widgetId, appWidgetManager.getAppWidgetOptions(widgetId))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateSingle(context, appWidgetManager, appWidgetId, newOptions)
    }

    private fun updateSingle(
        context: Context,
        mgr: AppWidgetManager,
        widgetId: Int,
        options: Bundle?
    ) {
        val colors = ThemePrefs.resolveWidgetColors(context)
        val views = RemoteViews(context.packageName, R.layout.widget_quick_next_hw)
        views.setInt(R.id.widget_quick_hw_bg_fill, "setColorFilter", colors.primaryContainer)
        views.setInt(R.id.widget_quick_hw_bg_stroke, "setColorFilter", colors.primaryBorderTint)

        val minW = (options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 56).coerceAtLeast(40)
        val minH = (options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 56).coerceAtLeast(40)
        views.setImageViewBitmap(
            R.id.widget_quick_hw_icon,
            renderContentBitmap(context, minW, minH, colors.onPrimaryContainer)
        )

        val clickIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_NEXT_HW, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            widgetId + 6500,
            clickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_quick_hw_root, pending)
        mgr.updateAppWidget(widgetId, views)
    }

    private fun renderContentBitmap(
        context: Context,
        dpW: Int,
        dpH: Int,
        tintColor: Int
    ): Bitmap {
        val density = context.resources.displayMetrics.density.coerceIn(1.5f, 4f)
        val wPx = (dpW * density).toInt().coerceIn(96, 900)
        val hPx = (dpH * density).toInt().coerceIn(96, 900)
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val typeface = runCatching { ResourcesCompat.getFont(context, R.font.manrope_bold) }.getOrNull()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            textAlign = Paint.Align.CENTER
            if (typeface != null) this.typeface = typeface
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val minSide = minOf(wPx, hPx).toFloat()
        val isCompactSquare = wPx < hPx * 1.45f
        if (isCompactSquare) {
            val iconSize = (minSide * 0.44f).coerceIn(28f, 180f)
            val textSize = (minSide * 0.22f).coerceIn(16f, 84f)
            textPaint.textSize = textSize
            val gap = minSide * 0.06f
            val totalH = iconSize + gap + textSize
            val topY = (hPx - totalH) * 0.5f

            drawPostAddIcon(canvas, strokePaint, wPx * 0.5f, topY + iconSize * 0.5f, iconSize)
            canvas.drawText(
                "ДЗ",
                wPx * 0.5f,
                topY + iconSize + gap + textSize * 0.85f,
                textPaint
            )
        } else {
            val iconSize = (minSide * 0.42f).coerceIn(28f, 160f)
            val textSize = (minSide * 0.26f).coerceIn(18f, 88f)
            textPaint.textSize = textSize
            textPaint.textAlign = Paint.Align.LEFT
            val label = "ДЗ"
            val textW = textPaint.measureText(label)
            val gap = iconSize * 0.28f
            val totalW = iconSize + gap + textW
            val startX = (wPx - totalW) * 0.5f

            drawPostAddIcon(canvas, strokePaint, startX + iconSize * 0.5f, hPx * 0.5f, iconSize)
            val fm = textPaint.fontMetrics
            val baseline = hPx * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(label, startX + iconSize + gap, baseline, textPaint)
        }
        return bmp
    }

    private fun drawPostAddIcon(
        canvas: Canvas,
        paint: Paint,
        cx: Float,
        cy: Float,
        size: Float
    ) {
        val u = size / 24f
        paint.strokeWidth = (2.1f * u).coerceAtLeast(2f)

        val l = cx - 8f * u
        val t = cy - 9f * u
        val r = cx + 6f * u
        val b = cy + 9f * u

        // Page outline with cut top-right corner for "+"
        val docPath = Path().apply {
            moveTo(cx + 1.5f * u, t)
            lineTo(l + 2f * u, t)
            quadTo(l, t, l, t + 2f * u)
            lineTo(l, b - 2f * u)
            quadTo(l, b, l + 2f * u, b)
            lineTo(r - 2f * u, b)
            quadTo(r, b, r, b - 2f * u)
            lineTo(r, cy - 1.5f * u)
        }
        canvas.drawPath(docPath, paint)

        // Note lines
        canvas.drawLine(l + 3.2f * u, cy - 1.5f * u, r - 3.2f * u, cy - 1.5f * u, paint)
        canvas.drawLine(l + 3.2f * u, cy + 2.5f * u, r - 3.2f * u, cy + 2.5f * u, paint)

        // "+" badge top-right
        val px = cx + 6.5f * u
        val py = cy - 6.5f * u
        val arm = 3.2f * u
        canvas.drawLine(px - arm, py, px + arm, py, paint)
        canvas.drawLine(px, py - arm, px, py + arm, paint)
    }
}
