package com.yourkeys.leadscanner

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Bolha flutuante sobre o Instagram/TikTok. Usa a janela de acessibilidade,
 * então não precisa da permissão "sobrepor a outros apps".
 */
class BubbleOverlay(private val ctx: Context, private val listener: Listener) {

    interface Listener {
        fun onSaveScreen()
        fun onCaptureProfile()
        fun onOpenApp()
        fun onCopyDiagnostic()
        fun onOpenKeywords()
    }

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val bubbleSize = Ui.dp(ctx, 60)
    private val panelWidth = Ui.dp(ctx, 300)

    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var panelTitle: TextView? = null
    private var panelPreview: TextView? = null
    private var readCount = 0
    private var preview: List<String> = emptyList()
    private var hot = 0
    private var warm = 0

    private val bubbleParams = WindowManager.LayoutParams(
        bubbleSize,
        bubbleSize,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = ctx.resources.displayMetrics.widthPixels - bubbleSize - Ui.dp(ctx, 16)
        y = (ctx.resources.displayMetrics.heightPixels * 0.55).toInt()
    }

    private val panelParams = WindowManager.LayoutParams(
        panelWidth,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    var lastError: String = ""

    fun isShowing(): Boolean = bubble != null

    fun show() {
        if (bubble != null) return
        val v = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            contentDescription = "Lead Scanner"
            elevation = Ui.dp(ctx, 8).toFloat()
        }
        v.setOnTouchListener(DragListener())
        try {
            wm.addView(v, bubbleParams)
            bubble = v
            lastError = ""
            paint()
        } catch (e: Exception) {
            bubble = null
            lastError = e.toString()
        }
    }

    fun hide() {
        hidePanel()
        bubble?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bubble = null
    }

    fun update(hotCount: Int, warmCount: Int, read: Int, previewLines: List<String>) {
        hot = hotCount
        warm = warmCount
        readCount = read
        preview = previewLines
        paint()
    }

    private fun paint() {
        val b = bubble ?: return
        b.text = hot.toString()
        val color = if (hot > 0) Ui.GOLD else Ui.GRAY
        b.setTextColor(if (hot > 0) Ui.DARK else Ui.TEXT)
        b.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(Ui.dp(ctx, 2), 0x55FFFFFF)
        }
        panelTitle?.text = "$hot quentes · $warm mornos · $readCount comentários lidos"
        panelPreview?.text = if (preview.isEmpty()) {
            "Nenhum comentário lido nesta tela ainda. Role um pouco os comentários."
        } else {
            preview.joinToString("\n")
        }
    }

    private fun togglePanel() {
        if (panel != null) hidePanel() else showPanel()
    }

    private fun showPanel() {
        if (panel != null) return
        val p = Ui.vertical(ctx, 8).apply {
            background = Ui.rounded(ctx, 0xF213171D.toInt(), 18, Ui.BORDER)
            setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 14), Ui.dp(ctx, 14), Ui.dp(ctx, 14))
            elevation = Ui.dp(ctx, 10).toFloat()
        }
        val title = Ui.text(ctx, "", 15f, Ui.TEXT, true)
        panelTitle = title
        p.addView(Ui.text(ctx, "Lead Scanner v${AppInfo.VERSION} · lendo a tela", 12f, Ui.MUTED))
        p.addView(title)
        val prev = Ui.text(ctx, "", 11f, 0xFFC9CDD4.toInt())
        panelPreview = prev
        p.addView(prev)
        p.addView(Ui.button(ctx, "Salvar leads desta tela", primary = true) {
            hidePanel(); listener.onSaveScreen()
        }, Ui.matchWidth())
        p.addView(Ui.button(ctx, "Capturar contato do perfil") {
            hidePanel(); listener.onCaptureProfile()
        }, Ui.matchWidth())
        p.addView(Ui.button(ctx, "Palavras-chave") {
            hidePanel(); listener.onOpenKeywords()
        }, Ui.matchWidth())
        p.addView(Ui.button(ctx, "Abrir Lead Scanner") {
            hidePanel(); listener.onOpenApp()
        }, Ui.matchWidth())
        p.addView(Ui.button(ctx, "Copiar diagnóstico desta tela") {
            hidePanel(); listener.onCopyDiagnostic()
        }, Ui.matchWidth())
        p.addView(Ui.button(ctx, "Fechar") { hidePanel() }, Ui.matchWidth())

        positionPanel()
        try {
            wm.addView(p, panelParams)
            panel = p
            paint()
        } catch (e: Exception) {
            panel = null
            panelTitle = null
            panelPreview = null
        }
    }

    private fun hidePanel() {
        panel?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        panel = null
        panelTitle = null
        panelPreview = null
    }

    private fun positionPanel() {
        val screenH = ctx.resources.displayMetrics.heightPixels
        val screenW = ctx.resources.displayMetrics.widthPixels
        val estimatedH = Ui.dp(ctx, 560)
        panelParams.x = (bubbleParams.x + bubbleSize - panelWidth)
            .coerceIn(Ui.dp(ctx, 8), (screenW - panelWidth - Ui.dp(ctx, 8)).coerceAtLeast(0))
        panelParams.y = if (bubbleParams.y > screenH / 2) {
            (bubbleParams.y - estimatedH - Ui.dp(ctx, 8)).coerceAtLeast(Ui.dp(ctx, 24))
        } else {
            bubbleParams.y + bubbleSize + Ui.dp(ctx, 8)
        }
        panel?.let { try { wm.updateViewLayout(it, panelParams) } catch (e: Exception) { } }
    }

    private inner class DragListener : View.OnTouchListener {
        private var startX = 0
        private var startY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var moved = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = bubbleParams.x
                    startY = bubbleParams.y
                    touchX = e.rawX
                    touchY = e.rawY
                    moved = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - touchX).toInt()
                    val dy = (e.rawY - touchY).toInt()
                    if (abs(dx) > Ui.dp(ctx, 6) || abs(dy) > Ui.dp(ctx, 6)) moved = true
                    if (moved) {
                        bubbleParams.x = startX + dx
                        bubbleParams.y = startY + dy
                        try { wm.updateViewLayout(v, bubbleParams) } catch (e: Exception) { }
                        positionPanel()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        v.performClick()
                        togglePanel()
                    }
                    return true
                }
            }
            return false
        }
    }
}
