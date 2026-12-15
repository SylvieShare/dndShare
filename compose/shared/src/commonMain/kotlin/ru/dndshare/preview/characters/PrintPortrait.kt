package ru.dndshare.preview.characters

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.io.encoding.Base64
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.decodeToImageBitmap
import ru.dndshare.data.checkPortrait
import ru.dndshare.data.printImageAddress
import ru.dndshare.preview.*

internal enum class PortraitLayout(val section:String) {
    Fantasy("Личность"), Vampire("Личность"), Red("Жизненный путь")
}

/** Only an image re-encoded by our PNG codec can reach the system printer.
 * Neither the original bytes nor the server address enter the document. */
internal class PrintPortrait private constructor(
    val layout:PortraitLayout,val bitmap:ImageBitmap,val base64:String,
) {
    companion object {
        suspend fun prepare(url:String,layout:PortraitLayout,media:Media,codec:PhotoPicker):PrintPortrait {
            val address=requireNotNull(printImageAddress(url))
            val bytes=requireNotNull(withTimeoutOrNull(12000) { media.image(address) })
            require(bytes.size in 30..8*1024*1024)
            val (w,h)=requireNotNull(rasterSize(bytes))
            require(w in 1..4096 && h in 1..4096 && w*h<=8_388_608)
            val source=bytes.decodeToImageBitmap()
            require(source.width==w && source.height==h || source.width==h && source.height==w)
            val rect=Crop().bounds(source.width,source.height,false)
            val result=renderPortrait(source,rect,icon=false,monochrome=layout==PortraitLayout.Fantasy,heightLimit=800)
            val png=codec.encode(result)
            checkPortrait(png,false)
            return PrintPortrait(layout,result,Base64.encode(png))
        }
    }
}

internal fun PrintModel.withPortrait(image:PrintPortrait?):PrintModel {
    if (image==null || image.layout!=portraitLayout) return this
    val next=sections.toMutableList()
    val index=next.indexOfFirst { it.name==image.layout.section }
    if (index<0) next+=PrintSection(image.layout.section,emptyList(),portrait=image)
    else next[index]=next[index].copy(portrait=image)
    return copy(sections=next)
}
