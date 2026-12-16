package com.cammc.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class ValuePanel(context: Context) : FrameLayout(context) {
    private val dens = context.resources.displayMetrics.density
    private val glass = GlassPanel(context, 22)
    val valueText = TextView(context)
    val slider = GlassSlider(context)
    val field = GlassField(context)
    private val setBtn = TextView(context)
    var onSubmit: ((String) -> Unit)? = null

    init {
        valueText.setTextColor(Color.WHITE)
        valueText.textSize = 15f
        valueText.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        valueText.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        valueText.setSingleLine(true)
        valueText.ellipsize = TextUtils.TruncateAt.END
        valueText.setShadowLayer(5f, 0f, 1f, Color.argb(120, 0, 0, 0))

        setBtn.text = "SET"
        setBtn.setTextColor(Color.WHITE)
        setBtn.textSize = 13f
        setBtn.gravity = Gravity.CENTER
        setBtn.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setBtn.background = Glass.make(dens, Color.parseColor("#2979FF"), false, 14)
        Glass.pressable(setBtn)
        setBtn.setOnClickListener { submit() }

        field.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        val rowH = (38 * dens).toInt()
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(valueText, LinearLayout.LayoutParams(0, rowH, 1f))
        val fieldLp = LinearLayout.LayoutParams((104 * dens).toInt(), rowH)
        fieldLp.marginStart = (8 * dens).toInt()
        row.addView(field, fieldLp)
        val btnLp = LinearLayout.LayoutParams((56 * dens).toInt(), rowH)
        btnLp.marginStart = (8 * dens).toInt()
        row.addView(setBtn, btnLp)

        val c = glass.content
        c.setPadding((14 * dens).toInt(), (8 * dens).toInt(), (14 * dens).toInt(), (8 * dens).toInt())
        c.addView(
            row,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        c.addView(
            slider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        addView(glass, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun submit() {
        val t = field.text.toString().trim()
        if (t.isNotEmpty()) onSubmit?.invoke(t)
    }

    fun setHintText(h: String) {
        val i = h.indexOf("e.g.")
        field.hint = if (i >= 0) h.substring(i).trim() else "type value"
    }

    fun clearField() {
        field.setText("")
    }

    fun setBackdrop(bmp: Bitmap?) {
    }

    fun hideKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(field.windowToken, 0)
        } catch (e: Exception) {
        }
        field.clearFocus()
    }
}
