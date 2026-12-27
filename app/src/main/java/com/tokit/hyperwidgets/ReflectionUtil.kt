package com.tokit.hyperwidgets

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method

object ReflectionUtil {
    fun findClass(cl: ClassLoader, name: String): Class<*>? {
        return try {
            cl.loadClass(name)
        } catch (_: Throwable) {
            null
        }
    }

    fun findField(cls: Class<*>, name: String): Field? {
        var cur: Class<*>? = cls
        while (cur != null) {
            try {
                return cur.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                cur = cur.superclass
            }
        }
        return null
    }

    fun findMethod(cls: Class<*>, name: String, vararg params: Class<*>): Method? {
        var cur: Class<*>? = cls
        while (cur != null) {
            try {
                return cur.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
                cur = cur.superclass
            }
        }
        return null
    }

    fun findMethodByName(cls: Class<*>, name: String, paramCount: Int? = null): Method? {
        var cur: Class<*>? = cls
        while (cur != null) {
            val found = cur.declaredMethods.firstOrNull {
                it.name == name && (paramCount == null || it.parameterTypes.size == paramCount)
            }
            if (found != null) {
                found.isAccessible = true
                return found
            }
            cur = cur.superclass
        }
        return null
    }

    fun findCtor(cls: Class<*>, vararg params: Class<*>): Constructor<*>? {
        return try {
            cls.getDeclaredConstructor(*params).apply { isAccessible = true }
        } catch (_: NoSuchMethodException) {
            null
        }
    }

    fun hookSafe(
        xposed: XposedInterface,
        target: Executable?,
        label: String,
        hooker: XposedInterface.Hooker
    ): Boolean {
        if (target == null) {
            Logger.w("hookSafe: target missing for $label")
            return false
        }
        return try {
            xposed.hook(target)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker)
            Logger.i("Hooked $label -> ${target.declaringClass.name}.${target.name}")
            true
        } catch (t: Throwable) {
            Logger.e("Failed hooking $label", t)
            false
        }
    }

    fun getFieldValue(obj: Any?, name: String): Any? {
        if (obj == null) return null
        return try {
            findField(obj.javaClass, name)?.get(obj)
        } catch (_: Throwable) {
            null
        }
    }

    fun setFieldValue(obj: Any?, name: String, value: Any?): Boolean {
        if (obj == null) return false
        return try {
            val f = findField(obj.javaClass, name) ?: return false
            f.set(obj, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getStaticFieldValue(cl: ClassLoader, className: String, fieldName: String): Any? {
        return try {
            val cls = cl.loadClass(className)
            findField(cls, fieldName)?.get(null)
        } catch (_: Throwable) {
            null
        }
    }
}
