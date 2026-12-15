@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package ru.dndshare.preview

import kotlin.js.Promise
import kotlinx.coroutines.await
import ru.dndshare.client.character.SheetEngine

@JsFun("(input) => window.dndSheet(input)")
private external fun calculateBook(input:String):Promise<JsString>

internal val browserSheetEngine=SheetEngine { calculateBook(it).await<JsString>().toString() }
