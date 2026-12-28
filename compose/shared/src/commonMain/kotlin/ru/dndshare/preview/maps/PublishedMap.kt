package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.roundToInt

@Composable
internal fun MapSubscription(row:MapSummary,ready:Boolean,change:()->Unit) {
    if (row.subscribed) ShareSecondaryButton(change,enabled=ready) { Text("Отписаться") }
    else ShareButton(change,enabled=ready) { Text("Подписаться") }
}

@Composable
internal fun MapRating(row:MapSummary,ready:Boolean,rate:(Int)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
        StarRating(if (row.owned) row.rating else row.myRating.toDouble(),
            enabled=ready,change=if (row.owned) null else rate)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val score=((row.rating*10).roundToInt()/10.0).toString().removeSuffix(".0").replace('.',',')
            ShareHint(if (row.ratingCount==0) "Пока нет оценок" else "Рейтинг "+score+" из 5 · "+row.ratingCount)
            if (!row.owned && row.myRating>0) ShareTextButton({ rate(0) },enabled=ready) { Text("Снять оценку") }
        }
    }
}

@Composable
internal fun PublishedMap(row:MapSummary,ready:Boolean,task:Action,close:()->Unit,
                          subscribe:()->Unit,rate:(Int)->Unit,duplicate:()->Unit,choose:(()->Unit)?) {
    val repo=LocalSpace.current.maps
    val current=rememberRequest(repo,row.id) { repo.published(row.id) }
    fun dismiss() { if (!task.busy) close() }
    FormDialog(onDismissRequest=::dismiss,width=960.dp,title={ ShareHeading(row.name) },text={
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if (row.author.isNotBlank()) ShareHint(row.author) }
                if (row.usable) ShareTextButton(duplicate,enabled=ready) { Text("Создать копию") }
            }
            Loaded(current) { LibraryScene(it) }
            MapRating(row,ready,rate)
            Feedback(task)
        }
    },confirmButton={
        if (choose!=null) ShareButton(choose,enabled=ready && current.value!=null) { Text("Выбрать") }
        else ShareTextButton(::dismiss,enabled=!task.busy) { Text("Закрыть") }
    },dismissButton={
        if (!row.owned) MapSubscription(row,ready,subscribe)
    })
}
