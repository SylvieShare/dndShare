plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.dndshare.preview"
    compileSdk = 37
    defaultConfig {
        applicationId = "ru.dndshare.preview"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0"
        val feed = providers.gradleProperty("previewUpdateFeed").orElse("").get()
        require(feed.isEmpty() || feed.matches(Regex("https://[a-zA-Z0-9.-]+/[a-zA-Z0-9_./-]+[.]json")))
        buildConfigField("String", "UPDATE_FEED", "\"$feed\"")
    }
    buildTypes {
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.core:core:1.18.0")
    testImplementation("org.json:json:20250517")
    testImplementation("junit:junit:4.13.2")
}
