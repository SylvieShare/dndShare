import java.io.File
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val previewVersion = Properties().apply {
    val config = providers.fileContents(rootProject.layout.projectDirectory.file("preview-version.xcconfig")).asText.get()
    load(config.reader())
}

android {
    namespace = "ru.dndshare.preview"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("../texture/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    defaultConfig {
        applicationId = "ru.dndshare.preview"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 26
        targetSdk = 37
        versionCode = previewVersion.getValue("CURRENT_PROJECT_VERSION").toString().toInt()
        versionName = previewVersion.getValue("MARKETING_VERSION").toString()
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
    testBuildType = "smoke"
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
val sheetLibs = layout.buildDirectory.dir("generated/sheetEngine/jniLibs")
val buildSheetEngine = tasks.register<Exec>("buildSheetEngine") {
    val root = rootProject.projectDir.parentFile
    val ndk = androidComponents.sdkComponents.ndkDirectory
    inputs.files(fileTree(root.resolve("internal/sheetrules")),fileTree(root.resolve("internal/cyberpunkred")), fileTree(root.resolve("compose/engine/native")),
        root.resolve("compose/engine/build.py"), root.resolve("go.mod"), root.resolve("go.sum"))
    inputs.property("ndk",ndk.get().asFile.absolutePath)
    outputs.dir(sheetLibs)
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        root.resolve("compose/engine/build.py"), "android", sheetLibs.get().asFile, ndk.get().asFile)
}
android.sourceSets["main"].jniLibs.srcDir(sheetLibs.get().asFile)
tasks.named("preBuild").configure { dependsOn(buildSheetEngine) }

val sharedModule = project(":shared")

dependencies {
    implementation(sharedModule)
    constraints {
        // Instrumentation shares the app's dependency versions. AndroidX Test needs 1.2.
        add("smokeImplementation", "androidx.concurrent:concurrent-futures:1.2.0")
    }
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4-android:1.13.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.window:window:1.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}

// The Compose Android copy task can retain removed files in incremental
// builds. Check the signed archive itself against the current Sync output.
val artwork = sharedModule.layout.buildDirectory.dir("generated/dndArtwork")
val previewArchive = layout.buildDirectory.file("outputs/apk/preview/androidApp-preview.apk")
val verifyPreviewResources = tasks.register("verifyPreviewResources") {
    group = "verification"
    description = "Compare packaged Compose artwork and data with the generated common resources"
    dependsOn("assemblePreview", ":shared:prepareDndArtwork")
    inputs.dir(artwork)
    inputs.file(previewArchive)
    doLast {
        val root = artwork.get().asFile
        val files = root.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(root).invariantSeparatorsPath }
        check(files.isNotEmpty()) { "No common resources" }
        ZipFile(previewArchive.get().asFile).use { apk ->
            val prefix = "assets/composeResources/ru.dndshare.resources/"
            val entries = apk.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(prefix) }.toList()
            for (abi in listOf("arm64-v8a","armeabi-v7a","x86","x86_64")) {
                check(apk.getEntry("lib/$abi/libdndsheet.so") != null) { "Missing sheet engine for $abi" }
            }
            val actual = entries.associateBy { it.name.removePrefix(prefix) }
            check(actual.size == entries.size && actual.keys == files.keys) {
                "Preview resource mismatch. Missing "+(files.keys - actual.keys)+
                    ", extra "+(actual.keys - files.keys)+
                    ". Rebuild with :shared:cleanCopyAndroidMainComposeResourcesToAndroidAssets :androidApp:verifyPreviewResources"
            }
            for ((path, file) in files) {
                val entry = actual.getValue(path)
                check(file.length() == entry.size && apk.getInputStream(entry).use { it.readBytes().contentEquals(file.readBytes()) }) {
                    "Packaged resource differs from its source: $path"
                }
            }
        }
        logger.lifecycle("Preview APK verified: "+files.size+" shared resources")
    }
}

// Only the explicit release task transfers APKs. Unit tests and local builds stay local.
tasks.register<Exec>("publishAdminShare") {
    group = "publishing"
    description = "Build and verify the signed dndshare-preview APK for the private AdminShare catalogue"
    dependsOn(verifyPreviewResources, "lintPreview", ":shared:testAndroidHostTest")
    val publisher = providers.environmentVariable("ADMINSHARE_PUBLISHER").orElse(
        providers.environmentVariable("LOCALAPPDATA").map {
            "$it/SylvieShare/AdminShare/Publisher/deploy/publish.py"
        }
    )
    val apk = previewArchive
    val retention = rootProject.file("../scripts/release/preview-retention.ps1")
    val checkOnly = providers.gradleProperty("adminShareCheckOnly").map { it.toBooleanStrict() }.orElse(false)
    val python = providers.environmentVariable("ADMINSHARE_PYTHON").orElse("python")
    doFirst {
        val script = publisher.orNull?.let { File(it) }
        require(script != null && script.isFile) { "Install the AdminShare publisher or set ADMINSHARE_PUBLISHER" }
        commandLine(python.get(), "-I", script.absolutePath, "dndshare-preview", apk.get().asFile.absolutePath)
        if (checkOnly.get()) args("--check-only")
    }
    doLast {
        if (!checkOnly.get() && System.getProperty("os.name").startsWith("Windows")) {
            runCatching {
                val cleanup = ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", retention.absolutePath,
                    "-PublishedApk", apk.get().asFile.absolutePath, "-Apply",
                ).inheritIO().start()
                check(cleanup.waitFor() == 0) { "Preview retention returned ${cleanup.exitValue()}" }
            }.onFailure { logger.warn("Local Preview cleanup deferred", it) }
        }
    }
}
