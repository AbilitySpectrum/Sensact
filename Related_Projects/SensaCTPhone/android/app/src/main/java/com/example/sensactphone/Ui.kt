package com.example.sensactphone

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*

/** Native Android Views: no Compose or extra UI dependencies. */
object Ui {
    val navy = Color.rgb(20, 42, 65)
    val teal = Color.rgb(0, 112, 100)
    val red = Color.rgb(170, 40, 52)
    val amber = Color.rgb(156, 96, 0)
    val muted = Color.rgb(75, 89, 103)
    val background = Color.rgb(242, 246, 249)
    val border = Color.rgb(216, 226, 234)

    fun dp(c: Context, n: Int) = (n * c.resources.displayMetrics.density).toInt()

    fun shape(c: Context, color: Int, borderColor: Int? = null, radius: Int = 16) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius).toFloat()
            if (borderColor != null) setStroke(dp(c, 1), borderColor)
        }

    fun root(activity: Activity): LinearLayout {
        activity.window.statusBarColor = navy
        activity.window.navigationBarColor = navy

        val scroll = ScrollView(activity).apply {
            setBackgroundColor(Ui.background)
            isFillViewport = true
            fitsSystemWindows = true
        }

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 28))
        }

        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        return column
    }

    fun text(
        parent: LinearLayout,
        value: String,
        size: Float = 17f,
        bold: Boolean = false,
        color: Int = navy
    ): TextView {
        return TextView(parent.context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(0f, 1.08f)
            setPadding(0, dp(context, 5), 0, dp(context, 8))
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
    }

    fun centeredText(
        parent: LinearLayout,
        value: String,
        size: Float = 20f,
        bold: Boolean = false,
        color: Int = navy
    ): TextView = text(parent, value, size, bold, color).apply {
        gravity = Gravity.CENTER
        textAlignment = android.view.View.TEXT_ALIGNMENT_CENTER
    }

    fun card(parent: LinearLayout): LinearLayout = LinearLayout(parent.context).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(context, Color.WHITE, border)
        setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 18))
        val p = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 14) }
        parent.addView(this, p)
    }

    fun button(
        parent: LinearLayout,
        title: String,
        color: Int = navy,
        action: () -> Unit
    ): Button = Button(parent.context).apply {
        text = title
        isAllCaps = false
        textSize = 19f
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(context, 68)
        setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
        background = shape(context, color)
        contentDescription = title
        val p = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 11) }
        parent.addView(this, p)
        setOnClickListener { action() }
    }

    /** Extra-large action for controls the patient may need to touch directly. */
    fun patientButton(
        parent: LinearLayout,
        title: String,
        color: Int = navy,
        action: () -> Unit
    ): Button = Button(parent.context).apply {
        text = title
        isAllCaps = false
        textSize = 22f
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(context, 88)
        gravity = Gravity.CENTER
        setPadding(dp(context, 16), dp(context, 18), dp(context, 16), dp(context, 18))
        background = shape(context, color, radius = 18)
        contentDescription = title
        val p = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 13) }
        parent.addView(this, p)
        setOnClickListener { action() }
    }

    fun setButtonColor(button: Button, color: Int) {
        button.background = shape(button.context, color, radius = 18)
    }

    fun row(parent: LinearLayout) = LinearLayout(parent.context).apply {
        orientation = LinearLayout.HORIZONTAL
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    fun smallButton(parent: LinearLayout, title: String, action: () -> Unit) =
        Button(parent.context).apply {
            text = title
            isAllCaps = false
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            minHeight = dp(context, 56)
            contentDescription = title
            val p = LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(context, 2)
                marginEnd = dp(context, 2)
            }
            parent.addView(this, p)
            setOnClickListener { action() }
        }

    fun notice(parent: LinearLayout, value: String) = text(parent, value, 16f, false, muted)

    fun instruction(parent: LinearLayout, title: String, detail: String) {
        val box = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(context, Color.rgb(247, 250, 252), border, 12)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        }
        parent.addView(
            box,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(parent.context, 9) }
        )
        text(box, title, 19f, true, navy)
        text(box, detail, 17f, false, muted)
    }
}
