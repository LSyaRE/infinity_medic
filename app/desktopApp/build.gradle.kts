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
        }
    }
}
