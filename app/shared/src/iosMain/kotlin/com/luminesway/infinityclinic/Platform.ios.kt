package com.luminesway.infinityclinic

import platform.UIKit.UIDevice

class IOSPlatform : Platform {
    override val name: String = UIDevice.currentDevice.systemName() + " " + UIDevice.currentDevice.systemVersion
    override val commandKey: String? = null
}

actual fun getPlatform(): Platform = IOSPlatform()
