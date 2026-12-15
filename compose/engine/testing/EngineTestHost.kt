package ru.dndshare.client.character

import kotlinx.coroutines.runBlocking
import ru.dndshare.client.model.CatalogueItem
import java.io.File

/** The JVM test runner calls the same Go dispatcher as Android, iOS and the browser. */
private val binary by lazy {
    val file=File("build/test-sheet/engine.exe").absoluteFile
    file.parentFile.mkdirs()
    val build=ProcessBuilder("go","build","-o",file.path,"../engine/cli").inheritIO().start()
    check(build.waitFor()==0)
    file
}

internal fun testBook(sheet:CharacterSheet,items:Map<Long,CatalogueItem>)=
    requireNotNull(DndDerivedValues(sheet,items).tested().calculated).spells

internal fun DndDerivedValues.tested()=runBlocking {
    evaluate(SheetEngine { input ->
        val process=ProcessBuilder(binary.absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process.outputStream.bufferedWriter().use { it.write(input) }
        val raw=process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor()==0)
        raw
    })
}
