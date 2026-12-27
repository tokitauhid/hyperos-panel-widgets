package com.tokit.hyperwidgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.util.TypedValue
import java.text.Collator
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class ThirdPartyWidgetEntry(
    val info: AppWidgetProviderInfo,
    val pkg: String,
    val className: String,
    val appName: String,
    val appVersionCode: Int,
    val appVersionName: String,
    val widgetTitle: String,
    val spanX: Int,
    val spanY: Int,
    val style: Int,
    val previewUri: String
)

data class ThirdPartyAppEntry(
    val pkg: String,
    val appName: String,
    val appVersionCode: Int,
    val appVersionName: String,
    val appIcon: Drawable?,
    val widgets: List<ThirdPartyWidgetEntry>
)

object WidgetCatalog {
    const val PREVIEW_SCHEME = "hyperpanel-preview://"
    const val LOCAL_ICON_SCHEME = "hyperpanel-icon://"
    const val IMPL_CODE_PREFIX = "hpw:"
    const val ABILITY_CODE = "hyperpanel_widget"

    private const val PA_PACKAGE = "com.miui.personalassistant"
    private const val SELF_PACKAGE = "com.tokit.hyperwidgets"
    private const val MIUI_WIDGET_KEY = "miuiWidget"

    private data class GridMetrics(
        val cellWidthPx: Int,
        val cellHeightPx: Int,
        val cellPaddingPx: Int,
        val compactGrid: Boolean
    )

