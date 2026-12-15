package com.cammc.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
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
        valueText.textSize = 18f
        valueText.gravity = Gravity.CENTER
        valueText.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        valueText.setShadowLayer(6f, 0f, 1f, Color.argb(120, 0, 0, 0))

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

        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(field, LinearLayout.LayoutParams(0, (42 * dens).toInt(), 1f))
        val btnLp = LinearLayout.LayoutParams((66 * dens).toInt(), (42 * dens).toInt())
        btnLp.marginStart = (10 * dens).toInt()
        row.addView(setBtn, btnLp)

        val c = glass.content
        c.setPadding((16 * dens).toInt(), (10 * dens).toInt(), (16 * dens).toInt(), (12 * dens).toInt())
        c.addView(
            valueText,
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
        val rowLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        rowLp.topMargin = (4 * dens).toInt()
        c.addView(row, rowLp)

        addView(glass, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun submit() {
        val t = field.text.toString().trim()
        if (t.isNotEmpty()) onSubmit?.invoke(t)
    }

    fun setHintText(h: String) {
        field.hint = h
    }

    fun clearField() {
        field.setText("")
    }

    fun setBackdrop(bmp: Bitmap?) {
        glass.setBackdrop(bmp)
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
