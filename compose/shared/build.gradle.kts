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

val original = rootProject.file("../native/androidApp/src/main")
val web = rootProject.file("../frontend/public")
val ruleSource = rootProject.file("../frontend/src/features/handbook/rules")
val compiledRules = layout.buildDirectory.dir("generated/playerRules")
val exportRules = tasks.register<Exec>("exportRules") {
    val script = rootProject.file("scripts/export-rules.mjs")
    inputs.file(script)
    inputs.file(rootProject.file("../frontend/src/features/character-list/composables/useDndCreateWizard.js"))
    inputs.file(rootProject.file("../frontend/src/features/character-list/components/wizard/steps/StepPersona.vue"))
    inputs.file(rootProject.file("../frontend/src/features/character-editor/settings/dnd/creation/startingEquipment.js"))
    inputs.file(rootProject.file("../frontend/src/features/character-editor/settings/dnd/creation/startingShop.js"))
    inputs.files(fileTree(rootProject.file("../frontend/src/features/character-editor/settings/cyberpunk-red")) { include("*.js") })
    inputs.file(rootProject.file("../frontend/src/features/handbook/rules/lib/playerRuleArticles.js"))
    inputs.file(rootProject.file("../frontend/src/features/character-editor/lib/basicActions.js"))
    inputs.file(rootProject.file("../frontend/src/shared/lib/dndRules.js"))
    inputs.file(rootProject.file("../frontend/src/shared/lib/dndStats.js"))
    inputs.file(ruleSource.resolve("lib/combatActions.js"))
    inputs.files(fileTree(ruleSource.resolve("visuals")) { include("*.vue") })
    inputs.files(fileTree(ruleSource.resolve("pages")) { include("ViewDnd5e2024Rules.vue", "ViewCyberpunkRedRules.vue") })
    outputs.dir(compiledRules)
    commandLine("node", script, ruleSource, compiledRules.get().asFile)
}

val iconFolder = layout.buildDirectory.dir("generated/dndWorkspaceIcons")
val exportSheetIcons = tasks.register<Exec>("exportSheetIcons") {
    val script = rootProject.file("scripts/export-icons.mjs")
    inputs.file(script)
    inputs.files(rootProject.fileTree("../frontend/public/static") {
        include("tab-*.svg","edit-note.svg","container-box.svg")
    })
    inputs.file(rootProject.file("../frontend/package-lock.json"))
    outputs.dir(iconFolder)
    commandLine("node", script, iconFolder.get().asFile)
}

val assets = tasks.register<Sync>("prepareDndArtwork") {
    from(exportSheetIcons) { into("drawable") }
    from(rootProject.file("../frontend/src/assets/ui")) {
        include("spell-stat-base.webp", "spell-stat-attack.webp", "spell-stat-save.webp")
        rename { it.replace('-', '_') }
        into("drawable")
    }
    from(rootProject.file("decals")) { include("*.png"); into("files/decals") }
    into(layout.buildDirectory.dir("generated/dndArtwork"))
    from(original.resolve("resources/maps/builtin")) { include("*.glb"); into("files/props") }
    from(exportRules) { into("files") }
    from(web) { include("brand-mark.webp"); rename { "brand_mark.webp" }; into("drawable") }
    from(project.file("artwork")) { include("character_placeholder.png", "roster_selection.png", "metric_*.webp", "tab_*.webp", "roll_*.webp"); into("drawable") }
    from(ruleSource.resolve("assets")) {
        include("game-loop-*.webp")
        rename { it.replace('-', '_') }
        into("drawable")
    }
    from(original.resolve("res/drawable")) {
        include(listOf("menu", "settings", "users", "book_open", "wand_sparkles", "scroll_text",
            "x", "arrow_left", "panel_left_open", "panel_left_close", "circle_check",
            "search", "map", "dices", "chevron_right", "user_round", "plus", "minus", "copy", "list",
            "refresh_cw", "book_open_check", "shield_check", "log_out", "eye", "list_filter",
            "ellipsis", "heart", "moon", "shield", "badge", "gauge", "zap", "pencil", "download",
            "lock_keyhole", "save", "globe", "image", "layout_grid", "box", "sparkles", "swords", "clock_3", "undo_2", "redo_2", "backpack", "bookmark_check", "trash", "info").map { "lucide_$it.xml" })
        into("drawable")
    }
    from(original.resolve("res/font")) { include("cormorant_garamond.ttf"); into("font") }
    from(rootProject.file("../frontend/node_modules/three/LICENSE")) { rename { "three.txt" }; into("files/licenses") }
    from(rootProject.file("texture/basis/LICENSE")) { rename { "basis-universal.txt" }; into("files/licenses") }
    from(rootProject.file("texture/zstd/LICENSE")) { rename { "zstandard.txt" }; into("files/licenses") }
    from(original.resolve("assets/licenses")) { include("lucide.txt", "cormorantgaramond-OFL.txt", "meshoptimizer.txt"); into("files/licenses") }
}

