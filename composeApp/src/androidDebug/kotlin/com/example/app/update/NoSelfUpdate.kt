package com.example.app.update

import android.content.Context

/** No update check in a debug build — it is not installed from Play nor from GitHub (see [SelfUpdate]). */
@Suppress("UNUSED_PARAMETER")
fun createSelfUpdate(context: Context): SelfUpdate? = null
