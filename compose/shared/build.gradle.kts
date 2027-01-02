import java.security.MessageDigest
import groovy.json.JsonOutput
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import groovy.json.JsonSlurper

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val content = project.file("content")
val compiledRules = layout.buildDirectory.dir("generated/playerRules")
val exportRules = tasks.register<Exec>("exportRules") {
    val script = rootProject.file("scripts/pack-content.mjs")
    inputs.file(script)
    inputs.dir(content.resolve("rules"))
    outputs.dir(compiledRules)
    commandLine("node", script, content.resolve("rules"), compiledRules.get().asFile)
}

val assets = tasks.register<Sync>("prepareDndArtwork") {
    val hashes = content.resolve("binaries.json")
    inputs.file(hashes)
    doFirst {
        val expected = JsonSlurper().parse(hashes) as Map<*, *>
        val binaries = listOf("props", "fonts").flatMap { content.resolve(it).listFiles()!!.toList() }
        check(binaries.map { it.relativeTo(content).invariantSeparatorsPath }.toSet() == expected.keys) {
            "Unexpected or missing model or font. Check shared/content/binaries.json."
        }
        for (file in binaries) {
            val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            check(actual == expected[file.relativeTo(content).invariantSeparatorsPath]) {
                "Corrupt Compose resource: $file. Check Git binary attributes and source checksum."
            }
        }
    }
    from(content.resolve("vectors")) { into("drawable") }
    from(content.resolve("illustrations")) { into("drawable") }
    from(rootProject.file("decals")) { include("*.png"); into("files/decals") }
    into(layout.buildDirectory.dir("generated/dndArtwork"))
    from(content.resolve("props")) { include("*.glb"); into("files/props") }
    from(exportRules) {
        include(content.resolve("rules").listFiles()!!.map { it.name })
        into("files")
    }
    from(project.file("artwork")) { include("character_placeholder.png", "roster_selection.png", "metric_*.webp", "tab_*.webp", "roll_*.webp"); into("drawable") }
    from(content.resolve("controls")) { into("drawable") }
    from(content.resolve("fonts")) { include("cormorant_garamond.ttf"); into("font") }
    from(rootProject.file("texture/web/three.txt")) { into("files/licenses") }
    from(rootProject.file("texture/basis/LICENSE")) { rename { "basis-universal.txt" }; into("files/licenses") }
    from(rootProject.file("texture/zstd/LICENSE")) { rename { "zstandard.txt" }; into("files/licenses") }
    from(content.resolve("licenses")) { include("lucide.txt", "cormorantgaramond-OFL.txt", "meshoptimizer.txt"); into("files/licenses") }
}

compose.resources {
    packageOfResClass = "ru.dndshare.resources"
    customDirectory("commonMain", layout.dir(assets.map { it.destinationDir }))
}

val tokens = rootProject.file("../design/tokens.json")
val guideIdentity = content.resolve("tutorial-revision.txt")
// Cards, invitations and sheet headers only need names. Do not fetch the complete
// RED rule book to paint a character list during offline startup.
val generateRedRoleNames = tasks.register("generateRedRoleNames") {
    val source = content.resolve("rules/red.json")
    val dest = layout.buildDirectory.dir("generated/roleNames")
    inputs.file(source)
    outputs.dir(dest)
    doLast {
        val rules = JsonSlurper().parseText(source.readText()) as Map<*, *>
        val roles = (rules["templates"] as List<*>).map { raw ->
            val role = raw as Map<*, *>
            val key = role["key"] as String
            val name = role["name"] as String
            require(key.isNotBlank() && name.isNotBlank())
            key to name
        }
        check(roles.isNotEmpty() && roles.distinctBy { it.first }.size == roles.size)
        fun literal(value:String) = JsonOutput.toJson(value).replace("$", "\\$")
        val output = dest.get().file("RedRoleNames.kt").asFile
        output.parentFile.mkdirs()
        output.writeText(buildString {
            appendLine("package ru.dndshare.preview")
            appendLine("internal val redRoleNames = mapOf(")
            for ((key,name) in roles) appendLine("    ${literal(key)} to ${literal(name)},")
            appendLine(")")
        })
    }
}

