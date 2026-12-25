plugins {
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlinSerialization)
    application
}

group = "com.damn.aisuper"
version = "0.1.0"

application {
    mainClass = "com.damn.aisuper.server.ServerMainKt"
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":applet-provider"))

    implementation(libs.kotlinx.serialization.json)

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.server.sse)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.serialization.kotlinx.json)

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)

    testImplementation(libs.kotlin.testJunit)
}

tasks.test {
    inputs.file(rootDir.resolve("../packages/applet-web-runtime/tests/session-message.json"))
}
