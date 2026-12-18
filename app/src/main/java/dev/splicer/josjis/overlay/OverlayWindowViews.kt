package dev.splicer.josjis.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.splicer.josjis.domain.OverlayFrameState
import dev.splicer.josjis.domain.SplicerLogHub

internal class OverlayWindowController(
    private val context: Context,
    private val onToggleMinimize: () -> Unit,
    private val onClose: () -> Unit
) {
    private val density = context.resources.displayMetrics.density
    private val fontSteps = floatArrayOf(13f, 15f, 17f)
    private var fontStepIdx = 0
    private var activeTab = 0 // 0=Logs, 1=HUD, 2=Scripts

    val rootFrame = FrameLayout(context)
    private val pillContainer: LinearLayout
    private val pillStatusText: TextView
    private val panelContainer: LinearLayout
    private val headerBar: LinearLayout
    private val tabButtons = mutableListOf<TextView>()
    private val contentHolder = FrameLayout(context)

    private val logsPane: LinearLayout
    private val logsText: TextView
    private val logsCountText: TextView

    private val hudPane: LinearLayout
    private val hudCanvas: HudVectorCanvasView
    private val hudFooterText: TextView

    private val scriptsPane: ScrollView
    private val scriptsListBox: LinearLayout

    val dragHandle: View
        get() = headerBar

    init {
        val pillBg = GradientDrawable().apply {
            setColor(Color.argb(244, 22, 26, 32))
            setStroke(dp(1.2f), Color.rgb(91, 150, 201))
            cornerRadius = dpF(24f)
        }
        val pillDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(76, 166, 116))
            }
        }
        val pillTitle = TextView(context).apply {
            text = "Splicer"
            setTextColor(Color.rgb(236, 238, 242))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8f), 0, dp(6f), 0)
        }
        pillStatusText = TextView(context).apply {
            text = "LIVE"
            setTextColor(Color.rgb(106, 164, 214))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        pillContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            elevation = dpF(10f)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            addView(pillDot, LinearLayout.LayoutParams(dp(9f), dp(9f)))
            addView(pillTitle)
            addView(pillStatusText)
            setOnClickListener { onToggleMinimize() }
        }

        val panelBg = GradientDrawable().apply {
            setColor(Color.argb(246, 20, 23, 28))
            setStroke(dp(1.5f), Color.rgb(58, 70, 88))
            cornerRadius = dpF(18f)
        }
        panelContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            elevation = dpF(14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(14f))
        }

        headerBar = buildHeaderBar()
        panelContainer.addView(headerBar, LinearLayout.LayoutParams(MATCH, dp(44f)))

        val tabsRow = buildTabSwitcher()
        val tabLp = LinearLayout.LayoutParams(MATCH, dp(40f)).apply { topMargin = dp(8f) }
        panelContainer.addView(tabsRow, tabLp)

        logsText = TextView(context).apply {
            setTextColor(Color.rgb(230, 235, 242))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSteps[fontStepIdx])
            typeface = Typeface.MONOSPACE
            setLineSpacing(dpF(3f), 1f)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        logsCountText = TextView(context).apply {
            setTextColor(Color.rgb(148, 158, 174))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        logsPane = buildLogsPane()

        hudCanvas = HudVectorCanvasView(context, density)
        hudFooterText = TextView(context).apply {
            setTextColor(Color.rgb(164, 176, 194))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(4f), dp(8f), dp(4f), dp(2f))
        }
        hudPane = buildHudPane()

        scriptsListBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        scriptsPane = ScrollView(context).apply {
            addView(scriptsListBox, ViewGroup.LayoutParams(MATCH, WRAP))
        }

        contentHolder.addView(logsPane, FrameLayout.LayoutParams(MATCH, MATCH))
        contentHolder.addView(hudPane, FrameLayout.LayoutParams(MATCH, MATCH))
        contentHolder.addView(scriptsPane, FrameLayout.LayoutParams(MATCH, MATCH))
        val contentLp = LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(8f) }
        panelContainer.addView(contentHolder, contentLp)

        rootFrame.addView(panelContainer, FrameLayout.LayoutParams(MATCH, MATCH))
        rootFrame.addView(pillContainer, FrameLayout.LayoutParams(WRAP, WRAP))
        setExpanded(true)
        selectTab(0)
    }

    fun setExpanded(expanded: Boolean) {
        panelContainer.visibility = if (expanded) View.VISIBLE else View.GONE
        pillContainer.visibility = if (expanded) View.GONE else View.VISIBLE
    }

    fun refreshContent(frame: OverlayFrameState, scriptSummaries: List<Pair<String, String>>) {
        val entries = SplicerLogHub.entries.value
        pillStatusText.text = "LIVE · ${entries.size}"
        logsCountText.text = "${entries.size} entries · ${fontSteps[fontStepIdx].toInt()}sp"
        val recent = entries.takeLast(30)
        logsText.text = if (recent.isEmpty()) {
            "No logs yet.\nRun Sandbox, Probe, or Bind Scripts."
        } else {
            recent.joinToString("\n") { "${it.timestamp} [${it.category.tag}] ${it.message}" }
        }
        hudCanvas.updateFrame(frame)
        hudFooterText.text = "Frame #${frame.frameSeq} · ${frame.primitives.size} prim(s)"
        rebuildScriptsList(scriptSummaries)
    }

    private fun buildHeaderBar(): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBox(Color.rgb(30, 35, 43), Color.rgb(48, 56, 68), 12f)
            setPadding(dp(10f), dp(4f), dp(6f), dp(4f))
        }
        val title = TextView(context).apply {
            text = "Splicer HUD"
            setTextColor(Color.rgb(106, 164, 214))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(headerBtn("A+", Color.rgb(236, 238, 242)) { cycleFontSize() })
        bar.addView(headerBtn("—", Color.rgb(180, 190, 204)) { onToggleMinimize() })
        bar.addView(headerBtn("✕", Color.rgb(217, 101, 95)) { onClose() })
        return bar
    }

    private fun headerBtn(label: String, fg: Int, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBox(Color.rgb(40, 47, 57), Color.rgb(66, 76, 92), 10f)
            layoutParams = LinearLayout.LayoutParams(dp(36f), dp(34f)).apply { leftMargin = dp(6f) }
            setOnClickListener { onClick() }
        }

    private fun buildTabSwitcher(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBox(Color.rgb(27, 31, 38), Color.rgb(46, 54, 66), 12f)
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        }
        listOf("Logs", "HUD", "Scripts").forEachIndexed { idx, label ->
            val btn = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setOnClickListener { selectTab(idx) }
            }
            tabButtons += btn
            row.addView(btn, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
        return row
    }

    private fun selectTab(idx: Int) {
        activeTab = idx
        tabButtons.forEachIndexed { i, btn ->
            val sel = i == idx
            btn.setTextColor(if (sel) Color.rgb(14, 18, 24) else Color.rgb(160, 170, 184))
            btn.background = if (sel) roundedBox(Color.rgb(106, 164, 214), Color.rgb(106, 164, 214), 9f) else null
        }
        logsPane.visibility = if (idx == 0) View.VISIBLE else View.GONE
        hudPane.visibility = if (idx == 1) View.VISIBLE else View.GONE
        scriptsPane.visibility = if (idx == 2) View.VISIBLE else View.GONE
    }

    private fun buildLogsPane(): LinearLayout {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            background = roundedBox(Color.rgb(15, 18, 23), Color.rgb(42, 49, 60), 12f)
            addView(logsText, ViewGroup.LayoutParams(MATCH, WRAP))
        }
        col.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, 0)
        }
        val clearBtn = TextView(context).apply {
            text = "Clear"
            setTextColor(Color.rgb(236, 238, 242))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBox(Color.rgb(44, 52, 64), Color.rgb(72, 84, 102), 8f)
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            setOnClickListener {
                SplicerLogHub.clear()
                logsText.text = "Logs cleared."
            }
        }
        footer.addView(logsCountText, LinearLayout.LayoutParams(0, WRAP, 1f))
        footer.addView(clearBtn)
        col.addView(footer, LinearLayout.LayoutParams(MATCH, WRAP))
        return col
    }

    private fun buildHudPane(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        hudCanvas.background = roundedBox(Color.rgb(15, 18, 23), Color.rgb(46, 54, 66), 12f)
        addView(hudCanvas, LinearLayout.LayoutParams(MATCH, 0, 1f))
        addView(hudFooterText, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun rebuildScriptsList(items: List<Pair<String, String>>) {
        scriptsListBox.removeAllViews()
        val fontSp = fontSteps[fontStepIdx]
        if (items.isEmpty()) {
            scriptsListBox.addView(TextView(context).apply {
                text = "No armed apps or bound .js scripts.\nBind scripts in Apps -> Target Details."
                setTextColor(Color.rgb(160, 170, 184))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
                setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
            })
            return
        }
        items.forEach { (title, detail) ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBox(Color.rgb(28, 33, 41), Color.rgb(52, 61, 75), 10f)
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            }
            card.addView(TextView(context).apply {
                text = title
                setTextColor(Color.rgb(236, 238, 242))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            card.addView(TextView(context).apply {
                text = detail
                setTextColor(Color.rgb(106, 164, 214))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (fontSp - 1.5f).coerceAtLeast(12f))
                typeface = Typeface.MONOSPACE
                setPadding(0, dp(2f), 0, 0)
            })
            val lp = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8f) }
            scriptsListBox.addView(card, lp)
        }
    }

    private fun cycleFontSize() {
        fontStepIdx = (fontStepIdx + 1) % fontSteps.size
        logsText.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSteps[fontStepIdx])
    }

    private fun roundedBox(fill: Int, stroke: Int, radiusDp: Float) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1f), stroke)
        cornerRadius = dpF(radiusDp)
    }

    private fun dp(v: Float): Int = (v * density).toInt().coerceAtLeast(1)
    private fun dpF(v: Float): Float = v * density

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
