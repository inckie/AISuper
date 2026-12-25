plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

apply(from = rootProject.file("gradle/signing.gradle.kts"))

@Suppress("UNCHECKED_CAST")
val signingConfigMap = project.extra["signingConfigMap"] as? Map<String, String>

android {
    namespace = "com.damn.aisuper.androidapp"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.damn.aisuper.androidapp"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    signingConfigs {
        if (signingConfigMap != null) {
            create("config") {
                storeFile = file(signingConfigMap.getValue("keystore_path"))
                storePassword = signingConfigMap.getValue("keystore_password")
                keyAlias = signingConfigMap.getValue("key_alias")
                keyPassword = signingConfigMap.getValue("key_password")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("config") ?: signingConfigs.getByName("debug")
        }
        getByName("debug") {
            signingConfig = signingConfigs.findByName("config") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }

    // Applet reference for the in-app AI agent: knowledge base articles, sample applets, script API types
    sourceSets.getByName("main").assets.directories.addAll(
        listOf("../../.agents/knowledge", "../../.agents/sample-applets", "../../modules-ts/types")
    )
}

val samsungHealthAar = (findProperty("samsungHealthAarPath")?.toString()
    ?: System.getenv("SAMSUNG_HEALTH_AAR_PATH"))
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }
    ?: rootProject.file("../externals/samsung-health-data-api-1.1.0.aar")

dependencies {
    implementation(project(":composeApp"))
    implementation(project(":shared"))
    if (samsungHealthAar.exists()) {
        implementation(files(samsungHealthAar))
        implementation(libs.gson)
        implementation(libs.kotlin.parcelize.runtime)
    }
    debugImplementation(libs.compose.uiTooling)
    debugImplementation(libs.compose.uiToolingPreview)
}
