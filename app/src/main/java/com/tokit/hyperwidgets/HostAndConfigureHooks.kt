package com.tokit.hyperwidgets

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.FrameLayout
import android.widget.ScrollView
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

object HostAndConfigureHooks {
    private data class PendingConfig(
        val appWidgetId: Int,
        val itemInfoRef: WeakReference<Any>,
        val delegateRef: WeakReference<Any>,
        val hostViewRef: WeakReference<View>? = null
    )

    private val pendingConfigs = ConcurrentHashMap<Int, PendingConfig>()

    fun install(xposed: XposedInterface, cl: ClassLoader, app: Application?) {
        hookAutoConfigure(xposed, cl)
        hookConfigBridgeResult(xposed, cl)
        hookResponsiveSizing(xposed, cl)
        hookCornerClipping(xposed, cl)
        hookScrollPassThrough(xposed, cl)
    }

    private fun isNonMiuiWidgetItem(itemInfo: Any?): Boolean {
        if (itemInfo == null) return false
        if (itemInfo.javaClass.name != "com.miui.personalassistant.widget.iteminfo.AppWidgetItemInfo") {
            return false
        }
        val isMiui = ReflectionUtil.getFieldValue(itemInfo, "isMIUIWidget") as? Boolean ?: false
        return !isMiui
    }

    private fun needsConfigure(itemInfo: Any): Boolean {
        return try {
            val m = ReflectionUtil.findMethod(itemInfo.javaClass, "needsConfigure")
            (m?.invoke(itemInfo) as? Boolean) ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun hookAutoConfigure(xposed: XposedInterface, cl: ClassLoader) {
        val delegateCls = ReflectionUtil.findClass(cl, "yf.e") ?: return
        val itemInfoCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.widget.entity.ItemInfo"
        ) ?: return
        val bridgeCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.widget.WidgetConfigBridgeActivity"
        ) ?: return
        val buildIntent = ReflectionUtil.findMethod(
            bridgeCls,
            "a",
            Int::class.javaPrimitiveType!!,
            Context::class.java
        ) ?: return

        val addWidget = ReflectionUtil.findMethod(delegateCls, "addWidget", View::class.java, itemInfoCls)
        ReflectionUtil.hookSafe(xposed, addWidget, "yf.e.addWidget") { chain ->
            val delegate = chain.thisObject
            val itemInfo = chain.getArg(1)
            val res = chain.proceed()
            maybeLaunchConfigure(delegate, itemInfo, buildIntent)
            res
        }

        val insertWidget = ReflectionUtil.findMethod(
            delegateCls,
            "insertWidget",
            View::class.java,
            itemInfoCls,
            Int::class.javaPrimitiveType!!
        )
        ReflectionUtil.hookSafe(xposed, insertWidget, "yf.e.insertWidget") { chain ->
            val delegate = chain.thisObject
            val itemInfo = chain.getArg(1)
            val res = chain.proceed()
            maybeLaunchConfigure(delegate, itemInfo, buildIntent)
            res
        }
    }

    private fun maybeLaunchConfigure(delegate: Any?, itemInfo: Any?, buildIntent: java.lang.reflect.Method) {
        if (delegate == null || itemInfo == null) return
        if (!isNonMiuiWidgetItem(itemInfo)) return
        if (!needsConfigure(itemInfo)) return

        val appWidgetId = ReflectionUtil.getFieldValue(itemInfo, "appWidgetId") as? Int ?: -1
        if (appWidgetId <= 0) return

        val ctx = ReflectionUtil.getFieldValue(delegate, "a") as? Context ?: return
        pendingConfigs[appWidgetId] = PendingConfig(
            appWidgetId = appWidgetId,
            itemInfoRef = WeakReference(itemInfo),
            delegateRef = WeakReference(delegate)
        )
        try {
            val intent = buildIntent.invoke(null, appWidgetId, ctx) as? Intent ?: return
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            Logger.i("Launched WidgetConfigBridgeActivity for appWidgetId=$appWidgetId")
        } catch (t: Throwable) {
            pendingConfigs.remove(appWidgetId)
            Logger.e("Failed to launch configure activity for appWidgetId=$appWidgetId", t)
        }
    }

