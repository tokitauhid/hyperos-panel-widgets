package com.tokit.hyperwidgets

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.2.0"
        } catch (_: Exception) {
            "1.2.0"
        }
        val primaryText = if (isDark) 0xFFF3F4F6.toInt() else 0xFF111827.toInt()

        val pad = dp(20)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(24), pad, pad)
        }

        val title = TextView(this).apply {
            text = "HyperPanel Widgets"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(primaryText)
        }
        val subtitle = TextView(this).apply {
            text = "Vector / libxposed API 102 module (v$versionName)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(if (isDark) 0xFF9CA3AF.toInt() else 0xFF4B5563.toInt())
            setPadding(0, dp(4), 0, dp(16))
        }

        val buttonBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(if (isDark) 0xFF3B82F6.toInt() else 0xFF2563EB.toInt())
        }
        val reloadButton = Button(this).apply {
            text = "Reload App Vault"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            background = buttonBg
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(8)
            }
        }

        val statusView = TextView(this).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(12))
            setLineSpacing(dp(2).toFloat(), 1.15f)
        }

        reloadButton.setOnClickListener {
            reloadButton.isEnabled = false
            reloadButton.text = "Reloading..."
            statusView.visibility = View.VISIBLE
            statusView.setTextColor(if (isDark) 0xFFD1D5DB.toInt() else 0xFF374151.toInt())
            statusView.text = "Stopping App Vault..."

            Thread {
                val result = reloadAppVault()
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    reloadButton.isEnabled = true
                    reloadButton.text = "Reload App Vault"
                    statusView.visibility = View.VISIBLE
                    if (result.ok) {
                        statusView.setTextColor(if (isDark) 0xFF4ADE80.toInt() else 0xFF15803D.toInt())
                        statusView.text = if (result.oldPid.isNotEmpty()) {
                            "Reloaded App Vault (stopped PID ${result.oldPid}). Swipe left to reopen."
                        } else {
                            "Reloaded App Vault. Swipe left to reopen."
                        }
                    } else {
                        statusView.setTextColor(if (isDark) 0xFFF87171.toInt() else 0xFFB91C1C.toInt())
                        val suffix = if (result.output.isNotEmpty()) "\n${result.output}" else ""
                        statusView.text =
                            "Failed to reload App Vault (exit ${result.exitCode}). Grant root to HyperPanel Widgets in KernelSU and try again.$suffix"
                    }
                }
            }.start()
        }

        val info = TextView(this).apply {
            text = buildString {
                appendLine("Scope:")
                appendLine("  • com.miui.personalassistant (panel picker, configure, resize, sizing, corner clip, scroll)")
                appendLine()
                appendLine("No system_server hook, no launcher hook, and no reboot required.")
                appendLine("After enabling in Vector, tap Reload App Vault above to force-stop:")
                appendLine("  • App Vault (com.miui.personalassistant)")
                appendLine()
                appendLine("Usage:")
                appendLine("  1. Swipe left to the -1 panel and tap +.")
                appendLine("  2. Tap the Android button at the top-left of the picker.")
                appendLine("  3. Pick any app and add its widget (configure screen opens automatically when needed).")
                appendLine("  4. Long-press any added third-party widget on the panel and tap Resize to change its size.")
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(primaryText)
            setLineSpacing(dp(2).toFloat(), 1.2f)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(reloadButton)
        root.addView(statusView)
        root.addView(info)

        val scroll = ScrollView(this).apply {
            addView(root)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(scroll)
    }

    private data class ReloadResult(
        val ok: Boolean,
        val exitCode: Int,
        val oldPid: String,
        val output: String
    )

    private fun reloadAppVault(): ReloadResult {
        val cmd =
            "old=\$(pidof com.miui.personalassistant 2>/dev/null); am force-stop com.miui.personalassistant; rc=\$?; echo \"OLD_PID=\$old\"; exit \$rc"
        return try {
            val process = ProcessBuilder("su", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val outBuffer = StringBuilder()
            val reader = Thread {
                try {
                    process.inputStream.bufferedReader().use { r ->
                        outBuffer.append(r.readText())
                    }
                } catch (_: Exception) {
                }
            }
            reader.start()
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                reader.join(500)
                return ReloadResult(false, -1, "", "Timed out waiting for su.")
            }
            reader.join(1000)
            val exitCode = process.exitValue()
            val raw = outBuffer.toString().trim()
            val lines = raw.lines()
            val oldPid = lines.firstOrNull { it.startsWith("OLD_PID=") }
                ?.removePrefix("OLD_PID=")
                ?.trim()
                .orEmpty()
            val detail = lines.filterNot { it.startsWith("OLD_PID=") }
                .joinToString("\n")
                .trim()
            ReloadResult(exitCode == 0, exitCode, oldPid, detail)
        } catch (e: Exception) {
            ReloadResult(false, -1, "", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
