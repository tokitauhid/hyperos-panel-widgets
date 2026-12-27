package com.tokit.hyperwidgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

object PickerHooks {
    private const val ANDROID_BTN_TAG = "hyperpanel_android_btn"
    private const val SEARCH_BAR_TAG = "hyperpanel_app_search"
    private const val EXTRA_THIRD_PARTY = "hpw_third_party"

    private val fullMergedListByFrag = WeakHashMap<Any, List<Any>>()
    private val filterTextByFrag = WeakHashMap<Any, String>()
    private val injectedThirdPartyPkgs = ConcurrentHashMap.newKeySet<String>()
    private var currentDetailWrapperRef: WeakReference<Any>? = null

    fun install(xposed: XposedInterface, cl: ClassLoader) {
        hookPickerHomeButton(xposed, cl)
        hookPickerAppList(xposed, cl)
        hookPickerNavigator(xposed, cl)
        hookPickerDetail(xposed, cl)
        hookPreviewLoader(xposed, cl)
    }

    private fun hookPickerHomeButton(xposed: XposedInterface, cl: ClassLoader) {
        val homeFragCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.home.pages.PickerHomeFragment"
        ) ?: return
        val onViewCreated = ReflectionUtil.findMethod(
            homeFragCls,
            "onViewCreated",
            View::class.java,
            Bundle::class.java
        )
        ReflectionUtil.hookSafe(xposed, onViewCreated, "PickerHomeFragment.onViewCreated") { chain ->
            val res = chain.proceed()
            val frag = chain.thisObject ?: return@hookSafe res
            val rootView = chain.getArg(0) as? View ?: return@hookSafe res
            try {
                injectAndroidButton(cl, frag, rootView)
            } catch (t: Throwable) {
                Logger.e("injectAndroidButton failed", t)
            }
            res
        }
    }

    private fun injectAndroidButton(cl: ClassLoader, frag: Any, rootView: View) {
        val ctx = rootView.context ?: return
        val actionBarRoot = (ReflectionUtil.getFieldValue(frag, "actionBarRoot") as? ViewGroup)
            ?: rootView.findViewById<ViewGroup>(
                ctx.resources.getIdentifier("picker_action_bar_root", "id", ctx.packageName)
            )
            ?: return

        if (actionBarRoot.findViewWithTag<View>(ANDROID_BTN_TAG) != null) return

        val boughtId = ctx.resources.getIdentifier("already_bought_list_button", "id", ctx.packageName)
        val boughtView = if (boughtId != 0) actionBarRoot.findViewById<View>(boughtId) else null
        val marginStartDp = if (boughtView != null && boughtView.visibility == View.VISIBLE) 64 else 16

        val dm = ctx.resources.displayMetrics
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), dm).toInt()

        val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

        val btn = TextView(ctx).apply {
            tag = ANDROID_BTN_TAG
            text = "Android"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (night) Color.WHITE else Color.rgb(20, 20, 24))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            contentDescription = "Android app widgets"
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(
                    if (night) Color.argb(72, 255, 255, 255)
                    else Color.argb(28, 0, 0, 0)
                )
            }
            setOnClickListener {
                openAppList(frag)
            }
        }

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            marginStart = dp(marginStartDp)
        }
        actionBarRoot.addView(btn, lp)

        val updateMargin = {
            val visible = boughtView != null && boughtView.visibility == View.VISIBLE
            val targetStart = if (visible) {
                val r = boughtView!!.right
                if (r > 0) r + dp(8) else dp(72)
            } else {
                dp(16)
            }
            val curLp = btn.layoutParams as? FrameLayout.LayoutParams
            if (curLp != null && curLp.marginStart != targetStart) {
                curLp.marginStart = targetStart
                btn.layoutParams = curLp
            }
        }
        actionBarRoot.post(updateMargin)
        boughtView?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMargin() }
        Logger.i("Injected Android button into PickerHomeFragment action bar")
    }

    private fun openAppList(frag: Any) {
        try {
            val nav = ReflectionUtil.findMethod(frag.javaClass, "getFragmentNavigator")?.invoke(frag)
            if (nav == null) {
                Logger.w("openAppList: fragmentNavigator is null")
                return
            }
            val bundle = Bundle().apply {
                putBoolean(EXTRA_THIRD_PARTY, true)
            }
            val cMethod = ReflectionUtil.findMethod(
                nav.javaClass,
                "c",
                nav.javaClass.classLoader!!.loadClass("com.miui.personalassistant.picker.fragment.BasicFragment"),
                Bundle::class.java
            )
            if (cMethod != null) {
                cMethod.invoke(nav, frag, bundle)
                Logger.i("Opened PickerAppListFragment via fragmentNavigator.c")
            } else {
                Logger.w("openAppList: navigator.c not found on ${nav.javaClass.name}")
            }
        } catch (t: Throwable) {
            Logger.e("openAppList failed", t)
        }
    }

    private fun hookPickerAppList(xposed: XposedInterface, cl: ClassLoader) {
        val listFragCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.list.fragment.PickerAppListFragment"
        ) ?: return
        val appDataCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.list.bean.PickerListAppData"
        ) ?: return

        // Inject lightweight search/filter bar in PickerAppListFragment.initView
        val initView = ReflectionUtil.findMethod(listFragCls, "initView")
        ReflectionUtil.hookSafe(xposed, initView, "PickerAppListFragment.initView") { chain ->
            val res = chain.proceed()
            val frag = chain.thisObject ?: return@hookSafe res
            try {
                injectSearchBar(frag)
            } catch (t: Throwable) {
                Logger.e("injectSearchBar failed", t)
            }
            res
        }

        // Hook setAdapterData(List) to merge 3rd-party Android widget apps
        val setAdapterData = ReflectionUtil.findMethod(listFragCls, "setAdapterData", List::class.java)
        ReflectionUtil.hookSafe(xposed, setAdapterData, "PickerAppListFragment.setAdapterData") { chain ->
            val frag = chain.thisObject ?: return@hookSafe chain.proceed()
            @Suppress("UNCHECKED_CAST")
            val orig = (chain.getArg(0) as? List<Any>) ?: emptyList()
            val merged = mergeThirdPartyApps(cl, frag, orig)
            fullMergedListByFrag[frag] = merged
            val filtered = applyFilter(merged, filterTextByFrag[frag].orEmpty())
            chain.proceed(arrayOf(filtered))
        }

        // Hook onAllDataLoaded() to ensure 3rd-party apps stay present when paging finishes
        val onAllDataLoaded = ReflectionUtil.findMethod(listFragCls, "onAllDataLoaded")
        ReflectionUtil.hookSafe(xposed, onAllDataLoaded, "PickerAppListFragment.onAllDataLoaded") { chain ->
            val res = chain.proceed()
            val frag = chain.thisObject ?: return@hookSafe res
            refreshMergedAdapter(cl, frag)
            res
        }

        // Hook showEmpty() so even if server returns empty, 3rd-party apps appear
        val showEmpty = ReflectionUtil.findMethod(listFragCls, "showEmpty")
        ReflectionUtil.hookSafe(xposed, showEmpty, "PickerAppListFragment.showEmpty") { chain ->
            val frag = chain.thisObject ?: return@hookSafe chain.proceed()
            val ctx = getContextFromFragment(frag)
            if (ctx == null) return@hookSafe chain.proceed()
            val merged = mergeThirdPartyApps(cl, frag, emptyList())
            if (merged.isEmpty()) return@hookSafe chain.proceed()

            fullMergedListByFrag[frag] = merged
            val filtered = applyFilter(merged, filterTextByFrag[frag].orEmpty())
            val showContent = ReflectionUtil.findMethod(frag.javaClass, "showContent")
            showContent?.invoke(frag)
            submitToAdapter(frag, filtered)
            null
        }

        // Hook onItemClick(int, PickerListAppData) to open detail page for 3rd-party apps
        val onItemClick = ReflectionUtil.findMethod(
            listFragCls,
            "onItemClick",
            Int::class.javaPrimitiveType!!,
            appDataCls
        )
        ReflectionUtil.hookSafe(xposed, onItemClick, "PickerAppListFragment.onItemClick") { chain ->
            val frag = chain.thisObject ?: return@hookSafe chain.proceed()
            val data = chain.getArg(1) ?: return@hookSafe chain.proceed()
            val pkg = ReflectionUtil.findMethod(data.javaClass, "getAppPackage")?.invoke(data) as? String
                ?: return@hookSafe chain.proceed()
            if (pkg == "classic_widget_entry") return@hookSafe chain.proceed()
            if (!injectedThirdPartyPkgs.contains(pkg)) return@hookSafe chain.proceed()

            val ctx = getContextFromFragment(frag) ?: return@hookSafe chain.proceed()
            if (WidgetCatalog.getApp(ctx, cl, pkg) == null) return@hookSafe chain.proceed()

            val bundle = Bundle().apply {
                putString("appPackage", pkg)
                putBoolean(EXTRA_THIRD_PARTY, true)
                putString("type", "3")
                val name = ReflectionUtil.findMethod(data.javaClass, "getAppName")?.invoke(data) as? String
                if (!name.isNullOrEmpty()) putString("titleName", name)
            }
            val nav = ReflectionUtil.findMethod(frag.javaClass, "getFragmentNavigator")?.invoke(frag)
            val basicFragCls = cl.loadClass("com.miui.personalassistant.picker.fragment.BasicFragment")
            val eMethod = nav?.let { ReflectionUtil.findMethod(it.javaClass, "e", basicFragCls, Bundle::class.java) }
            if (eMethod != null) {
                eMethod.invoke(nav, frag, bundle)
                Logger.i("Opened detail page for third-party app: $pkg")
                return@hookSafe null
            }
            chain.proceed()
        }
    }

    private fun injectSearchBar(frag: Any) {
        val rv = ReflectionUtil.findMethod(frag.javaClass, "getMRecyclerView")?.invoke(frag) as? View ?: return
        val ctx = rv.context ?: return
        val springParent = rv.parent as? ViewGroup ?: return
        val outerLinear = springParent.parent as? LinearLayout
        val targetHost: ViewGroup = outerLinear ?: springParent
        if (targetHost.findViewWithTag<View>(SEARCH_BAR_TAG) != null) return

        val dm = ctx.resources.displayMetrics
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), dm).toInt()
        val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

        val actionBarHeightId = ctx.resources.getIdentifier("pa_picker_action_bar_height", "dimen", ctx.packageName)
        val actionBarHeight = if (actionBarHeightId != 0) {
            ctx.resources.getDimensionPixelSize(actionBarHeightId)
        } else {
            dp(86)
        }

        val edit = EditText(ctx).apply {
            tag = SEARCH_BAR_TAG
            hint = "Filter apps..."
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(if (night) Color.WHITE else Color.rgb(20, 20, 24))
            setHintTextColor(if (night) Color.argb(140, 255, 255, 255) else Color.argb(120, 0, 0, 0))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(if (night) Color.argb(42, 255, 255, 255) else Color.argb(18, 0, 0, 0))
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val query = s?.toString()?.trim().orEmpty()
                    filterTextByFrag[frag] = query
                    val base = fullMergedListByFrag[frag] ?: return
                    val filtered = applyFilter(base, query)
                    submitToAdapter(frag, filtered)
                }
            })
        }

        if (outerLinear != null) {
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(16), actionBarHeight + dp(4), dp(16), dp(6))
            }
            outerLinear.addView(edit, 0, lp)
            val resetTopPadding = {
                if (rv.paddingTop > dp(12)) {
                    rv.setPadding(rv.paddingLeft, dp(4), rv.paddingRight, rv.paddingBottom)
                }
            }
            resetTopPadding()
            rv.post(resetTopPadding)
            rv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> resetTopPadding() }
        } else {
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                setMargins(dp(16), actionBarHeight + dp(4), dp(16), dp(6))
            }
            targetHost.addView(edit, lp)
            rv.setPadding(rv.paddingLeft, actionBarHeight + dp(56), rv.paddingRight, rv.paddingBottom)
        }
        Logger.i("Injected filter bar into PickerAppListFragment (host=${targetHost.javaClass.simpleName}, topMargin=${actionBarHeight + dp(4)})")
    }

    private fun mergeThirdPartyApps(cl: ClassLoader, frag: Any, orig: List<Any>): List<Any> {
        val ctx = getContextFromFragment(frag) ?: return orig
        val existingPkgs = HashSet<String>()
        val classicItems = ArrayList<Any>()
        val nativeItems = ArrayList<Any>()

        for (item in orig) {
            val pkg = ReflectionUtil.findMethod(item.javaClass, "getAppPackage")?.invoke(item) as? String
            if (pkg == "classic_widget_entry") {
                classicItems.add(item)
            } else {
                if (!pkg.isNullOrEmpty()) existingPkgs.add(pkg)
                nativeItems.add(item)
            }
        }

        val thirdPartyApps = WidgetCatalog.getAllApps(ctx, cl)
        val merged = ArrayList<Any>(nativeItems.size + thirdPartyApps.size + classicItems.size)
        val showThirdPartyFirst = try {
            val args = ReflectionUtil.findMethod(frag.javaClass, "getArguments")?.invoke(frag) as? Bundle
            args?.getBoolean(EXTRA_THIRD_PARTY, false) == true
        } catch (_: Throwable) {
            false
        }

        val injected = ArrayList<Any>()
        for (app in thirdPartyApps) {
            if (existingPkgs.contains(app.pkg)) continue
            injectedThirdPartyPkgs.add(app.pkg)
            WidgetCatalog.createPickerListAppData(cl, app)?.let { injected.add(it) }
        }

        if (showThirdPartyFirst) {
            merged.addAll(injected)
            merged.addAll(nativeItems)
        } else {
            merged.addAll(nativeItems)
            merged.addAll(injected)
        }
        merged.addAll(classicItems)
        return merged
    }

    private fun applyFilter(list: List<Any>, query: String): List<Any> {
        if (query.isEmpty()) return list
        val q = query.lowercase()
        return list.filter { item ->
            val name = (ReflectionUtil.findMethod(item.javaClass, "getAppName")?.invoke(item) as? String).orEmpty()
            val pkg = (ReflectionUtil.findMethod(item.javaClass, "getAppPackage")?.invoke(item) as? String).orEmpty()
            name.lowercase().contains(q) || pkg.lowercase().contains(q)
        }
    }

    private fun submitToAdapter(frag: Any, items: List<Any>) {
        try {
            val adapter = ReflectionUtil.findMethod(frag.javaClass, "getMPickerListAdapter")?.invoke(frag) ?: return
            ReflectionUtil.findMethod(adapter.javaClass, "submitList", List::class.java)?.invoke(adapter, items)
        } catch (t: Throwable) {
            Logger.e("submitToAdapter failed", t)
        }
    }

    private fun refreshMergedAdapter(cl: ClassLoader, frag: Any) {
        try {
            val vm = ReflectionUtil.findMethod(frag.javaClass, "getMPickerListViewModel")?.invoke(frag) ?: return
            @Suppress("UNCHECKED_CAST")
            val mData = ReflectionUtil.findMethod(vm.javaClass, "getMData")?.invoke(vm) as? List<Any> ?: return
            val merged = mergeThirdPartyApps(cl, frag, mData)
            fullMergedListByFrag[frag] = merged
            val filtered = applyFilter(merged, filterTextByFrag[frag].orEmpty())
            submitToAdapter(frag, filtered)
        } catch (t: Throwable) {
            Logger.e("refreshMergedAdapter failed", t)
        }
    }

    private fun hookPickerNavigator(xposed: XposedInterface, cl: ClassLoader) {
        val navCls = ReflectionUtil.findClass(cl, "com.miui.personalassistant.picker.util.s") ?: return
        val basicFragCls = ReflectionUtil.findClass(cl, "com.miui.personalassistant.picker.fragment.BasicFragment") ?: return
        val bMethod = ReflectionUtil.findMethod(
            navCls,
            "b",
            Context::class.java,
            basicFragCls,
            String::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!
        )
        ReflectionUtil.hookSafe(xposed, bMethod, "PickerNavigator.b") { chain ->
            val ctx = chain.getArg(0) as? Context ?: return@hookSafe chain.proceed()
            val frag = chain.getArg(1)
            val pkg = chain.getArg(2) as? String ?: return@hookSafe chain.proceed()
            if (!injectedThirdPartyPkgs.contains(pkg)) return@hookSafe chain.proceed()
            if (isStackEditActive(cl)) return@hookSafe chain.proceed()
            val title = chain.getArg(3) as? String
            val openSource = chain.getArg(4) as? Int ?: 1
            val app = WidgetCatalog.getApp(ctx, cl, pkg)
            if (app == null) return@hookSafe chain.proceed()

            val bundle = Bundle().apply {
                putString("type", "3")
                putString("titleName", title ?: app.appName)
                putString("widgetName", "")
                putString("appPackage", pkg)
                putInt("openSource", openSource)
                putInt("picker_tip_source", 4)
                putBoolean("key_is_show_back_img", false)
                putBoolean(EXTRA_THIRD_PARTY, true)
            }
            val navigator = frag?.let { ReflectionUtil.findMethod(it.javaClass, "getFragmentNavigator")?.invoke(it) }
            val eMethod = navigator?.let { ReflectionUtil.findMethod(it.javaClass, "e", basicFragCls, Bundle::class.java) }
            if (eMethod != null) {
                eMethod.invoke(navigator, frag, bundle)
                Logger.i("PickerNavigator.b routed $pkg to PickerDetailFragment")
                return@hookSafe true
            }
            chain.proceed()
        }
    }

    private fun isStackEditActive(cl: ClassLoader): Boolean {
        return try {
            val stackStateCls = ReflectionUtil.findClass(
                cl,
                "com.miui.personalassistant.picker.business.stackedit.StackState"
            ) ?: return false
            val inst = ReflectionUtil.findField(stackStateCls, "INSTANCE")?.get(null) ?: return false
            (ReflectionUtil.findMethod(stackStateCls, "isStackEdit")?.invoke(inst) as? Boolean) ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun hookPickerDetail(xposed: XposedInterface, cl: ClassLoader) {
        val detailVmCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.detail.PickerDetailViewModel"
        )
        val wrapperCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.detail.bean.PickerDetailResponseWrapper"
        )
        val detailUtilCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.detail.utils.PickerDetailUtil"
        )
        val respCls = ReflectionUtil.findClass(
            cl,
            "com.miui.personalassistant.picker.business.detail.bean.PickerDetailResponse"
        )

        if (detailVmCls != null && wrapperCls != null) {
            val reqSuccess = ReflectionUtil.findMethod(
                detailVmCls,
                "requestPickerDetailDataSuccess",
                wrapperCls,
                Boolean::class.javaPrimitiveType!!
            )
            val getPickerDetailList = ReflectionUtil.findMethod(
                detailVmCls,
                "getPickerDetailList",
                Bundle::class.java
            )
            ReflectionUtil.hookSafe(xposed, getPickerDetailList, "PickerDetailViewModel.getPickerDetailList") { chain ->
                val vm = chain.thisObject ?: return@hookSafe chain.proceed()
                val bundle = chain.getArg(0) as? Bundle ?: return@hookSafe chain.proceed()
                val pkg = bundle.getString("appPackage") ?: return@hookSafe chain.proceed()
                if (!bundle.getBoolean(EXTRA_THIRD_PARTY, false)) {
                    return@hookSafe chain.proceed()
                }
                val ctx = getContextFromViewModel(vm) ?: return@hookSafe chain.proceed()
                val app = WidgetCatalog.getApp(ctx, cl, pkg)
                    ?: return@hookSafe chain.proceed()
                if (app.widgets.isEmpty()) {
                    return@hookSafe chain.proceed()
                }
                val wrapper = WidgetCatalog.createDetailWrapper(ctx, cl, app) ?: return@hookSafe chain.proceed()
                currentDetailWrapperRef = WeakReference(wrapper)
                reqSuccess?.invoke(vm, wrapper, false)
                Logger.i("Served ${app.widgets.size} local widgets for $pkg in PickerDetailViewModel")
                null
            }
        }

        if (detailUtilCls != null && respCls != null) {
            val getAddTargetItemInfo = ReflectionUtil.findMethod(
                detailUtilCls,
                "getAddTargetItemInfo",
                respCls
            )
            ReflectionUtil.hookSafe(xposed, getAddTargetItemInfo, "PickerDetailUtil.getAddTargetItemInfo") { chain ->
                val resp = chain.getArg(0) ?: return@hookSafe chain.proceed()
                val implCode = ReflectionUtil.findMethod(resp.javaClass, "getImplUniqueCode")?.invoke(resp) as? String
                val res = chain.proceed()
                if (implCode != null && implCode.startsWith(WidgetCatalog.IMPL_CODE_PREFIX) && res != null) {
                    val pkg = ReflectionUtil.findMethod(resp.javaClass, "getAppPackage")?.invoke(resp) as? String
                    val widgetInfoObj = ReflectionUtil.findMethod(resp.javaClass, "getWidgetImplInfo")?.invoke(resp)
                    val providerCls = widgetInfoObj?.let {
                        ReflectionUtil.findMethod(it.javaClass, "getWidgetProviderName")?.invoke(it) as? String
                    }
                    val appCtx = XposedEntry.paAppContext
                        ?: ReflectionUtil.getStaticFieldValue(cl, "com.miui.personalassistant.PAApplication", "f") as? Context
                    if (appCtx != null && !pkg.isNullOrEmpty() && !providerCls.isNullOrEmpty()) {
                        val pInfo = WidgetCatalog.findProvider(appCtx, pkg, providerCls)
                        if (pInfo != null) {
                            ReflectionUtil.setFieldValue(res, "providerInfo", pInfo)
                            ReflectionUtil.setFieldValue(res, "provider", pInfo.provider)
                            ReflectionUtil.setFieldValue(res, "user", pInfo.profile)
                        }
                    }
                    ReflectionUtil.setFieldValue(res, "status", 1)
                    ReflectionUtil.setFieldValue(res, "isMIUIWidget", false)
                    ReflectionUtil.setFieldValue(res, "lightPreviewUrl", "")
                    ReflectionUtil.setFieldValue(res, "darkPreviewUrl", "")
                    ReflectionUtil.setFieldValue(res, "appIconUrl", "")
                    Logger.i("Prepared AppWidgetItemInfo for $implCode")
                }
                res
            }
        }
    }

    private fun hookPreviewLoader(xposed: XposedInterface, cl: ClassLoader) {
        val imageUtilCls = ReflectionUtil.findClass(cl, "f7.f") ?: return
        val qMethod = ReflectionUtil.findMethod(
            imageUtilCls,
            "q",
            Context::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Float::class.javaPrimitiveType!!
        )
        val pMethod = ReflectionUtil.findMethod(
            imageUtilCls,
            "p",
            Context::class.java,
            Object::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Float::class.javaPrimitiveType!!
        )
        if (qMethod == null || pMethod == null) {
            Logger.w("hookPreviewLoader: f7.f.q or f7.f.p missing")
            return
        }
        ReflectionUtil.hookSafe(xposed, qMethod, "f7.f.q") { chain ->
            val ctx = chain.getArg(0) as? Context ?: return@hookSafe chain.proceed()
            val str = chain.getArg(1) as? String ?: return@hookSafe chain.proceed()
            val corner = chain.getArg(2) as? Int ?: 0
            val scale = chain.getArg(3) as? Float ?: 1f

            if (str.startsWith(WidgetCatalog.PREVIEW_SCHEME)) {
                val bmp = WidgetPreviewLoader.loadPreviewBitmap(ctx, str)
                if (bmp != null) {
                    return@hookSafe pMethod.invoke(null, ctx, bmp, corner, 0, 0, scale)
                }
            } else if (str.startsWith(WidgetCatalog.LOCAL_ICON_SCHEME)) {
                val pkg = str.removePrefix(WidgetCatalog.LOCAL_ICON_SCHEME)
                val icon = try {
                    ctx.packageManager.getApplicationIcon(pkg)
                } catch (_: Throwable) {
                    null
                }
                if (icon != null) {
                    return@hookSafe pMethod.invoke(null, ctx, icon, corner, 0, 0, scale)
                }
            }
            chain.proceed()
        }
    }

    private fun getContextFromFragment(frag: Any): Context? {
        return try {
            (ReflectionUtil.findMethod(frag.javaClass, "getContext")?.invoke(frag) as? Context)
                ?: (ReflectionUtil.findMethod(frag.javaClass, "getActivity")?.invoke(frag) as? Activity)
        } catch (_: Throwable) {
            null
        }
    }

    private fun getContextFromViewModel(vm: Any): Context? {
        return try {
            ReflectionUtil.findMethod(vm.javaClass, "getApplication")?.invoke(vm) as? Context
        } catch (_: Throwable) {
            null
        }
    }
}
