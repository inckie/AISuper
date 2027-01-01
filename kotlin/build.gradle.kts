plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.composeHotReload) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
}

// Root helper tasks
tasks.register("runRelease") {
    group = "application"
    description = "Run the release build for the desktop Compose app (delegates to :composeApp:runRelease)"
    dependsOn(":composeApp:runRelease")
}

// Applets save their values in the home folder. Tests get an empty one, so that they neither read nor change those of the user.
subprojects {
    tasks.withType<Test>().configureEach {
        systemProperty("user.home", temporaryDir.path)
    }
}
