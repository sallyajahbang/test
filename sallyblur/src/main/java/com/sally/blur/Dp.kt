package com.sally.blur

import android.content.Context

internal fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
