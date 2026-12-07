package com.speedo.core

/** The wall clock. Android (JVM) version; the iPhone build has its own. */
internal fun nowMillis(): Long = System.currentTimeMillis()
