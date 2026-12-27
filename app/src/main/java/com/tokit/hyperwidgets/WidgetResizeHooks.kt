package com.tokit.hyperwidgets

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.libxposed.api.XposedInterface

object WidgetResizeHooks {
    private const val MENU_ID_RESIZE = 0x7f7f0101
    private const val RESIZE_OVERLAY_TAG = "hyperpanel_resize_overlay"
    private const val MIN_SPAN_X = 1
    private const val MAX_SPAN_X = 4
    private const val MIN_SPAN_Y = 1
    private const val MAX_SPAN_Y = 5

    private const val SHORTCUT_MENU_CLASS = "com.miui.personalassistant.homepage.shortcut.k"
    private const val MENU_BUILDER_CLASS = "miuix.appcompat.internal.view.menu.d"
    private const val WIDGET_CARD_CLASS = "com.miui.personalassistant.core.view.WidgetCardView"
    private const val CELL_LAYOUT_CLASS = "com.miui.personalassistant.homepage.cell.view.CellLayout"
    private const val APP_WIDGET_INFO_CLASS = "com.miui.personalassistant.widget.iteminfo.AppWidgetItemInfo"

    private val PRESET_ROWS = listOf(
        listOf(2 to 1, 2 to 2, 2 to 3, 2 to 4),
        listOf(4 to 1, 4 to 2, 4 to 3, 4 to 4)
    )

    fun install(xposed: XposedInterface, cl: ClassLoader) {
        val menuCls = ReflectionUtil.findClass(cl, SHORTCUT_MENU_CLASS)
        if (menuCls == null) {
            Logger.w("WidgetResizeHooks: $SHORTCUT_MENU_CLASS not found")
            return
        }
        val widgetCardIface = ReflectionUtil.findClass(cl, "b6.d")
        val menuBuilderCls = ReflectionUtil.findClass(cl, MENU_BUILDER_CLASS)
        if (widgetCardIface == null || menuBuilderCls == null) {
            Logger.w("WidgetResizeHooks: b6.d or $MENU_BUILDER_CLASS not found")
            return
        }

        val configureVis = ReflectionUtil.findMethod(menuCls, "a", widgetCardIface, menuBuilderCls)
        ReflectionUtil.hookSafe(xposed, configureVis, "HyperWidgetMenu.a") { chain ->
            val res = chain.proceed()
            val menuController = chain.thisObject ?: return@hookSafe res
            val cardObj = chain.getArg(0)
            val menuBuilder = chain.getArg(1) ?: return@hookSafe res
            try {
                updateResizeMenuItem(menuController, cardObj, menuBuilder)
            } catch (t: Throwable) {
                Logger.e("updateResizeMenuItem failed", t)
            }
            res
        }

        val onMenuItemClick = ReflectionUtil.findMethod(menuCls, "d", MenuItem::class.java)
        ReflectionUtil.hookSafe(xposed, onMenuItemClick, "HyperWidgetMenu.d") { chain ->
            val menuItem = chain.getArg(0) as? MenuItem
            if (menuItem?.itemId == MENU_ID_RESIZE) {
                val menuController = chain.thisObject
                try {
                    val oVar = ReflectionUtil.getFieldValue(menuController, "c")
                    val cardView = ReflectionUtil.getFieldValue(oVar, "a") as? View
                    val itemInfo = oVar?.let {
                        ReflectionUtil.findMethod(it.javaClass, "a")?.invoke(it)
                    }
                    if (cardView != null && itemInfo != null) {
                        cardView.post {
                            try {
                                showResizeOverlay(cl, cardView, itemInfo)
                            } catch (t: Throwable) {
                                Logger.e("showResizeOverlay failed", t)
                            }
                        }
                    } else {
                        Logger.w("Resize clicked but cardView or itemInfo was null")
                    }
                } catch (t: Throwable) {
                    Logger.e("Handling Resize menu click failed", t)
                }
                // Return early without calling k.d to prevent Resources$NotFoundException in tracker
                return@hookSafe null
            }
            chain.proceed()
        }
        Logger.i("WidgetResizeHooks installed")
    }

