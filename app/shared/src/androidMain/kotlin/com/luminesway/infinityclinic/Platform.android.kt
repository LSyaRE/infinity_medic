package com.luminesway.infinityclinic

import android.os.Build

class AndroidPlatform : Platform {
    override val name: String = "Android ${Build.VERSION.SDK_INT}"

    // The emulator reaches the host machine's localhost through 10.0.2.2.
    override val serverUrl: String = "http://10.0.2.2:$SERVER_PORT"
    override val commandKey: String? = null
}

actual fun getPlatform(): Platform = AndroidPlatform()
