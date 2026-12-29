package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** A single secondary panel owns the whole chain of linked entries. Never change the pending pick. */
@Composable
internal fun ReferenceReader(repo:Catalogue,index:Index?,library:Library?,content:@Composable ()->Unit) {
    var trail by remember { mutableStateOf(emptyList<String>()) }
    val route=trail.lastOrNull()
    val localOnly=LocalOffline.current
    val source=LocalEdition.current?.sourceId
    val follow=remember<(String)->Unit> {
        { value ->
            val previous=trail.indexOf(value)
            trail=if (previous>=0) trail.take(previous+1) else trail.takeLast(15)+value
        }
    }
    CompositionLocalProvider(LocalReferenceLink provides follow) {
        content()
        if (route!=null) {
            fun back() { trail=trail.dropLast(1) }
            FormDialog(::back,width=650.dp,title={ShareHeading("Связанная запись")},
                confirmButton={ShareButton(::back) {Text("Назад")}},
                dismissButton=if(trail.size>1) ({ShareTextButton({trail=emptyList()}) { Text("Закрыть всё") }}) else null,
                text={
                    key(route) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                            val path=route.substringBefore('?')
                            val id=path.substringAfterLast('/').toLongOrNull()
                            val type=path.substringBeforeLast('/').substringAfterLast('/').toLongOrNull()
                            val entry=if (path.startsWith("/handbook/objects/")) linkArgument(route,"item")?.toLongOrNull()
                                else if(path.startsWith("/handbook/item/")) id else null
                            when {
                                entry!=null -> {
                                    val request=rememberRequest(repo,source,entry,library) {
                                        repo.handbookItem(entry,source,library,localOnly).takeUnless { it.hidden }
                                            ?: throw Problem(404,"Связанная запись недоступна.")
                                    }
                                    Loaded(request) { row ->
                                        val category=index?.types?.find { it.id==row.typeId } ?: ItemType(row.typeId,"Запись")
                                        EntryCard(repo,library,row,category,open={},preview=true)
                                    }
                                }
                                path.startsWith("/handbook/dictionary/") && type!=null && id!=null -> {
                                    val request=rememberRequest(repo,source,type,id,library) {
                                        val words=library?.metadata?.suggests?.get(type.toString())
                                            ?: when {
                                                source!=null -> repo.handbookDictionary(source,type,localOnly)
                                                localOnly -> throw Problem(0,"Словарь не сохранён на устройстве.")
                                                else -> repo.dictionary(type)
                                            }
                                        words.find { it.id==id } ?: throw Problem(404,"Словарное значение недоступно.")
                                    }
                                    Loaded(request) { DictionaryRow(it) }
                                }
                                else -> ShareHint("Эта ссылка ведёт за пределы справочника. Откройте её после завершения выбора.")
                            }
                        }
                    }
                })
        }
    }
}
