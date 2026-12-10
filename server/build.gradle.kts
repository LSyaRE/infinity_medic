plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
}

group = "com.luminesway.infinityclinic"
version = providers.gradleProperty("clinic.version").get()
application {
    mainClass = "com.luminesway.infinityclinic.ApplicationKt"
}

dependencies {
    api(project(":core"))
    implementation(libs.logback)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    implementation(libs.ktor.serverAuth)
    implementation(libs.ktor.serverContentNegotiation)
    implementation(libs.ktor.serverCors)
    implementation(libs.ktor.serverStatusPages)
    implementation(libs.ktor.serverCallLogging)
    implementation(libs.ktor.serverBodyLimit)
    implementation(libs.ktor.serverForwardedHeader)
    implementation(libs.ktor.serverMetricsMicrometer)
    implementation(libs.micrometer.prometheus)
    implementation(libs.ktor.serializationKotlinxJson)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.sqlite.jdbc)
    implementation(libs.postgresql)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)
    implementation(libs.pdfbox)
    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
    testImplementation(libs.ktor.clientContentNegotiation)
}

// `gradlew :server:run` is for local development: enables auto-reload and the demo account. Packaged builds stay off.
tasks.named<JavaExec>("run") {
    systemProperty("io.ktor.development", "true")
}
