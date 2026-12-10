import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization) // the sync state (SyncState) is saved as JSON
}

compose.resources {
    packageOfResClass = "com.luminesway.infinityclinic.resources"
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    jvm()
    js {
        browser()
        binaries.executable()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }
    android {
        namespace = "com.luminesway.infinityclinic.app.shared"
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
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }
    sourceSets {
        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
            implementation(libs.ktor.clientOkhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.clientDarwin)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.clientOkhttp)
            implementation(libs.jna.platform) // Windows DPAPI, which protects the local database key (R-23)
            implementation(libs.pdfbox) // signs the server's PDFs on this computer (R-45)
            implementation(libs.bouncycastle.pkix)
        }
        webMain.dependencies {
            implementation(libs.ktor.clientJs)
        }
        commonMain.dependencies {
            api(project(":core"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.navigationevent.compose)
            implementation(libs.kotlinx.datetime)
            implementation(libs.ktor.clientCore)
            implementation(libs.ktor.clientContentNegotiation)
            implementation(libs.ktor.serializationKotlinxJson)
            implementation(libs.filekit.dialogs.compose)
            implementation(libs.qrose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jsMain.dependencies {
            implementation(libs.wrappers.browser)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.testRunner)
        }
    }
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}

// F2 T6, R-23: release builds bake the central server's URL with -Pclinic.serverUrl=https://…; without it, "" (dev).
val generateBuildServer by tasks.registering {
    val url = providers.gradleProperty("clinic.serverUrl").orElse("")
    val out = layout.buildDirectory.dir("generated/buildServer/commonMain/kotlin")
    inputs.property("url", url)
    outputs.dir(out)
    doLast {
        val value = url.get().trim().trimEnd('/')
        if (value.isNotEmpty() && !value.startsWith("https://")) error("clinic.serverUrl must be https://")
        out.get().file("com/luminesway/infinityclinic/BuildServer.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("package com.luminesway.infinityclinic\n\n/** The server this build goes to by default, from the clinic.serverUrl Gradle property; \"\" in development (F2 T6). */\ninternal const val BUILD_SERVER_URL = \"$value\"\n")
        }
    }
}
kotlin.sourceSets.commonMain { kotlin.srcDir(generateBuildServer) }
