package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val groups=listOf("floor" to "Пол","wall" to "Стены","water" to "Вода","railway" to "Рельсы",
    "stairs" to "Лестница","frame" to "Каркас","bridge" to "Мост","passage" to "Проход","column" to "Колонна",
    "object" to "Объект","creature-base" to "Подставка")
private val types=groups.filterNot { it.first in setOf("wall","water","railway","creature-base") }+listOf(
    "wall-straight" to "Стена","wall-angle" to "Внутренний угол","wall-tee" to "Т-образная стена",
    "wall-cross" to "Х-образная стена","wall-corner" to "Наружный угол",
    "wall-diagonal" to "Диагональная стена","wall-end" to "Окончание стены")

private fun JsonObject.with(k:String,v:JsonElement)=JsonObject(this+(k to v))
private fun JsonArray.replaceAt(i:Int,v:JsonElement)=JsonArray(toMutableList().apply { set(i,v) })
private fun row(text:String)=Json.parseToJsonElement(text).jsonObject

private val numeric=setOf("x","y","width","height","intensity","radius","strength","speed","roughnessMax",
    "wallMask","surfaceHeight","maxHeight","mountDepth","elevation","insertionRise","baseSize","referenceDiameter")
private val vectors=setOf("position","offset","size","center","placementOffset","blockers")
private fun malformed(value:JsonElement,field:String):Boolean=when(value) {
    is JsonObject -> value.any { (key,v)->malformed(v,key) }
    is JsonArray -> value.any { malformed(it,field) }
    else -> (field in numeric || field in vectors) && (value.jsonPrimitive.isString || value.jsonPrimitive.doubleOrNull?.isFinite()!=true)
}

internal fun validateModelDraft(model:JsonObject):String? {
    if (listOf("name","nameEn","groupName","groupNameEn","code").any { model.text(it).isBlank() })
        return "Заполните названия модели, группы и код."
    if (malformed(model,"")) return "Проверьте числовые поля."
    val w=model["width"].number()
    val h=model["height"].number()
    if (w !in 1..8 || h !in 1..8) return "Ширина и длина задаются в клетках от 1 до 8."
    val edges=model["blockers"].arrayValue()
    if (edges.any { poly -> poly.arrayValue().size !in 3..500 || poly.arrayValue().any { pt->
        val p=pt.arrayValue()
        p.size!=2 || p[0].jsonPrimitive.double !in -0.01..(w+0.01) || p[1].jsonPrimitive.double !in -0.01..(h+0.01)
    } }) return "Контур должен содержать минимум три точки в пределах модели."
    val behaviour=model["behaviour"].objectValue()
    if(behaviour["transitions"].arrayValue().any { it.jsonObject.text("toDefinitionId").isBlank() })
        return "Выберите конечную модель каждого перехода."
    return null
}

private class Fields(val data:JsonObject,val update:(JsonObject)->Unit) {
    fun set(k:String,v:JsonElement)=update(data.with(k,v))
    @Composable fun field(k:String,label:String) {
        ShareLabeledField(data.text(k),{ set(k,JsonPrimitive(it)) },label)
    }
    @Composable fun number(k:String,label:String,int:Boolean=false) {
        Decimal(label,data[k],int) { set(k,it) }
    }
    @Composable fun toggle(k:String,label:String) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f))
            ShareSwitch(data[k]==JsonPrimitive(true),{set(k,JsonPrimitive(it))})
        }
    }
    @Composable fun choose(k:String,label:String,items:List<Pair<String,String>>) {
        ChooseRow(label,items,listOf(data.text(k))) { set(k,JsonPrimitive(it)) }
    }
    @Composable fun vector(k:String,title:String,count:Int) {
        ShareHint(title)
        val old=data[k].arrayValue()
        val point=JsonArray(List(count) { old.getOrNull(it) ?: JsonPrimitive(0) })
        Coordinates(point) { set(k,it) }
    }

    @Composable fun list(k:String,label:String,max:Int,empty:()->JsonObject,render:@Composable (Fields)->Unit) {
        val values=JsonArray(data[k].arrayValue())
        var active by remember(k) { mutableIntStateOf(-1) }
        for ((i,entry) in values.withIndex()) {
            ShareValueRow(label+" "+(i+1),entry.jsonObject.text("name").ifBlank { if(active==i) "Свернуть" else "Изменить" },
                filled=true,onClick={ active=if(active==i) -1 else i })
            if (i==active) key(i) {
                render(Fields(entry.jsonObject) { set(k,values.replaceAt(i,it)) })
                ShareTextButton({active=-1;set(k,JsonArray(values.filterIndexed { index,_->index!=i }))}) {
                    Text("Убрать",color=Share.colors.danger)
                }
            }
        }
        if (values.size<max) ShareSecondaryButton({ active=values.size;set(k,JsonArray(values+listOf(empty()))) }) {
            Text("Добавить · $label")
        }
    }
}

