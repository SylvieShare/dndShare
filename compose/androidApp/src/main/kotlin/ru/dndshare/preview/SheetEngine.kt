package ru.dndshare.preview

import ru.dndshare.client.character.SheetEngine as Engine

// Keep the JNI symbol stable. Class loading happens on the calculation dispatcher.
internal object SheetEngine:Engine {
    private val library by lazy { System.loadLibrary("dndsheet") }
    private external fun calculate(input:ByteArray):ByteArray?
    override suspend fun calculate(input:String):String = try {
        library
        checkNotNull(calculate(input.encodeToByteArray())).decodeToString()
    } catch (e:LinkageError) {
        throw IllegalStateException("Не удалось загрузить расчёт заклинаний.",e)
    }
}