val generateTokens = tasks.register("generateDesignTokens") {
    val dest = layout.buildDirectory.dir("generated/design")
    inputs.file(tokens)
    inputs.file(guideIdentity)
    outputs.dir(dest)
    doLast {
        val guideRevision = guideIdentity.readText().trim().toInt()
        require(guideRevision > 0) { "Invalid tutorial revision" }
        val theme = JsonSlurper().parse(tokens) as Map<*, *>
        fun value(group: String, key: String) = (theme[group] as Map<*, *>)[key].toString()
        val contents = buildString {
            appendLine("package ru.dndshare.preview")
            appendLine("import androidx.compose.ui.graphics.Color")
            appendLine("import androidx.compose.ui.unit.dp")
            appendLine("import androidx.compose.ui.unit.sp")
            appendLine("import ru.sylvieshare.ui.*")
            appendLine("internal const val EncounterDragHold = ${value("motion", "encounter-drag-hold")}L")
            val weaponValue = (theme["typography"] as Map<*, *>)["weapon-damage-value"] as Map<*, *>
            for (key in listOf("encounter-roster-width", "encounter-scroll-gap", "encounter-roster-min-width",
                "encounter-controls-min-width", "encounter-controls-max-width", "spell-stat-tile-height", "spell-stat-compact-height", "spell-card-min-height",
                "spell-card-min-width", "spell-metric-height", "spell-slot-touch-hit-size")) {
                val name = key.split("-").joinToString("") { it.replaceFirstChar(Char::uppercase) }
                appendLine("internal val $name = ${value("layout", key)}.dp")
            }
            appendLine("internal val WeaponValueSize = ${weaponValue["size"]}.sp")
            appendLine("internal const val DndGuideRevision = $guideRevision")
            // The legacy desktop layout uses two 15 px gaps between the three columns.
            val legacySheetCenterWidth = value("layout", "sheet-max").toInt() -
                value("layout", "sheet-stats-column").toInt() - value("layout", "sheet-utilities-column").toInt() - 30
            appendLine("internal val LegacySheetCenterWidth = ${legacySheetCenterWidth}.dp")
            appendLine("internal val GalleryHeight = ${value("layout","sheet-gallery-height")}.dp")
            appendLine("internal val GalleryAddWidth = ${value("layout","sheet-gallery-add-width")}.dp")
            appendLine("val DndColors = ShareColors(")
            for ((role, key) in mapOf("background" to "app-bg", "surface" to "surface", "raised" to "surface-raised",
                "active" to "surface-active", "header" to "subheader", "popup" to "popover-bg",
                "border" to "border", "outline" to "border-strong", "text" to "text-1",
                "secondary" to "text-2", "muted" to "text-muted", "accent" to "accent", "highlight" to "accent-soft")) {
                val hex = value("colors", key).removePrefix("#")
                require(hex.matches(Regex("[0-9a-fA-F]{6}")))
                appendLine("    $role = Color(0xff$hex),")
            }
            appendLine(")")
            appendLine("val DndSizes = ShareSizes(")
            for (key in listOf("small", "xs", "medium", "large", "page", "section")) {
                appendLine("    $key = ${value("spacing", key)}.dp,")
            }
            for ((role, key) in mapOf("controlRadius" to "medium", "tileRadius" to "tile", "fieldRadius" to "input", "dialogRadius" to "morph")) {
                appendLine("    $role = ${value("radius", key)}.dp,")
            }
            for ((role, key) in mapOf("tablet" to "tablet", "desktop" to "desktop", "touch" to "touch-min",
                "rail" to "sidebar-collapsed", "expandedRail" to "sidebar-expanded", "drawer" to "drawer")) {
                appendLine("    $role = ${value("layout", key)}.dp,")
            }
            appendLine(")")
        }
        dest.get().file("DndTokens.kt").asFile.writeText(contents)
    }
}

