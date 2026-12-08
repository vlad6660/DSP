package app.carsound

import android.app.AlertDialog
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Окна (подтверждения, выбор из списка, вопросы) — в стиле приложения, а не серые окна Android:
 * фон и рамка карточек текущей темы, скруглённые углы, свои цвета текста и кнопок (кнопки — пилюлями, без КАПСА).
 */
class AppAlert(ctx: Context) : AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert) {
    override fun create(): AlertDialog { val d = super.create(); d.setOnShowListener { runCatching { style(d) } }; return d }
    companion object {
        fun style(d: AlertDialog) {
            val res = d.context.resources; val dp = res.displayMetrics.density
            val bg = if (Prem.on) Prem.SHEET else if (Dsp.on) 0xFF0D1B29.toInt() else if (Skin.glass) 0xFF171A2B.toInt() else C.card
            d.window?.setBackgroundDrawable(GradientDrawable().apply { setColor(bg); cornerRadius = 22 * dp; setStroke(maxOf(1, (1 * dp).toInt()), C.line) })
            res.getIdentifier("alertTitle", "id", "android").takeIf { it != 0 }?.let { id -> d.findViewById<TextView>(id)?.apply { setTextColor(C.text); typeface = android.graphics.Typeface.DEFAULT_BOLD } }
            d.findViewById<TextView>(android.R.id.message)?.apply { setTextColor(C.text); setLineSpacing(2 * dp, 1f) }
            for ((w, main) in listOf(AlertDialog.BUTTON_POSITIVE to true, AlertDialog.BUTTON_NEGATIVE to false, AlertDialog.BUTTON_NEUTRAL to false)) d.getButton(w)?.apply {
                isAllCaps = false; setTextColor(if (main) C.acc else C.text)
                background = GradientDrawable().apply { setColor(if (main) (C.acc and 0x00FFFFFF) or 0x26000000 else (C.text and 0x00FFFFFF) or 0x12000000); cornerRadius = 99 * dp; setStroke(maxOf(1, (1 * dp).toInt()), if (main) (C.acc and 0x00FFFFFF) or 0x66000000 else C.line) }
                setPadding((16 * dp).toInt(), (6 * dp).toInt(), (16 * dp).toInt(), (6 * dp).toInt())
                (layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginStart = (6 * dp).toInt(); layoutParams = it } }
            // список (выбор из вариантов): каждый вариант — отдельная кнопка-плашка с промежутками, а не голый текст
            d.listView?.let { lv -> lv.divider = android.graphics.drawable.ColorDrawable(0); lv.dividerHeight = (8 * dp).toInt()
                lv.selector = android.graphics.drawable.ColorDrawable(0); lv.setPadding((16 * dp).toInt(), (4 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt()); lv.clipToPadding = false
                fun tint(v: View) { if (v is TextView) v.setTextColor(C.text) else if (v is ViewGroup) for (i in 0 until v.childCount) tint(v.getChildAt(i)) }
                fun pill(v: View) { tint(v)
                    v.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((C.acc and 0x00FFFFFF) or 0x40000000),
                        GradientDrawable().apply { setColor((C.text and 0x00FFFFFF) or 0x10000000); cornerRadius = 16 * dp; setStroke(maxOf(1, (1 * dp).toInt()), C.line) }, null)
                    v.setPadding((16 * dp).toInt(), (9 * dp).toInt(), (16 * dp).toInt(), (9 * dp).toInt()); v.minimumHeight = (44 * dp).toInt() }
                for (i in 0 until lv.childCount) pill(lv.getChildAt(i))
                lv.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener { override fun onChildViewAdded(p: View?, c: View?) { c?.let { pill(it) } }; override fun onChildViewRemoved(p: View?, c: View?) {} }) }
        }
    }
}