    private fun isResizablePanelThirdPartyCard(cardObj: Any?): Boolean {
        val view = cardObj as? View ?: return false
        if (view.javaClass.name != WIDGET_CARD_CLASS) return false
        val parent = view.parent as? ViewGroup ?: return false
        if (parent.javaClass.name != CELL_LAYOUT_CLASS) return false
        val itemInfo = ReflectionUtil.findMethod(view.javaClass, "getItemInfo")?.invoke(view) ?: return false
        if (itemInfo.javaClass.name != APP_WIDGET_INFO_CLASS) return false
        val isMiui = ReflectionUtil.getFieldValue(itemInfo, "isMIUIWidget") as? Boolean ?: false
        if (isMiui) return false
        val stackId = ReflectionUtil.getFieldValue(itemInfo, "stackId") as? Int ?: -1
        return stackId == -1
    }

    private fun updateResizeMenuItem(menuController: Any, cardObj: Any?, menuBuilder: Any) {
        val canResize = isResizablePanelThirdPartyCard(cardObj)
        val findItem = ReflectionUtil.findMethod(
            menuBuilder.javaClass,
            "findItem",
            Int::class.javaPrimitiveType!!
        )
        val existing = findItem?.invoke(menuBuilder, MENU_ID_RESIZE) as? MenuItem
        if (existing != null) {
            existing.isVisible = canResize
            return
        }
        if (!canResize) return

        val ctx = (ReflectionUtil.getFieldValue(menuController, "a") as? Context)
            ?: (cardObj as? View)?.context
            ?: return
        val groupId = ctx.resources.getIdentifier("pa_menu_group_normal", "id", ctx.packageName)
        val addMethod = ReflectionUtil.findMethod(
            menuBuilder.javaClass,
            "add",
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            CharSequence::class.java
        ) ?: return
        val item = addMethod.invoke(menuBuilder, groupId, MENU_ID_RESIZE, 0, "Resize") as? MenuItem ?: return
        item.icon = createResizeIconDrawable(ctx)
        item.isVisible = true
    }

    private fun createResizeIconDrawable(ctx: Context): Drawable {
        val dm = ctx.resources.displayMetrics
        val defaultSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 22f, dm).toInt()
        val sizeId = ctx.resources.getIdentifier("pa_hyper_widget_menu_icon_size", "dimen", ctx.packageName)
        val iconSize = if (sizeId != 0) {
            ctx.resources.getDimensionPixelSize(sizeId).takeIf { it > 0 } ?: defaultSize
        } else {
            defaultSize
        }

        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val colorId = ctx.resources.getIdentifier("pa_widget_menu_icon_color", "color", ctx.packageName)
        val tintColor = if (colorId != 0) {
            try {
                ctx.getColor(colorId)
            } catch (_: Throwable) {
                if (night) Color.argb(230, 255, 255, 255) else Color.argb(220, 20, 20, 24)
            }
        } else {
            if (night) Color.argb(230, 255, 255, 255) else Color.argb(220, 20, 20, 24)
        }

