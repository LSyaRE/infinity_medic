package com.luminesway.infinityclinic

class WasmPlatform : Platform {
    override val name: String = "Web with Kotlin/Wasm"
    override val commandKey: String? = webCommandKey(kotlinx.browser.window.navigator.userAgent)
    override val appKeyIsAlt = true
}

actual fun getPlatform(): Platform = WasmPlatform()
