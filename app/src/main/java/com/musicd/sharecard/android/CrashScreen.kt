package com.musicd.sharecard.android

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** What the last crash said, on screen until somebody closes it. */
object CrashScreen {

    private const val SIDE = 48
    private const val TOP = 64
    private const val WORDS_SP = 15f
    private const val TRACE_SP = 11f

    fun build(context: Context, crash: String, onDismiss: () -> Unit): View {
        val words = TextView(context).apply {
            text = context.getString(R.string.crash_intro)
            setTextColor(context.getColor(R.color.ink))
            textSize = WORDS_SP
            setPadding(0, 0, 0, SIDE / 2)
        }
        val trace = TextView(context).apply {
            text = crash
            setTextColor(context.getColor(R.color.ink_soft))
            textSize = TRACE_SP
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
        }
        val dismiss = Button(context).apply {
            text = context.getString(R.string.crash_dismiss)
            setOnClickListener { onDismiss() }
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(SIDE, TOP, SIDE, SIDE)
            addView(words)
            addView(
                ScrollView(context).apply { addView(trace) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            )
            addView(dismiss)
        }
    }
}
