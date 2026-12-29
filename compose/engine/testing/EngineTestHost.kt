package ru.dndshare.client.character

import kotlinx.coroutines.runBlocking
import ru.dndshare.client.model.CatalogueItem
import ru.dndshare.client.character.creation.CreationContext
import ru.dndshare.client.character.creation.initialDocument
import ru.dndshare.client.red.*
import java.io.File

/** The JVM test runner calls the same Go dispatcher as Android, iOS and the browser. */
private val binary by lazy {
    val file=File("build/test-sheet/engine.exe").absoluteFile
    requireNotNull(file.parentFile).mkdirs()
    val build=ProcessBuilder("go","build","-o",file.path,"../engine/cli").inheritIO().start()
    check(build.waitFor()==0)
    file
}

internal fun testBook(sheet:CharacterSheet,items:Map<Long,CatalogueItem>)=
    requireNotNull(DndDerivedValues(sheet,items).tested().calculated).spells

private val testEngine=SheetEngine { input ->
        val process=ProcessBuilder(binary.absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process.outputStream.bufferedWriter().use { it.write(input) }
        val raw=process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor()==0)
        raw
    }
internal fun CreationContext.testedCreation() = runBlocking { initialDocument(testEngine) }
internal fun DndDerivedValues.tested()=runBlocking { evaluate(testEngine) }
internal fun testVampire(values:kotlinx.serialization.json.JsonObject)=runBlocking {
    vampireTotals(values,testEngine)
}

internal fun testPolicy(sheet:CharacterSheet,items:Map<Long,CatalogueItem>)=runBlocking {
    advancementPolicy(sheet,items,testEngine)
}

internal fun RedPlay.testedModifiers()=runBlocking { modifiers(testEngine) }
internal fun testRedHealth(actor:RedPlay)=RedHealth(actor,actor.testedModifiers())
