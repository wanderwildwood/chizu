package com.wanderwildwood.chizu.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import app.organicmaps.R

/*
 * How high a row must be for the text in it, measured from the phone's own font at the phone's own
 * text size.
 *
 * A row height written in sp does not do: from Android 14 on, sizes grow less the bigger they are,
 * so at a large text size 16sp text grows by a third and a 56sp row by next to nothing. And a font
 * may stand taller than Roboto.
 */
object TextRoom {
    private fun dp(context: Context, value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

    /** The height of one line of [sp] text, in pixels. */
    private fun line(context: Context, sp: Float): Int {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.typeface = Typeface.DEFAULT
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
        return paint.fontMetricsInt.run { bottom - top }
    }

    /** The row of buttons under a place: a whole 24dp icon over one line of words. */
    @JvmStatic
    fun placeButtons(context: Context): Int {
        val res = context.resources
        val around = 2 * res.getDimension(R.dimen.margin_quarter) + res.getDimension(R.dimen.margin_eighth)
        val needed = Math.ceil((dp(context, 24f) + around).toDouble()).toInt() + line(context, 16f)
        return maxOf(res.getDimensionPixelSize(R.dimen.place_page_buttons_height), needed)
    }

    /** The choice between two routes: a name over its time and distance. */
    fun routeChoice(context: Context): Int =
        maxOf(dp(context, 56f).toInt(), 2 * line(context, 16f) + (2 * dp(context, 4f)).toInt())
}
