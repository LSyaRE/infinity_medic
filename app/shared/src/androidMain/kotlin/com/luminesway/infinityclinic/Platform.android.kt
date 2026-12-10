package com.luminesway.infinityclinic

import android.os.Build

class AndroidPlatform : Platform {
    override val name: String = "Android ${Build.VERSION.SDK_INT}"

    // Release builds: the URL they were built with (F2 T6). Otherwise the emulator reaches the host's localhost through 10.0.2.2.
    override val serverUrl: String = defaultServerUrl(BUILD_SERVER_URL, "http://10.0.2.2:$SERVER_PORT")
    override val commandKey: String? = null
    override val hasSystemBack: Boolean = true
}

actual fun getPlatform(): Platform = AndroidPlatform()
