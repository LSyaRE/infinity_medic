import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(project(":app:shared"))
    implementation(project(":server")) // runs inside the app, so the desktop keeps its data on this computer

    implementation(libs.compose.ui)
    implementation(libs.kotlinx.coroutinesSwing)

    implementation(libs.compose.uiToolingPreview)

    // SyncTest runs two real servers: this computer's and a remote one.
    testImplementation(libs.kotlin.testJunit)
    // A09: the restore tests change a server's database behind its back.
    testImplementation(libs.exposed.core)
    testImplementation(libs.exposed.jdbc)
}

compose.desktop {
    application {
        mainClass = "com.luminesway.infinityclinic.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "com.luminesway.infinityclinic"
            packageVersion = providers.gradleProperty("clinic.version").get()
            // F2 T6: icons from brand/build_logo.py; installers of a new version replace the old one in place.
            val icons = rootProject.layout.projectDirectory.dir("brand/out")
            windows {
                // Fixed forever: a new MSI with the same id upgrades the installed app instead of installing beside it.
                upgradeUuid = "7a9fcf0b-7ae6-434e-94a1-6bcfbbb735bd"
                iconFile.set(icons.file("icon.ico"))
                // Signing with signtool: docs/operacion/despliegue.md.
            }
            macOS {
                iconFile.set(icons.file("icon.icns"))
                signing {
                    sign.set(providers.environmentVariable("MAC_SIGN_IDENTITY").isPresent)
                    identity.set(providers.environmentVariable("MAC_SIGN_IDENTITY"))
                }
            }
            linux {
                iconFile.set(icons.file("icon.png"))
            }
        }
    }
}
