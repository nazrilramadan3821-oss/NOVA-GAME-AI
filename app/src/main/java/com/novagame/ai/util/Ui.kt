package com.novagame.ai.util

import android.content.Context

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