@Composable
private fun Decimal(label:String,old:JsonElement?,int:Boolean=false,change:(JsonElement)->Unit) {
    var text by remember { mutableStateOf((old as? JsonPrimitive)?.contentOrNull ?: "0") }
    ShareLabeledField(text,{ raw->
        text=raw
        val n=raw.trim().replace(',','.')
        val value=if (int) n.toIntOrNull()?.let(::JsonPrimitive)
            else n.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::JsonPrimitive)
        change(value ?: JsonPrimitive(raw))
    },label)
}

@Composable
private fun Coordinates(point:JsonArray,change:(JsonArray)->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for ((i,v) in point.withIndex()) Box(Modifier.weight(1f)) {
            Decimal(listOf("X","Y","Z").getOrElse(i) { (i+1).toString() },v) { change(point.replaceAt(i,it)) }
        }
    }
}

@Composable
private fun Contours(data:Fields) {
    val old=data.data["blockers"].arrayValue()
    val edges=JsonArray(old)
    var selected by remember { mutableIntStateOf(-1) }
    ShareHint("Координаты контура заданы от угла локальной сетки модели.")
    for ((i,polygon) in edges.withIndex()) {
        val vertices=JsonArray(polygon.arrayValue())
        ShareValueRow("Контур ${i+1}","Точек · "+vertices.size,filled=true,onClick={selected=if (i==selected) -1 else i})
        if (i==selected) key(i) {
            fun apply(points:List<JsonElement>)=data.set("blockers",edges.replaceAt(i,JsonArray(points)))
            for ((j,pt) in vertices.withIndex()) key(j,vertices.size) {
                Coordinates(JsonArray(pt.arrayValue())) { apply(vertices.replaceAt(j,it)) }
                if (vertices.size>3) ShareTextButton({apply(vertices.filterIndexed { index,_->index!=j })}) { Text("Убрать точку ${j+1}") }
            }
            if (vertices.size<500) ShareTextButton({apply(vertices+listOf(Json.parseToJsonElement("[0,0]")))}) { Text("Добавить точку") }
            ShareTextButton({selected=-1;data.set("blockers",JsonArray(edges.filterIndexed { j,_->j!=i }))}) { Text("Убрать контур",color=Share.colors.danger) }
        }
    }
    if(edges.size<100) ShareSecondaryButton({
        selected=edges.size
        data.set("blockers",JsonArray(edges+listOf(Json.parseToJsonElement("[[0,0],[1,0],[1,1],[0,1]]"))))
    }) { Text("Добавить контур") }
}