kotlin {
    android {
        namespace = "ru.dndshare.shared"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
        androidResources.enable = true
        withHostTest {}
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("dndshare")
        browser { commonWebpackConfig { outputFileName = "dndshare.js" } }
        binaries.executable()
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "DndKit"
            isStatic = true
        }
    }
    sourceSets {
        commonMain.get().kotlin.srcDir(generateTokens)
        commonMain.get().kotlin.srcDir(generateRedRoleNames)
        configureEach {
            if (name == "androidHostTest") kotlin.srcDir(rootProject.file("engine/testing"))
            if (name == "iosMain" || name == "wasmJsMain") kotlin.srcDir("src/skiaMain/kotlin")
        }
        commonMain.dependencies {
            api(project(":share-ui"))
            api(project(":data"))
            implementation("org.jetbrains.compose.components:components-resources:1.13.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

val engineAssets = layout.buildDirectory.dir("generated/sheetEngine/assets")
val buildSheetWasm = tasks.register<Exec>("buildSheetWasm") {
    val root = rootProject.projectDir.parentFile
    inputs.files(fileTree(root.resolve("internal/sheetrules")),fileTree(root.resolve("internal/cyberpunkred")), fileTree(root.resolve("compose/engine/web")),
        root.resolve("compose/engine/build.py"), root.resolve("go.mod"), root.resolve("go.sum"))
    outputs.dir(engineAssets)
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        root.resolve("compose/engine/build.py"), "web", engineAssets.get().asFile)
}

// Standalone Apache-2.0 Basis Universal web decoder pinned in texture/web.
// Copy only the decoder. The viewer itself runs entirely in the shared Kotlin renderer.
tasks.named<Copy>("wasmJsProcessResources") {
    from(buildSheetWasm)
    val codec = rootProject.file("texture/web")
    from(codec) { include("basis_transcoder.js","basis_transcoder.wasm") }
    doFirst {
        check(codec.resolve("basis_transcoder.js").isFile && codec.resolve("basis_transcoder.wasm").isFile) {
            "Missing Basis Universal web decoder in compose/texture/web."
        }
    }
}

val offlineWorker = rootProject.file("scripts/worker.js")
tasks.named("wasmJsBrowserDistribution") {
    inputs.file(offlineWorker)
    doLast {
        val root = layout.buildDirectory.dir("dist/wasmJs/productionExecutable").get().asFile
        val files = root.walkTopDown().filter { it.isFile && it.extension != "map" && it.name != "worker.js" }
            .map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList()
        val hash = MessageDigest.getInstance("SHA-256")
        hash.update(offlineWorker.readBytes())
        files.forEach { path ->
            hash.update(path.toByteArray())
            hash.update(root.resolve(path).readBytes())
        }
        val release = hash.digest().joinToString("") { "%02x".format(it) }
        root.resolve("worker.js").writeText(
            "self.version = '$release'\nself.files = ${JsonOutput.toJson(files)}\n" + offlineWorker.readText()
        )
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpack>().configureEach {
    inputs.file(project.file("webpack/document-fetch.cjs"))
}

// Both Wasm variants stage into the same Kotlin package. If requested
// together, finish reading development inputs before production overwrites
// them. A normal one-variant build does not pull in the other variant.
tasks.named("wasmJsProductionExecutableCompileSync") {
    mustRunAfter("wasmJsBrowserDevelopmentWebpack")
}

// Sync removes obsolete chunks after a Kotlin or resource rename.
tasks.register<Sync>("uiDev") {
    dependsOn("wasmJsBrowserDevelopmentWebpack")
    from(layout.buildDirectory.dir("processedResources/wasmJs/main"))
    from(layout.buildDirectory.dir("kotlin-webpack/wasmJs/developmentExecutable"))
    // Only the production distribution creates worker.js. The development server must
    // neither request a missing worker nor install a stale offline shell during a UI test.
    exclude("register.js")
    filesMatching("index.html") {
        filter { line: String -> if (line.contains("src=\"register.js\"")) null else line }
    }
    into(rootProject.layout.buildDirectory.dir("ui-dev"))
}