    private fun readGridMetrics(context: Context, cl: ClassLoader): GridMetrics {
        val dm = context.resources.displayMetrics
        val defaultCell = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 80f, dm).roundToInt()
        val defaultPad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, dm).roundToInt()

        val cellW = (ReflectionUtil.getStaticFieldValue(cl, "i6.a", "a") as? Int)?.takeIf { it > 0 } ?: defaultCell
        val cellH = (ReflectionUtil.getStaticFieldValue(cl, "i6.a", "b") as? Int)?.takeIf { it > 0 } ?: cellW
        val pad = (ReflectionUtil.getStaticFieldValue(cl, "i6.a", "f") as? Int)?.takeIf { it >= 0 } ?: defaultPad
        val compact = try {
            val sCls = cl.loadClass("com.miui.personalassistant.utils.s")
            val bMethod = ReflectionUtil.findMethod(sCls, "B")
            (bMethod?.invoke(null) as? Boolean) ?: false
        } catch (_: Throwable) {
            false
        }
        return GridMetrics(cellW, cellH, pad, compact)
    }

    fun isCompactGrid(cl: ClassLoader): Boolean {
        return try {
            val sCls = cl.loadClass("com.miui.personalassistant.utils.s")
            val bMethod = ReflectionUtil.findMethod(sCls, "B")
            (bMethod?.invoke(null) as? Boolean) ?: false
        } catch (_: Throwable) {
            false
        }
    }

    fun spanToStyle(spanX: Int, spanY: Int, compact: Boolean): Int {
        if (compact) {
            return when (spanX to spanY) {
                1 to 1 -> 1
                2 to 1 -> 2
                1 to 2 -> 5
                2 to 2 -> 4
                4 to 1 -> 3
                4 to 2 -> 8
                else -> 2
            }
        }
        return when (spanX to spanY) {
            1 to 1 -> 9
            2 to 1 -> 6
            1 to 2 -> 5
            2 to 2 -> 1
            4 to 1 -> 3
            2 to 3 -> 7
            4 to 2 -> 2
            4 to 4 -> 4
            else -> {
                when {
                    spanX >= 3 && spanY >= 3 -> 4
                    spanX >= 3 && spanY == 2 -> 2
                    spanX >= 3 && spanY == 1 -> 3
                    spanX == 2 && spanY >= 3 -> 7
                    spanX == 2 && spanY >= 2 -> 1
                    spanX == 2 && spanY == 1 -> 6
                    spanX == 1 && spanY >= 2 -> 5
                    else -> 1
                }
            }
        }
    }

    private fun pxToSpan(px: Int, cellPx: Int, padPx: Int, maxSpan: Int): Int {
        if (px <= 0) return 1
        val effective = px + padPx * 2
        val raw = ceil(effective.toDouble() / cellPx.toDouble()).toInt()
        return raw.coerceIn(1, maxSpan)
    }

    private fun computeSpanAndStyle(
        info: AppWidgetProviderInfo,
        metrics: GridMetrics
    ): Triple<Int, Int, Int> {
        val dm = android.content.res.Resources.getSystem().displayMetrics
        val maxCols = 4
        val maxRows = 4

        val minSpanX = if (info.targetCellWidth > 0) {
            info.targetCellWidth.coerceIn(1, maxCols)
        } else {
            pxToSpan(info.minWidth, metrics.cellWidthPx, metrics.cellPaddingPx, maxCols)
        }
        val minSpanY = if (info.targetCellHeight > 0) {
            info.targetCellHeight.coerceIn(1, maxRows)
        } else {
            pxToSpan(info.minHeight, metrics.cellHeightPx, metrics.cellPaddingPx, maxRows)
        }

        // Snap to PA's exact supported styles
        val supported = if (metrics.compactGrid) {
            listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 4 to 1, 4 to 2)
        } else {
            listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 4 to 1, 2 to 3, 4 to 2, 4 to 4)
        }

        val chosen = supported.firstOrNull { (sx, sy) -> sx >= minSpanX && sy >= minSpanY }
            ?: supported.minByOrNull { (sx, sy) ->
                val dx = max(0, minSpanX - sx)
                val dy = max(0, minSpanY - sy)
                dx * 10 + dy * 10 + (sx * sy)
            }
            ?: (2 to 2)

        val style = spanToStyle(chosen.first, chosen.second, metrics.compactGrid)
        // Prefer PA CardSpanUtil.b style mapping when available
        val mapped = style
        val _ignored = dm
        return Triple(chosen.first, chosen.second, mapped)
    }

    fun isStandardThirdPartyWidget(context: Context, info: AppWidgetProviderInfo): Boolean {
        val cn = info.provider ?: return false
        val pkg = cn.packageName
        if (pkg == PA_PACKAGE || pkg == SELF_PACKAGE) return false

        // Skip widgets hidden from pickers
        if ((info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0) {
            return false
        }

        // Skip MIUI-native widgets (already handled by PA's built-in picker/server)
        try {
            val ai = context.packageManager.getReceiverInfo(cn, PackageManager.GET_META_DATA)
            val meta = ai.metaData
            if (meta != null && meta.getBoolean(MIUI_WIDGET_KEY, false)) {
                return false
            }
        } catch (_: Throwable) {
            // Keep if metadata lookup fails
        }

        // IMPORTANT: Do NOT filter out info.configure != null!
        // We auto-launch WidgetConfigBridgeActivity after add.
        return true
    }

    fun getAllApps(
        context: Context,
        cl: ClassLoader
    ): List<ThirdPartyAppEntry> {
        val awm = AppWidgetManager.getInstance(context) ?: return emptyList()
        val pm = context.packageManager
        val metrics = readGridMetrics(context, cl)

        val providers = try {
            awm.getInstalledProvidersForProfile(Process.myUserHandle()) ?: emptyList()
        } catch (t: Throwable) {
            Logger.e("getInstalledProvidersForProfile failed", t)
            emptyList()
        }

        val byPkg = LinkedHashMap<String, MutableList<ThirdPartyWidgetEntry>>()
        val appMetaCache = HashMap<String, Triple<String, Int, String>>()
        val iconCache = HashMap<String, Drawable?>()

        for (info in providers) {
            if (!isStandardThirdPartyWidget(context, info)) continue
            val cn = info.provider ?: continue
            val pkg = cn.packageName

            val meta = appMetaCache.getOrPut(pkg) {
                try {
                    val pi = pm.getPackageInfo(pkg, 0)
                    val ai = pi.applicationInfo
                    val label = ai?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                    @Suppress("DEPRECATION")
                    val vc = pi.longVersionCode.toInt()
                    val vn = pi.versionName ?: ""
                    Triple(label, vc, vn)
                } catch (_: Throwable) {
                    Triple(pkg, 0, "")
                }
            }

            val (spanX, spanY, style) = computeSpanAndStyle(info, metrics)

            val widgetTitle = try {
                info.loadLabel(pm)?.takeIf { it.isNotBlank() } ?: cn.shortClassName
            } catch (_: Throwable) {
                cn.shortClassName
            }

            val entry = ThirdPartyWidgetEntry(
                info = info,
                pkg = pkg,
                className = cn.className,
                appName = meta.first,
                appVersionCode = meta.second,
                appVersionName = meta.third,
                widgetTitle = widgetTitle,
                spanX = spanX,
                spanY = spanY,
                style = style,
                previewUri = "$PREVIEW_SCHEME$pkg/${cn.className}/$spanX/$spanY"
            )
            byPkg.getOrPut(pkg) { ArrayList() }.add(entry)
        }

        val collator = Collator.getInstance(Locale.getDefault())
        return byPkg.entries.map { (pkg, widgets) ->
            val meta = appMetaCache[pkg] ?: Triple(pkg, 0, "")
            val icon = iconCache.getOrPut(pkg) {
                try {
                    pm.getApplicationIcon(pkg)
                } catch (_: Throwable) {
                    null
                }
            }
            val sortedWidgets = widgets.sortedWith { a, b ->
                val c = collator.compare(a.widgetTitle, b.widgetTitle)
                if (c != 0) c else a.className.compareTo(b.className)
            }
            ThirdPartyAppEntry(
                pkg = pkg,
                appName = meta.first,
                appVersionCode = meta.second,
                appVersionName = meta.third,
                appIcon = icon,
                widgets = sortedWidgets
            )
        }.sortedWith { a, b ->
            collator.compare(a.appName, b.appName)
        }
    }

    fun getApp(context: Context, cl: ClassLoader, pkg: String): ThirdPartyAppEntry? {
        return getAllApps(context, cl).firstOrNull { it.pkg == pkg }
    }

    fun findProvider(context: Context, pkg: String, className: String): AppWidgetProviderInfo? {
        val awm = AppWidgetManager.getInstance(context) ?: return null
        val target = ComponentName(pkg, className)
        return try {
            awm.getInstalledProvidersForProfile(Process.myUserHandle())
                ?.firstOrNull { it.provider == target }
        } catch (_: Throwable) {
            null
        }
    }

    fun isLocalProviderInstalled(context: Context, pkg: String, cl: ClassLoader): Boolean {
        return getApp(context, cl, pkg) != null
    }

    fun createPickerListAppData(cl: ClassLoader, app: ThirdPartyAppEntry): Any? {
        return try {
            val cls = cl.loadClass("com.miui.personalassistant.picker.business.list.bean.PickerListAppData")
            val ctor = ReflectionUtil.findCtor(
                cls,
                String::class.java,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType!!,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType!!,
                String::class.java,
                Drawable::class.java,
                Int::class.javaPrimitiveType!!
            ) ?: return null
            ctor.newInstance(
                "1",
                app.pkg,
                app.appName,
                app.appVersionCode,
                app.appVersionName,
                "$LOCAL_ICON_SCHEME${app.pkg}",
                app.widgets.size,
                app.appName,
                app.appIcon,
                0
            )
        } catch (t: Throwable) {
            Logger.e("createPickerListAppData failed for ${app.pkg}", t)
            null
        }
    }

    fun createDetailWrapper(context: Context, cl: ClassLoader, app: ThirdPartyAppEntry): Any? {
        return try {
            val widgetCls = cl.loadClass("com.miui.personalassistant.picker.business.detail.bean.PickerDetailResponseWidget")
            val respCls = cl.loadClass("com.miui.personalassistant.picker.business.detail.bean.PickerDetailResponse")
            val wrapperCls = cl.loadClass("com.miui.personalassistant.picker.business.detail.bean.PickerDetailResponseWrapper")
            val tipCls = cl.loadClass("com.miui.personalassistant.picker.business.detail.bean.PickerDetailTipStr")
            val superAppCls = cl.loadClass("com.miui.personalassistant.picker.business.detail.bean.PickerDetailSupperAppInfo")
            val mamlCls = cl.loadClass("com.miui.personalassistant.picker.business.detail.bean.PickerDetailResponseMaml")
            val drmCls = cl.loadClass("miui.drm.DrmManager\$DrmResult")

            val widgetCtor = ReflectionUtil.findCtor(
                widgetCls,
                String::class.java, // widgetProviderName
                String::class.java, // widgetTitle
                String::class.java, // desc
                String::class.java, // lightPreviewUrl
                String::class.java, // darkPreviewUrl
                Int::class.javaPrimitiveType!!, // sort
                Int::class.javaPrimitiveType!!, // appWidgetWidth
                Int::class.javaPrimitiveType!!, // appWidgetHeight
                List::class.java, // editConfig
                Int::class.javaPrimitiveType!!, // installStatus
                Boolean::class.javaPrimitiveType!!, // isIndependentProcessWidget
                Bundle::class.java // customEditOptions
            ) ?: return null

            val respCtor = ReflectionUtil.findCtor(
                respCls,
                String::class.java, // implUniqueCode
                String::class.java, // abilityCode
                Int::class.javaPrimitiveType!!, // implType
                Int::class.javaPrimitiveType!!, // style
                Int::class.javaPrimitiveType!!, // originStyle
                String::class.java, // appPackage
                String::class.java, // appIcon
                String::class.java, // appName
                String::class.java, // appInstalledVersionName
                Int::class.javaPrimitiveType!!, // appVersionCode
                String::class.java, // appDownloadUrl
                String::class.java, // appVersionName
                String::class.java, // appPublisherName
                String::class.java, // appPermissionUrl
                String::class.java, // appPrivacyUrl
                tipCls,
                superAppCls,
                widgetCls,
                mamlCls,
                java.lang.Long::class.java,
                drmCls
            ) ?: return null

            val tipCtor = ReflectionUtil.findCtor(tipCls, String::class.java, String::class.java)
            val emptyTip = tipCtor?.newInstance("", "") ?: return null

            val wrapperCtor = ReflectionUtil.findCtor(
                wrapperCls,
                List::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType!!,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                tipCls,
                ArrayList::class.java,
                Boolean::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                Drawable::class.java,
                Boolean::class.javaPrimitiveType!!,
                java.lang.Long::class.java,
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!
            ) ?: return null

            val responses = ArrayList<Any>()
            app.widgets.forEachIndexed { idx, w ->
                val implCode = "$IMPL_CODE_PREFIX${w.pkg}/${w.className}"
                val sizeDesc = "${w.spanX}×${w.spanY}"
                val hasConfigure = w.info.configure != null &&
                    (w.info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) == 0
                val desc = if (hasConfigure) "$sizeDesc • Setup on add" else sizeDesc

                val widgetObj = widgetCtor.newInstance(
                    w.className,
                    w.widgetTitle,
                    desc,
                    w.previewUri,
                    w.previewUri,
                    idx,
                    w.spanX,
                    w.spanY,
                    null,
                    1, // installStatus = installed
                    false, // isIndependentProcessWidget
                    null
                )

                val respObj = respCtor.newInstance(
                    implCode,
                    ABILITY_CODE,
                    1, // implType = AppWidget
                    w.style,
                    w.style,
                    w.pkg,
                    "$LOCAL_ICON_SCHEME${w.pkg}",
                    w.appName,
                    w.appVersionName,
                    w.appVersionCode,
                    "",
                    w.appVersionName,
                    "",
                    "",
                    "",
                    emptyTip,
                    null,
                    widgetObj,
                    null,
                    null,
                    null
                )
                // Ensure free/authorized
                ReflectionUtil.findMethod(respCls, "setPay", Boolean::class.javaPrimitiveType!!)?.invoke(respObj, false)
                ReflectionUtil.findMethod(respCls, "setBought", Boolean::class.javaPrimitiveType!!)?.invoke(respObj, true)
                ReflectionUtil.findMethod(respCls, "setAuthorityPass", Boolean::class.javaPrimitiveType!!)?.invoke(respObj, true)
                responses.add(respObj)
            }

            wrapperCtor.newInstance(
                responses,
                app.pkg,
                "$LOCAL_ICON_SCHEME${app.pkg}",
                app.appName,
                app.appVersionCode,
                app.appVersionName,
                "",
                "",
                "",
                "",
                emptyTip,
                ArrayList<String>(),
                false,
                0, // responseCode = 0 (success)
                app.appIcon,
                false, // isPay = false
                null,
                true, // isBought = true
                false // useAppIcon = false (so PA uses localAppIcon Drawable!)
            )
        } catch (t: Throwable) {
            Logger.e("createDetailWrapper failed for ${app.pkg}", t)
            null
        }
    }
}