@Composable
internal fun ModelFields(section:Int,draft:JsonObject,choices:List<Pair<String,String>>,update:(JsonObject)->Unit) {
    val f=Fields(draft,update)
    val b=Fields(draft["behaviour"].objectValue()) { f.set("behaviour",it) }
    when(section) {
        0 -> {
            f.field("name","Название")
            f.field("nameEn","Английское название")
            f.field("groupName","Группа")
            f.field("groupNameEn","Группа на английском")
            f.field("code","Код группы")
            f.field("variantCode","Код варианта")
            f.choose("tileType","Тип",types)
            f.choose("category","Категория",groups)
            f.choose("textureDetail","Текстуры",listOf("basic" to "Базовые","detailed" to "Детальные"))
            f.toggle("hasDecor","Декор")
            f.toggle("canStand","Разрешить размещение фигур")
            var tags by remember { mutableStateOf(draft["tags"].arrayValue().joinToString(", ") { it.jsonPrimitive.content }) }
            ShareLabeledField(tags,{
                tags=it
                f.set("tags",JsonArray(it.split(',').map(String::trim).filter(String::isNotEmpty).distinct().map(::JsonPrimitive)))
            },"Метки через запятую")
        }
        1 -> {
            f.number("width","Ширина",true)
            f.number("height","Длина",true)
            f.number("surfaceHeight","Высота поверхности")
            f.number("maxHeight","Высота модели")
            f.number("mountDepth","Глубина посадки")
            f.field("mountProfile","Профиль крепления")
            f.vector("placementOffset","Смещение",2)
            f.choose("wallMode","Стыки",listOf("none" to "Нет","center" to "По центру","edge" to "По краям"))
            f.number("wallMask","Маска соединений",true)
            if (draft.text("tileType")=="object") {
                f.number("baseSize","Размер подставки")
                f.number("referenceDiameter","Диаметр миниатюры")
            }
        }
        2 -> {
            f.list("placementPoints","Точка",256,{row("""{"cell":{"x":0,"y":0},"x":0.5,"y":0.5,"elevation":0}""")}) { point->
                val cell=Fields(point.data["cell"].objectValue()) { point.set("cell",it) }
                cell.number("x","Колонка",true);cell.number("y","Строка",true)
                point.number("x","X");point.number("y","Y");point.number("elevation","Высота")
            }
            f.list("supportSlots","Опора",64,{row("""{"x":0,"y":0,"width":1,"height":1,"elevation":1}""")}) { slot->
                slot.number("x","X",true);slot.number("y","Y",true)
                slot.number("width","Ширина",true);slot.number("height","Длина",true)
                slot.number("elevation","Высота");slot.number("insertionRise","Подъём")
            }
        }
        3 -> Contours(f)
        4 -> b.list("defaultLights","Источник",8,{
            row("""{"name":"Свет","kind":"torch","color":"#ffba61","radius":3,"intensity":1,"position":[0,0,1],"enabled":true,"flicker":false}""")
                .with("key",JsonPrimitive("light-"+Uuid.random().toString().take(12)))
        }) { light->
            light.field("name","Название")
            light.choose("kind","Тип",listOf("torch" to "Факел","candle" to "Свеча","magic" to "Магия"))
            light.field("color","Цвет #RRGGBB")
            light.number("radius","Радиус")
            light.number("intensity","Яркость")
            light.vector("position","Позиция",3)
            light.toggle("enabled","Включён");light.toggle("flicker","Мерцание")
        }
        5 -> b.list("transitions","Переход",32,{
            row("""{"action":"open","toDefinitionId":""}""").with("id",JsonPrimitive("change-"+Uuid.random().toString().take(12)))
        }) { edge ->
            edge.choose("action","Действие",listOf("open" to "Открыть","close" to "Закрыть","extinguish" to "Погасить",
                "ignite" to "Зажечь","empty" to "Опустошить","fill" to "Наполнить"))
            edge.choose("toDefinitionId","Модель после действия",choices)
        }
        6 -> {
            val water=b.data["waterAnimation"] as? JsonObject
            if (water==null) ShareSecondaryButton({
                b.set("waterAnimation",row("""{"enabled":true,"speed":1,"strength":1,"pattern":"surface","roughnessMax":1,"center":[0,0]}"""))
            }) { Text("Добавить анимацию воды") }
            else {
                val w=Fields(water) { b.set("waterAnimation",it) }
                w.toggle("enabled","Анимация")
                w.choose("pattern","Рисунок",listOf("pool" to "Бассейн","surface" to "Рябь","vortex" to "Водоворот"))
                w.number("speed","Скорость");w.number("strength","Сила")
                w.number("roughnessMax","Предел шероховатости")
                w.vector("center","Центр",2)
                ShareTextButton({b.set("waterAnimation",JsonNull)}) { Text("Убрать анимацию") }
            }
        }
    }
}