    private fun hookConfigBridgeResult(xposed: XposedInterface, cl: ClassLoader) {
        val bridgeCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.widget.WidgetConfigBridgeActivity"
        ) ?: return
        val onActivityResult = ReflectionUtil.findMethod(
            bridgeCls,
            "onActivityResult",
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Intent::class.java
        )
        ReflectionUtil.hookSafe(xposed, onActivityResult, "WidgetConfigBridgeActivity.onActivityResult") { chain ->
            val activity = chain.thisObject as? Activity
            val requestCode = chain.getArg(0) as? Int ?: -1
            val resultCode = chain.getArg(1) as? Int ?: Activity.RESULT_CANCELED

            if (requestCode == 100 && activity != null) {
                val appWidgetId = activity.intent?.getIntExtra("extra_appwidget_id", -1) ?: -1
                val pending = pendingConfigs.remove(appWidgetId)
                if (pending != null) {
                    if (resultCode != Activity.RESULT_OK) {
                        Logger.i("Configure cancelled for appWidgetId=$appWidgetId, cleaning up widget")
                        cleanupCancelledWidget(cl, activity.applicationContext, pending)
                    } else {
                        Logger.i("Configure OK for appWidgetId=$appWidgetId")
                        try {
                            val awm = AppWidgetManager.getInstance(activity.applicationContext)
                            val opts = awm.getAppWidgetOptions(appWidgetId)
                            if (opts != null) {
                                awm.updateAppWidgetOptions(appWidgetId, opts)
                            }
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            chain.proceed()
        }
    }

    private fun cleanupCancelledWidget(cl: ClassLoader, ctx: Context, pending: PendingConfig) {
        try {
            val itemInfo = pending.itemInfoRef.get()
            val delegate = pending.delegateRef.get()
            if (itemInfo != null && delegate != null) {
                // Remove from container & delete appWidgetId
                val container = ReflectionUtil.getFieldValue(delegate, "e")
                if (container != null) {
                    val removeList = ReflectionUtil.findMethod(container.javaClass, "removeWidget", List::class.java)
                    removeList?.invoke(container, listOf(itemInfo))
                }
                val cMethod = ReflectionUtil.findMethod(delegate.javaClass, "c", itemInfo.javaClass.superclass ?: itemInfo.javaClass)
                    ?: ReflectionUtil.findMethodByName(delegate.javaClass, "c", 1)
                cMethod?.invoke(delegate, itemInfo)

                // Delete DB row if present (Room DAO must run off main thread)
                val dbId = ReflectionUtil.getFieldValue(itemInfo, "id") as? Long
                if (dbId != null && dbId > 0) {
                    val repoCls = ReflectionUtil.findClass(
                        cl,
                        "com.miui.personalassistant.database.repository.WidgetRepository"
                    )
                    if (repoCls != null) {
                        val appCtx = XposedEntry.paAppContext ?: ctx.applicationContext
                        Thread {
                            try {
                                val ctor = ReflectionUtil.findCtor(repoCls, Context::class.java)
                                val repo = ctor?.newInstance(appCtx)
                                val del = ReflectionUtil.findMethod(repoCls, "deleteById", Long::class.javaPrimitiveType!!)
                                if (repo != null && del != null) {
                                    del.invoke(repo, dbId)
                                }
                            } catch (t: Throwable) {
                                Logger.w("WidgetRepository.deleteById failed for id=$dbId: ${t.message}")
                            }
                        }.start()
                    }
                }
            }
        } catch (t: Throwable) {
            Logger.e("cleanupCancelledWidget failed for id=${pending.appWidgetId}", t)
        }
    }

    private fun hookResponsiveSizing(xposed: XposedInterface, cl: ClassLoader) {
        // Fill host view nicely inside PA card container
        val prepareView = ReflectionUtil.findMethod(AppWidgetHostView::class.java, "prepareView", View::class.java)
        ReflectionUtil.hookSafe(xposed, prepareView, "AppWidgetHostView.prepareView") { chain ->
            val res = chain.proceed()
            val self = chain.thisObject
            val child = chain.getArg(0) as? View
            if (self != null && self.javaClass.name == "com.miui.personalassistant.core.view.WidgetHostView" && child != null) {
                val itemInfo = ReflectionUtil.findMethod(self.javaClass, "getItemInfo")?.invoke(self)
                if (isNonMiuiWidgetItem(itemInfo)) {
                    val lp = (child.layoutParams as? FrameLayout.LayoutParams)
                        ?: FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                    lp.gravity = Gravity.FILL
                    lp.setMargins(0, 0, 0, 0)
                    child.layoutParams = lp
                }
            }
            res
        }

        // Populate OPTION_APPWIDGET_SIZES so responsive Material You / Android 12+ widgets lay out cleanly
        val e1Cls = ReflectionUtil.findClass(cl, "com.miui.personalassistant.utils.e1") ?: return
        val hMethod = ReflectionUtil.findMethod(
            e1Cls,
            "h",
            Context::class.java,
            Bundle::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!
        )
        ReflectionUtil.hookSafe(xposed, hMethod, "e1.h") { chain ->
            val res = chain.proceed()
            val ctx = chain.getArg(0) as? Context ?: return@hookSafe res
            val options = chain.getArg(1) as? Bundle ?: return@hookSafe res
            val minW = options.getInt("appWidgetMinWidth", 0)
            val minH = options.getInt("appWidgetMinHeight", 0)
            if (minW > 0 && minH > 0) {
                val list = ArrayList<SizeF>(1)
                list.add(SizeF(minW.toFloat(), minH.toFloat()))
                options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, list)
            }
            val _ctx = ctx
            res
        }
    }

    private fun hookCornerClipping(xposed: XposedInterface, cl: ClassLoader) {
        val baseCardCls = ReflectionUtil.findClass(cl, "com.miui.personalassistant.core.view.BaseWidgetCardView")
            ?: return
        val clipMethod = ReflectionUtil.findMethod(baseCardCls, "clipChildCorner", View::class.java)
        ReflectionUtil.hookSafe(xposed, clipMethod, "BaseWidgetCardView.clipChildCorner") { chain ->
            val res = chain.proceed()
            val view = chain.getArg(0) as? View ?: return@hookSafe res
            if (view.javaClass.name == "com.miui.personalassistant.core.view.WidgetHostView") {
                val itemInfo = ReflectionUtil.findMethod(view.javaClass, "getItemInfo")?.invoke(view)
                if (isNonMiuiWidgetItem(itemInfo)) {
                    val radiusPx = computeCornerRadius(cl, view.context, itemInfo)
                    view.clipToOutline = true
                    view.outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, outline: Outline) {
                            outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
                        }
                    }
                }
            }
            res
        }
    }

