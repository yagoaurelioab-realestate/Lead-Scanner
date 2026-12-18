package com.yourkeys.leadscanner

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Cores e pequenos construtores de tela, para não depender de layouts XML. */
object Ui {
    val BG = 0xFF0F1318.toInt()
    val CARD = 0xFF181D24.toInt()
    val BORDER = 0xFF262C35.toInt()
    val TEXT = 0xFFF3F1EC.toInt()
    val MUTED = 0xFFA3A9B3.toInt()
    val GOLD = 0xFFD4AF6A.toInt()
    val DARK = 0xFF14110A.toInt()
    val HOT = 0xFFE8772A.toInt()
    val HOT_BG = 0xFFFDE7D6.toInt()
    val HOT_FG = 0xFF8A3A06.toInt()
    val WARM_BG = 0xFFDDEBF8.toInt()
    val WARM_FG = 0xFF1D4E80.toInt()
    val GREEN = 0xFF7FD1A8.toInt()
    val GRAY = 0xFF3A424E.toInt()

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun rounded(ctx: Context, color: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
            if (stroke != null) setStroke(dp(ctx, 1), stroke)
        }

    fun text(ctx: Context, s: String, sizeSp: Float = 15f, color: Int = TEXT, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(ctx: Context, label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            minHeight = dp(ctx, 52)
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            if (primary) {
                setTextColor(DARK)
                background = rounded(ctx, GOLD, 16)
            } else {
                setTextColor(TEXT)
                background = rounded(ctx, CARD, 16, BORDER)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun badge(ctx: Context, label: String, bg: Int, fg: Int): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(fg)
            background = rounded(ctx, bg, 999)
            setPadding(dp(ctx, 9), dp(ctx, 3), dp(ctx, 9), dp(ctx, 3))
        }

    fun vertical(ctx: Context, gapDp: Int = 0): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            if (gapDp > 0) {
                showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
                dividerDrawable = GradientDrawable().apply { setSize(1, dp(ctx, gapDp)); setColor(0x00000000) }
            }
        }

    fun horizontal(ctx: Context, gapDp: Int = 0): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (gapDp > 0) {
                showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
                dividerDrawable = GradientDrawable().apply { setSize(dp(ctx, gapDp), 1); setColor(0x00000000) }
            }
        }

    fun card(ctx: Context, gapDp: Int = 10): LinearLayout =
        vertical(ctx, gapDp).apply {
            background = rounded(ctx, CARD, 18, BORDER)
            setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 16))
        }

    fun matchWidth(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun weight(w: Float = 1f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w)

    fun levelColors(level: String): Pair<Int, Int> = when (level) {
        "QUENTE" -> HOT_BG to HOT_FG
        "MORNO" -> WARM_BG to WARM_FG
        "PERFIL" -> GOLD to DARK
        else -> GRAY to TEXT
    }
}
