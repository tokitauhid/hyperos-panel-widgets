package com.tokit.hyperwidgets

import android.app.Application
import android.content.Context
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.util.concurrent.atomic.AtomicBoolean

object Logger {
    const val TAG = "PanelWidgets"

    @Volatile
    var module: XposedInterface? = null

    fun i(msg: String) {
        Log.i(TAG, msg)
        try {
            module?.log(Log.INFO, TAG, msg)
        } catch (_: Throwable) {
        }
    }

    fun w(msg: String) {
        Log.w(TAG, msg)
        try {
            module?.log(Log.WARN, TAG, msg)
        } catch (_: Throwable) {
        }
    }

    fun e(msg: String, tr: Throwable? = null) {
        Log.e(TAG, msg, tr)
        try {
            if (tr != null) {
                module?.log(Log.ERROR, TAG, msg, tr)
            } else {
                module?.log(Log.ERROR, TAG, msg)
            }
        } catch (_: Throwable) {
        }
    }
}

class XposedEntry : XposedModule() {
    companion object {
        const val PA_PACKAGE = "com.miui.personalassistant"
        private val paInstalled = AtomicBoolean(false)

        @Volatile
        var paAppContext: Context? = null
    }

    @Volatile
    private var processName: String = ""

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        Logger.module = this
        processName = param.processName
        Logger.i("onModuleLoaded: process=${param.processName}, systemServer=${param.isSystemServer}, api=$apiVersion")
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        Logger.module = this
        val pkg = param.packageName
        if (pkg != PA_PACKAGE) return
        if (processName.isNotEmpty() && processName != PA_PACKAGE) {
            Logger.i("Skipping secondary process $processName for $pkg")
            return
        }
        if (!paInstalled.compareAndSet(false, true)) {
            Logger.i("PA hooks already installed in $processName")
            return
        }

        val cl = param.classLoader
        Logger.i("Installing PA hooks for $pkg in process=$processName")
        try {
            val appClass = cl.loadClass("com.miui.personalassistant.PAApplication")
            val onCreate = appClass.getDeclaredMethod("onCreate")
            val installedInOnCreate = AtomicBoolean(false)
            hook(onCreate)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val res = chain.proceed()
                    if (installedInOnCreate.compareAndSet(false, true)) {
                        val app = chain.thisObject as? Application
                        paAppContext = app
                        Logger.i("PAApplication.onCreate finished, app=$app, installing runtime hooks")
                        installAllPaHooks(cl, app)
                    }
                    res
                }
            Logger.i("Hooked PAApplication.onCreate")
        } catch (t: Throwable) {
            Logger.e("Failed to hook PAApplication.onCreate, installing directly", t)
            installAllPaHooks(cl, null)
        }
    }

    private fun installAllPaHooks(cl: ClassLoader, app: Application?) {
        val xposed = this
        try {
            PickerHooks.install(xposed, cl)
        } catch (t: Throwable) {
            Logger.e("PickerHooks.install failed", t)
        }
        try {
            HostAndConfigureHooks.install(xposed, cl, app)
        } catch (t: Throwable) {
            Logger.e("HostAndConfigureHooks.install failed", t)
        }
        try {
            WidgetResizeHooks.install(xposed, cl)
        } catch (t: Throwable) {
            Logger.e("WidgetResizeHooks.install failed", t)
        }
        Logger.i("All PA hooks installed")
    }
}