    private fun computeCornerRadius(cl: ClassLoader, ctx: Context, itemInfo: Any?): Float {
        try {
            val sx = ReflectionUtil.getFieldValue(itemInfo, "spanX") as? Int ?: 2
            val sy = ReflectionUtil.getFieldValue(itemInfo, "spanY") as? Int ?: 2
            val i6a = cl.loadClass("i6.a")
            val r = ReflectionUtil.findMethod(i6a, "a", Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!)
                ?.invoke(null, sx, sy) as? Float
            if (r != null && r > 0f) return r
        } catch (_: Throwable) {
        }
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 26f, ctx.resources.displayMetrics)
    }

    private fun hookScrollPassThrough(xposed: XposedInterface, cl: ClassLoader) {
        // Targeted hook on PA BaseWidgetCardView.dispatchTouchEvent (NOT global ViewGroup.onInterceptTouchEvent)
        val baseCardCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.core.view.BaseWidgetCardView"
        ) ?: return
        val dispatchTouch = ReflectionUtil.findMethod(
            baseCardCls,
            "dispatchTouchEvent",
            MotionEvent::class.java
        )
        ReflectionUtil.hookSafe(xposed, dispatchTouch, "BaseWidgetCardView.dispatchTouchEvent") { chain ->
            val self = chain.thisObject as? ViewGroup
            val ev = chain.getArg(0) as? MotionEvent
            if (self != null && ev != null) {
                val itemInfo = ReflectionUtil.findMethod(self.javaClass, "getItemInfo")?.invoke(self)
                if (isNonMiuiWidgetItem(itemInfo)) {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                            if (hasScrollableChildAt(self, ev.x, ev.y)) {
                                self.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            self.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                }
            }
            chain.proceed()
        }
    }

    private fun hasScrollableChildAt(parent: ViewGroup, x: Float, y: Float): Boolean {
        for (i in parent.childCount - 1 downTo 0) {
            val child = parent.getChildAt(i) ?: continue
            if (child.visibility != View.VISIBLE) continue
            val cx = x - child.left
            val cy = y - child.top
            if (cx < 0f || cy < 0f || cx > child.width || cy > child.height) continue

            if (isVerticallyScrollable(child)) {
                return true
            }
            if (child is ViewGroup && hasScrollableChildAt(child, cx, cy)) {
                return true
            }
        }
        return false
    }

    private fun isVerticallyScrollable(view: View): Boolean {
        if (view is AbsListView || view is ScrollView) return true
        val name = view.javaClass.name
        if (name.contains("RecyclerView") || name.contains("NestedScrollView") || name.contains("ListView")) {
            return true
        }
        return view.canScrollVertically(1) || view.canScrollVertically(-1)
    }
}
