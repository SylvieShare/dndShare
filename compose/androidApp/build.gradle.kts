import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.dndshare.preview"
    compileSdk = 37
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("../texture/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    defaultConfig {
        applicationId = "ru.dndshare.preview"
        minSdk = 26
        targetSdk = 37
        versionCode = 35
        versionName = "0.2.33"
    }
    buildTypes {
        // Preserve the existing Preview signing identity for updates on test devices.
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
        create("smoke") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".smoke"
            matchingFallbacks += "debug"
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(project(":shared"))
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}

// Only the explicit release task transfers APKs. Unit tests and local builds stay local.
tasks.register<Exec>("publishAdminShare") {
    group = "publishing"
    description = "Build and verify the signed dndshare-preview APK for the private AdminShare catalogue"
    dependsOn("assemblePreview", "lintPreview", ":shared:testAndroidHostTest")
    val publisher = providers.environmentVariable("ADMINSHARE_PUBLISHER").orElse(
        providers.environmentVariable("LOCALAPPDATA").map {
            "$it/SylvieShare/AdminShare/Publisher/deploy/publish.py"
        }
    )
    val apk = layout.buildDirectory.file("outputs/apk/preview/androidApp-preview.apk")
    val checkOnly = providers.gradleProperty("adminShareCheckOnly").map { it.toBooleanStrict() }.orElse(false)
    val python = providers.environmentVariable("ADMINSHARE_PYTHON").orElse("python")
    doFirst {
        val script = publisher.orNull?.let { File(it) }
        require(script != null && script.isFile) { "Install the AdminShare publisher or set ADMINSHARE_PUBLISHER" }
        commandLine(python.get(), "-I", script.absolutePath, "dndshare-preview", apk.get().asFile.absolutePath)
        if (checkOnly.get()) args("--check-only")
    }
}