compose.resources {
    packageOfResClass = "ru.dndshare.resources"
    customDirectory("commonMain", layout.dir(assets.map { it.destinationDir }))
}

val tokens = rootProject.file("../design/tokens.json")
val guideIdentity = rootProject.file("../frontend/src/features/tutorials/lib/tutorialIdentity.js")
val generateTokens = tasks.register("generateDesignTokens") {
    val dest = layout.buildDirectory.dir("generated/design")
    inputs.file(tokens)
    inputs.file(guideIdentity)
    outputs.dir(dest)
    doLast {
        val guideRevision = requireNotNull(Regex("""TUTORIAL_REVISION\s*=\s*(\d+)""")
            .find(guideIdentity.readText())?.groupValues?.get(1)?.toIntOrNull())
        val theme = JsonSlurper().parse(tokens) as Map<*, *>
        fun value(group: String, key: String) = (theme[group] as Map<*, *>)[key].toString()
        val contents = buildString {
            appendLine("package ru.dndshare.preview")
            appendLine("import androidx.compose.ui.graphics.Color")
            appendLine("import androidx.compose.ui.unit.dp")
            appendLine("import androidx.compose.ui.unit.sp")
            appendLine("import ru.sylvieshare.ui.*")
            val weaponValue = (theme["typography"] as Map<*, *>)["weapon-damage-value"] as Map<*, *>
            for (key in listOf("spell-stat-tile-height", "spell-stat-compact-height", "spell-card-min-height",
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
        compileSdk = 37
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
        configureEach {
            if (name == "androidHostTest") kotlin.srcDir(rootProject.file("engine/testing"))
            if (name == "iosMain" || name == "wasmJsMain") kotlin.srcDir("src/skiaMain/kotlin")
        }
        commonMain.dependencies {
            api(project(":share-ui"))
            api(project(":data"))
            implementation("org.jetbrains.compose.components:components-resources:1.12.2")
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

// Standalone Apache-2.0 Basis Universal web decoder supplied with the pinned frontend dependencies.
// Copy only the decoder. The viewer itself runs entirely in the shared Kotlin renderer.
tasks.named<Copy>("wasmJsProcessResources") {
    from(buildSheetWasm)
    val codec = rootProject.file("../frontend/node_modules/three/examples/jsm/libs/basis")
    from(codec) { include("basis_transcoder.js","basis_transcoder.wasm") }
    doFirst {
        check(codec.resolve("basis_transcoder.js").isFile && codec.resolve("basis_transcoder.wasm").isFile) {
            "Install the pinned frontend dependencies before building the Wasm preview."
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

// Sync removes obsolete chunks after a Kotlin or resource rename.
tasks.register<Sync>("uiDev") {
    dependsOn("wasmJsBrowserDevelopmentWebpack")
    from(layout.buildDirectory.dir("processedResources/wasmJs/main"))
    from(layout.buildDirectory.dir("kotlin-webpack/wasmJs/developmentExecutable"))
    into(rootProject.layout.buildDirectory.dir("ui-dev"))
}
