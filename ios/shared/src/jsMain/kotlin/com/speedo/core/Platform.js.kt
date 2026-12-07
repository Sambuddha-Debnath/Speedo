package com.speedo.core

internal actual fun nowMillis(): Long = kotlin.js.Date.now().toLong()
