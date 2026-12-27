package com.tokit.hyperwidgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.RemoteViews
import kotlin.math.roundToInt

object WidgetPreviewLoader {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun clear() {
        cache.evictAll()
    }

    fun loadPreviewBitmap(context: Context, uriString: String): Bitmap? {
        cache.get(uriString)?.let { if (!it.isRecycled) return it }

        if (!uriString.startsWith(WidgetCatalog.PREVIEW_SCHEME)) return null
        val rest = uriString.removePrefix(WidgetCatalog.PREVIEW_SCHEME)
        val parts = rest.split("/")
        if (parts.size < 2) return null
        val pkg = parts[0]
        val cls = parts[1]
        val spanX = parts.getOrNull(2)?.toIntOrNull() ?: 2
        val spanY = parts.getOrNull(3)?.toIntOrNull() ?: 2

        val info = WidgetCatalog.findProvider(context, pkg, cls) ?: return null
        val dm = context.resources.displayMetrics
        val cellPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 84f, dm).roundToInt()
        val targetW = (spanX * cellPx).coerceIn(220, 960)
        val targetH = (spanY * cellPx).coerceIn(140, 960)

        val bmp = tryGeneratedPreview(context, info, targetW, targetH)
            ?: tryLegacyPreviewImage(context, info, targetW, targetH)
            ?: tryLayoutSnapshot(context, info, targetW, targetH)
            ?: renderAppIconFallback(context, pkg, info, targetW, targetH)

        if (bmp != null) {
            cache.put(uriString, bmp)
        }
        return bmp
    }

    private fun tryGeneratedPreview(
        context: Context,
        info: android.appwidget.AppWidgetProviderInfo,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        if (Build.VERSION.SDK_INT < 35) return null
        return try {
            val rv: RemoteViews? = if ((info.generatedPreviewCategories and 1) != 0) {
                AppWidgetManager.getInstance(context).getWidgetPreview(info.provider, info.profile, 1)
            } else null
            if (rv != null) {
                val pkgCtx = context.createPackageContext(
                    info.provider.packageName,
                    Context.CONTEXT_IGNORE_SECURITY or Context.CONTEXT_INCLUDE_CODE
                )
                val v = rv.apply(pkgCtx, null)
                renderViewToBitmap(v, targetW, targetH)
            } else null
        } catch (t: Throwable) {
            Logger.w("getWidgetPreview failed for ${info.provider}: ${t.message}")
            null
        }
    }

    private fun tryLegacyPreviewImage(
        context: Context,
        info: android.appwidget.AppWidgetProviderInfo,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        return try {
            val d: Drawable = info.loadPreviewImage(context, context.resources.displayMetrics.densityDpi)
                ?: return null
            drawableToBitmap(d, targetW, targetH)
        } catch (_: Throwable) {
            null
        }
    }

    private fun tryLayoutSnapshot(
        context: Context,
        info: android.appwidget.AppWidgetProviderInfo,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        val layoutId = if (info.previewLayout != 0) info.previewLayout else info.initialLayout
        if (layoutId == 0) return null
        return try {
            val pkgCtx = context.createPackageContext(info.provider.packageName, Context.CONTEXT_IGNORE_SECURITY)
            val view = LayoutInflater.from(pkgCtx).inflate(layoutId, null, false)
            renderViewToBitmap(view, targetW, targetH)
        } catch (_: Throwable) {
            null
        }
    }

    private fun renderViewToBitmap(view: View, w: Int, h: Int): Bitmap? {
        return try {
            val ws = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY)
            val hs = View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            view.measure(ws, hs)
            view.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            view.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawableToBitmap(d: Drawable, maxW: Int, maxH: Int): Bitmap? {
        return try {
            val iw = d.intrinsicWidth.takeIf { it > 0 } ?: maxW
            val ih = d.intrinsicHeight.takeIf { it > 0 } ?: maxH
            val scale = minOf(maxW.toFloat() / iw, maxH.toFloat() / ih, 2f)
            val w = (iw * scale).roundToInt().coerceAtLeast(1)
            val h = (ih * scale).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            d.setBounds(0, 0, w, h)
            d.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun renderAppIconFallback(
        context: Context,
        pkg: String,
        info: android.appwidget.AppWidgetProviderInfo,
        w: Int,
        h: Int
    ): Bitmap? {
        return try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.argb(220, 42, 44, 52)
            canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 32f, 32f, paint)

            val icon = context.packageManager.getApplicationIcon(pkg)
            val iconSize = (minOf(w, h) * 0.44f).roundToInt().coerceAtLeast(48)
            val left = (w - iconSize) / 2
            val top = (h - iconSize) / 2
            icon.setBounds(left, top, left + iconSize, top + iconSize)
            icon.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    @Suppress("unused")
    fun parsePkgFromIconUri(uri: String): String? {
        if (!uri.startsWith(WidgetCatalog.LOCAL_ICON_SCHEME)) return null
        return uri.removePrefix(WidgetCatalog.LOCAL_ICON_SCHEME).takeIf { it.isNotBlank() }
    }

    @Suppress("unused")
    fun safeUri(str: String): Uri? = try {
        Uri.parse(str)
    } catch (_: Throwable) {
        null
    }
}
