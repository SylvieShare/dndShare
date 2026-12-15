package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import ru.dndshare.data.Problem
import ru.sylvieshare.ui.*

fun interface IssueSource {
    /** Returns the unregister callback. Raw messages, URLs and bodies never cross this boundary. */
    fun observe(report:(Int,Int,Int)->Unit):()->Unit
}

internal val LocalIssues=staticCompositionLocalOf<ClientIssues?> { null }

internal class ClientIssues(private val route:()->String) {
    val counts=mutableStateMapOf<String,Int>()
    private fun add(category:String) {
        val section=route().substringBefore('?').substringBefore('#').split('/').getOrNull(1)
        val safe=section?.takeIf { it in setOf("chars","char","sessions","join","screen","map-screen","maps",
            "account","admin","handbook","search","rules","music") } ?: "главная"
        val key="$safe · $category"
        if(key !in counts && counts.size>=30) counts.remove(counts.keys.first())
        counts[key]=(counts[key] ?: 0)+1
    }
    fun browser(kind:Int,line:Int,column:Int) {
        val label=when (kind) {
            1 -> "Необработанное исключение"
            2 -> "Отклонённый Promise"
            3 -> "Ошибка загрузки ресурса"
            else -> return
        }
        add(label+if(line>0) " · $line, $column" else "")
    }
    fun error(stage:String,e:Exception) {
        when(e) {
            is CancellationException -> return
            is Problem -> if(e.status>=500) add("$stage · HTTP "+e.status)
            else -> add(stage+" · "+(e::class.simpleName ?: "Ошибка"))
        }
    }
}

@Composable
internal fun ClientIssueButton() {
    val issues=LocalIssues.current
    if(issues!=null && issues.counts.isNotEmpty()) {
        var open by remember(issues) { mutableStateOf(false) }
        ShareTextButton({open=true}) { Text("Ошибки клиента · "+issues.counts.values.sum()) }
        if(open) ShareDialog(onDismissRequest={open=false},title={ShareHeading("Ошибки клиента")},text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                ShareHint("Только этот сеанс. Содержимое документов и адреса страниц не записываются.")
                LazyColumn(Modifier.heightIn(max=360.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(issues.counts.toList().sortedByDescending { it.second }) { (label,count)->
                        Text(label+"  × "+count)
                    }
                }
            }
        },confirmButton={ShareButton({open=false}) { Text("Закрыть") }},
        dismissButton={ShareTextButton({open=false;issues.counts.clear()}) { Text("Очистить") }})
    }
}