        return object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tintColor
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.8f, dm)
            }

            override fun draw(canvas: Canvas) {
                val b = bounds
                if (b.isEmpty) return
                val w = b.width().toFloat()
                val h = b.height().toFloat()
                val pad = minOf(w, h) * 0.2f
                val left = b.left + pad
                val top = b.top + pad
                val right = b.right - pad
                val bottom = b.bottom - pad
                val head = minOf(w, h) * 0.22f

                // Diagonal shaft
                canvas.drawLine(left, bottom, right, top, paint)
                // Top-right arrow head
                canvas.drawLine(right - head, top, right, top, paint)
                canvas.drawLine(right, top + head, right, top, paint)
                // Bottom-left arrow head
                canvas.drawLine(left + head, bottom, left, bottom, paint)
                canvas.drawLine(left, bottom - head, left, bottom, paint)
            }

            override fun getIntrinsicWidth(): Int = iconSize
            override fun getIntrinsicHeight(): Int = iconSize

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
                invalidateSelf()
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                paint.colorFilter = colorFilter
                invalidateSelf()
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    private fun showResizeOverlay(cl: ClassLoader, cardView: View, itemInfo: Any) {
        val decorView = cardView.rootView as? ViewGroup ?: return
        decorView.findViewWithTag<View>(RESIZE_OVERLAY_TAG)?.let {
            decorView.removeView(it)
        }

        val ctx = cardView.context
        val dm = ctx.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt()
        fun dpF(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm)

        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val bgColor = if (night) Color.rgb(30, 30, 36) else Color.WHITE
        val borderColor = if (night) Color.argb(38, 255, 255, 255) else Color.argb(24, 0, 0, 0)
        val primaryText = if (night) Color.WHITE else Color.rgb(20, 20, 24)
        val secondaryText = if (night) Color.argb(170, 255, 255, 255) else Color.argb(145, 20, 20, 24)
        val chipBg = if (night) Color.argb(28, 255, 255, 255) else Color.argb(15, 0, 0, 0)
        val accentColor = Color.rgb(13, 132, 255)

        val curX = (ReflectionUtil.getFieldValue(itemInfo, "spanX") as? Int ?: 2)
            .coerceIn(MIN_SPAN_X, MAX_SPAN_X)
        val curY = (ReflectionUtil.getFieldValue(itemInfo, "spanY") as? Int ?: 2)
            .coerceIn(MIN_SPAN_Y, MAX_SPAN_Y)
        val title = (ReflectionUtil.getFieldValue(itemInfo, "title") as? String)?.takeIf { it.isNotBlank() }
            ?: (ReflectionUtil.getFieldValue(itemInfo, "appName") as? String)?.takeIf { it.isNotBlank() }
            ?: "Widget"

        var selectedX = curX
        var selectedY = curY

        val scrim = FrameLayout(ctx).apply {
            tag = RESIZE_OVERLAY_TAG
            setBackgroundColor(Color.argb(115, 0, 0, 0))
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
        }

        val dismiss = {
            (scrim.parent as? ViewGroup)?.removeView(scrim)
        }

        scrim.setOnClickListener { dismiss() }
        scrim.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                dismiss()
                true
            } else {
                false
            }
        }

        val cardWidth = minOf(dm.widthPixels - dp(40f), dp(340f))
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            elevation = dpF(16f)
            setPadding(dp(20f), dp(18f), dp(20f), dp(18f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(24f)
                setColor(bgColor)
                setStroke(dp(1f), borderColor)
            }
        }

        // Header
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleView = TextView(ctx).apply {
            text = "Resize widget"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(primaryText)
        }
        val subtitleView = TextView(ctx).apply {
            text = "$title • ${curX}×${curY}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(secondaryText)
            setPadding(0, dp(2f), 0, 0)
            maxLines = 1
        }
        titleCol.addView(titleView)
        titleCol.addView(subtitleView)
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = TextView(ctx).apply {
            text = "×"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(secondaryText)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Close"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
            setOnClickListener { dismiss() }
        }
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(32f), dp(32f)))
        card.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Quick preset label
        val presetsLabel = TextView(ctx).apply {
            text = "Quick sizes"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(secondaryText)
            setPadding(0, dp(14f), 0, dp(8f))
        }
        card.addView(presetsLabel)

        // 2x4 Preset grid
        for (rowItems in PRESET_ROWS) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            rowItems.forEachIndexed { idx, (sx, sy) ->
                val isCurrent = sx == curX && sy == curY
                val chip = TextView(ctx).apply {
                    text = "${sx}×${sy}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setTextColor(if (isCurrent) Color.WHITE else primaryText)
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dpF(12f)
                        setColor(if (isCurrent) accentColor else chipBg)
                    }
                    setOnClickListener {
                        dismiss()
                        applyResize(cl, cardView, itemInfo, sx, sy)
                    }
                }
                val lp = LinearLayout.LayoutParams(0, dp(40f), 1f).apply {
                    if (idx > 0) marginStart = dp(8f)
                }
                row.addView(chip, lp)
            }
            val rowLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8f)
            }
            card.addView(row, rowLp)
        }

        // Custom steppers
        val customLabel = TextView(ctx).apply {
            text = "Custom size"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(secondaryText)
            setPadding(0, dp(6f), 0, dp(8f))
        }
        card.addView(customLabel)

        fun buildStepper(
            label: String,
            initial: Int,
            minVal: Int,
            maxVal: Int,
            onChange: (Int) -> Unit
        ): View {
            var value = initial
            val container = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(6f), dp(8f), dp(6f))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(12f)
                    setColor(chipBg)
                }
            }
            val labelView = TextView(ctx).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(secondaryText)
            }
            val valView = TextView(ctx).apply {
                text = value.toString()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(primaryText)
                gravity = Gravity.CENTER
            }
            val minusBtn = TextView(ctx)
            val plusBtn = TextView(ctx)

            fun refreshButtons() {
                valView.text = value.toString()
                minusBtn.alpha = if (value > minVal) 1f else 0.35f
                plusBtn.alpha = if (value < maxVal) 1f else 0.35f
            }

            minusBtn.apply {
                text = "−"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(primaryText)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (night) Color.argb(40, 255, 255, 255) else Color.argb(20, 0, 0, 0))
                }
                setOnClickListener {
                    if (value > minVal) {
                        value--
                        onChange(value)
                        refreshButtons()
                    }
                }
            }
            plusBtn.apply {
                text = "+"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(primaryText)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (night) Color.argb(40, 255, 255, 255) else Color.argb(20, 0, 0, 0))
                }
                setOnClickListener {
                    if (value < maxVal) {
                        value++
                        onChange(value)
                        refreshButtons()
                    }
                }
            }

            container.addView(labelView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            container.addView(minusBtn, LinearLayout.LayoutParams(dp(30f), dp(30f)))
            container.addView(valView, LinearLayout.LayoutParams(dp(32f), ViewGroup.LayoutParams.WRAP_CONTENT))
            container.addView(plusBtn, LinearLayout.LayoutParams(dp(30f), dp(30f)))
            refreshButtons()
            return container
        }

        val stepperRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val widthStepper = buildStepper("W", selectedX, MIN_SPAN_X, MAX_SPAN_X) { selectedX = it }
        val heightStepper = buildStepper("H", selectedY, MIN_SPAN_Y, MAX_SPAN_Y) { selectedY = it }
        stepperRow.addView(widthStepper, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8f)
        })
        stepperRow.addView(heightStepper, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(stepperRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val applyBtn = TextView(ctx).apply {
            text = "Apply"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(14f)
                setColor(accentColor)
            }
            setOnClickListener {
                val tx = selectedX
                val ty = selectedY
                dismiss()
                applyResize(cl, cardView, itemInfo, tx, ty)
            }
        }
        card.addView(applyBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42f)).apply {
            topMargin = dp(12f)
        })

        val cardLp = FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
        }
        scrim.addView(card, cardLp)
        decorView.addView(
            scrim,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        scrim.bringToFront()
        scrim.requestFocus()
    }

    private fun applyResize(cl: ClassLoader, cardView: View, itemInfo: Any, newSpanX: Int, newSpanY: Int) {
        val targetX = newSpanX.coerceIn(MIN_SPAN_X, MAX_SPAN_X)
        val targetY = newSpanY.coerceIn(MIN_SPAN_Y, MAX_SPAN_Y)
        val oldX = ReflectionUtil.getFieldValue(itemInfo, "spanX") as? Int ?: 2
        val oldY = ReflectionUtil.getFieldValue(itemInfo, "spanY") as? Int ?: 2
        if (targetX == oldX && targetY == oldY) {
            return
        }

        val cellLayout = cardView.parent as? ViewGroup ?: return
        if (cellLayout.javaClass.name != CELL_LAYOUT_CLASS) {
            Logger.w("applyResize aborted: parent is ${cellLayout.javaClass.name}")
            return
        }

        try {
            // 1. Snapshot grid order BEFORE mutating spanX/spanY because CellLayout.E() strides using R.spanX
            ReflectionUtil.findMethod(cellLayout.javaClass, "z")?.invoke(cellLayout)
            @Suppress("UNCHECKED_CAST")
            val ordered = ReflectionUtil.findMethod(cellLayout.javaClass, "E")?.invoke(cellLayout) as? ArrayList<*>
            if (ordered == null) {
                Logger.w("applyResize aborted: CellLayout.E() returned null")
                return
            }

            // 2. Mutate itemInfo and mark cellPositionChanged so CellLayout.V persists it even at same (x, y)
            ReflectionUtil.setFieldValue(itemInfo, "spanX", targetX)
            ReflectionUtil.setFieldValue(itemInfo, "spanY", targetY)
            ReflectionUtil.setFieldValue(itemInfo, "cellPositionChanged", true)
            ReflectionUtil.findMethod(itemInfo.javaClass, "updateCanDragFromHomeToPA")?.invoke(itemInfo)

            // 3. Update cardView & hostView dimensions, corner clip, and AppWidget size options
            val cellW = (ReflectionUtil.getStaticFieldValue(cl, "i6.a", "a") as? Int)?.takeIf { it > 0 }
                ?: (ReflectionUtil.getFieldValue(cellLayout, "d") as? Int)?.takeIf { it > 0 }
                ?: 0
            val cellH = (ReflectionUtil.getStaticFieldValue(cl, "i6.a", "b") as? Int)?.takeIf { it > 0 }
                ?: (ReflectionUtil.getFieldValue(cellLayout, "e") as? Int)?.takeIf { it > 0 }
                ?: cellW

            if (cellW <= 0 || cellH <= 0) {
                Logger.w("applyResize: invalid cell metrics ($cellW x $cellH)")
                return
            }

            val newW = targetX * cellW
            val newH = targetY * cellH

            val lp = cardView.layoutParams
            if (lp != null) {
                lp.width = newW
                lp.height = newH
                cardView.layoutParams = lp
            }

            val hostView = ReflectionUtil.findMethod(cardView.javaClass, "getHostView")?.invoke(cardView) as? View
            if (hostView != null) {
                ReflectionUtil.findMethod(cardView.javaClass, "clipChildCorner", View::class.java)
                    ?.invoke(cardView, hostView)
                hostView.invalidateOutline()
                ReflectionUtil.findMethod(
                    hostView.javaClass,
                    "onCardSizeChanged",
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!
                )?.invoke(hostView, newW, newH)
                hostView.requestLayout()
            }
            cardView.invalidateOutline()
            cardView.requestLayout()

            // 4. Reflow CellLayout and persist resized + shifted widgets to Room DB
            ReflectionUtil.findMethod(cellLayout.javaClass, "Z", ArrayList::class.java)
                ?.invoke(cellLayout, ordered)
            ReflectionUtil.findMethod(cellLayout.javaClass, "V", View::class.java, ArrayList::class.java)
                ?.invoke(cellLayout, null, ordered)

            val cellX = ReflectionUtil.getFieldValue(itemInfo, "cellX")
            val cellY = ReflectionUtil.getFieldValue(itemInfo, "cellY")
            val appWidgetId = ReflectionUtil.getFieldValue(itemInfo, "appWidgetId")
            Logger.i("Resized widget id=$appWidgetId ${oldX}x${oldY} -> ${targetX}x${targetY} (px=${newW}x${newH}, cell=($cellX,$cellY))")
        } catch (t: Throwable) {
            Logger.e("applyResize failed (${oldX}x${oldY} -> ${targetX}x${targetY})", t)
        }
    }
}
