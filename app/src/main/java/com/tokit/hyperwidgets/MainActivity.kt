package com.tokit.hyperwidgets

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = dp(20)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(40), pad, pad)
        }

        val title = TextView(this).apply {
            text = "HyperPanel Widgets"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = "Vector / libxposed API 102 module (v1.1.0)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(4), 0, dp(16))
        }
        val info = TextView(this).apply {
            text = buildString {
                appendLine("Scope:")
                appendLine("  • com.miui.personalassistant (panel picker, configure, resize, sizing, corner clip, scroll)")
                appendLine()
                appendLine("No system_server hook, no launcher hook, and no reboot required.")
                appendLine("After enabling in Vector, force-stop:")
                appendLine("  • App Vault (com.miui.personalassistant)")
                appendLine()
                appendLine("Usage:")
                appendLine("  1. Swipe left to the -1 panel and tap +.")
                appendLine("  2. Tap the Android button at the top-left of the picker.")
                appendLine("  3. Pick any app and add its widget (configure screen opens automatically when needed).")
                appendLine("  4. Long-press any added third-party widget on the panel and tap Resize to change its size.")
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(dp(2).toFloat(), 1.2f)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(info)

        val scroll = ScrollView(this).apply {
            addView(root)
        }
        setContentView(scroll)
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
