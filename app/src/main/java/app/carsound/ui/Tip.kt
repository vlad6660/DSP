package app.carsound

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Всплывающая подсказка внутри окна приложения — вместо системного Toast.
 * Системный на Android 12+ показывает не больше двух строк и обрезает остальное «…» — длинные пояснения не читались.
 * Здесь текст виден целиком (сколько строк нужно), висит тем дольше, чем он длиннее, закрывается касанием.
 * Вне окна приложения (сервис, открыт диалог) — обычный Toast.
 */
object Tip {
    private val h = Handler(Looper.getMainLooper())
    private var cur: View? = null
    private var hide: Runnable? = null

    @JvmStatic @JvmOverloads
    fun show(ctx: Context, text: CharSequence, long: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) { h.post { show(ctx, text, long) }; return }
        val act = ctx as? Activity
        val root = act?.takeIf { !it.isFinishing && !it.isDestroyed && it.hasWindowFocus() }?.findViewById<ViewGroup>(android.R.id.content)
        if (act == null || root == null || root.width <= 0) { runCatching { Toast.makeText(ctx.applicationContext, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }; return }
        drop()
        val den = act.resources.displayMetrics.density; val k = Ui.k
        fun dp(v: Number) = (v.toFloat() * den * k + 0.5f).toInt()
        val wide = root.width > root.height
        val tv = TextView(act).apply {
            this.text = text; textSize = maxOf(12.5f, 14f * k); setTextColor(0xFFF2F4F8.toInt()); setLineSpacing(0f, 1.15f)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            background = GradientDrawable().apply { setColor(0xF2171A23.toInt()); cornerRadius = dp(16).toFloat(); setStroke(maxOf(1, dp(1)), 0x40FFFFFF) }
            elevation = 40 * den; translationZ = 40 * den
            maxWidth = minOf(root.width - dp(28), (560 * den).toInt())
            isClickable = true; setOnClickListener { drop() }
            alpha = 0f
        }
        // над нижней панелью навигации (телефон стоя) / у нижнего края (широкий экран)
        val lp = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = if (wide) dp(18) else dp(104); leftMargin = dp(14); rightMargin = dp(14) }
        runCatching { root.addView(tv, lp) }.onFailure { runCatching { Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).show() }; return }
        cur = tv; tv.animate().alpha(1f).setDuration(140).start()
        runCatching { tv.announceForAccessibility(text) }
        // время чтения: ~55 мс на знак, не меньше 2,5 с (длинные — от 3,5 с) и не больше 12 с
        val ms = (1500L + 55L * text.length).coerceIn(if (long) 3500L else 2500L, 12000L)
        hide = Runnable { fade(tv) }.also { h.postDelayed(it, ms) }
    }

    /** Убрать подсказку сразу (новая подсказка, смена экрана). */
    @JvmStatic fun drop() { hide?.let { h.removeCallbacks(it) }; hide = null; cur?.let { v -> (v.parent as? ViewGroup)?.removeView(v) }; cur = null }

    private fun fade(v: View) { if (cur === v) { cur = null; hide = null }
        runCatching { v.animate().alpha(0f).setDuration(220).withEndAction { (v.parent as? ViewGroup)?.removeView(v) }.start() }.onFailure { (v.parent as? ViewGroup)?.removeView(v) } }
}
