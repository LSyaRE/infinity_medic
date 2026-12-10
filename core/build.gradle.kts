import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    iosArm64()
    iosSimulatorArm64()
    jvm()
    js {
        browser()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }
    android {
        namespace = "com.luminesway.infinityclinic.core"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
        androidResources {
            enable = true
        }
        withHostTest {
            isIncludeAndroidResources = true
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serializationJson)
            api(libs.kotlinx.datetime)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

// A06: APP_VERSION comes from the clinic.version Gradle property, the single source of the app's version.
val generateVersion by tasks.registering {
    val version = providers.gradleProperty("clinic.version")
    val out = layout.buildDirectory.dir("generated/version/commonMain/kotlin")
    inputs.property("version", version)
    outputs.dir(out)
    doLast {
        out.get().file("com/luminesway/infinityclinic/BuildVersion.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("package com.luminesway.infinityclinic\n\n/** This build's version, from the clinic.version Gradle property (A06). */\nconst val APP_VERSION = \"${version.get()}\"\n")
        }
    }
}
kotlin.sourceSets.commonMain { kotlin.srcDir(generateVersion) }
