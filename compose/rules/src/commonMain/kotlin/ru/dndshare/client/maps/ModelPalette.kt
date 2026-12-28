package ru.dndshare.client.maps

val tileCategories=linkedMapOf("floor" to "Пол","wall" to "Стены","water" to "Вода и реки",
    "railway" to "Железная дорога","stairs" to "Лестницы","frame" to "Каркасы","bridge" to "Мосты",
    "passage" to "Проходы и двери","column" to "Колонны","object" to "Объекты","creature-base" to "Подставки")
val wallShapes=linkedMapOf("wall-straight" to "Прямые стены","wall-angle" to "Внутренние углы",
    "wall-tee" to "Т-образные стены","wall-cross" to "Х-образные стены","wall-corner" to "Наружные углы",
    "wall-diagonal" to "Диагональные стены","wall-end" to "Выступы и окончания стен")

val TileModel.pack get()=collection.ifBlank { collectionName }
val TileModel.family get()=category.ifBlank { if (tileType.startsWith("wall-")) "wall" else tileType }

data class ModelFilter(val pack:String="",val category:String="",val decor:Boolean?=null,
                       val lights:Boolean?=null,val search:String="") {
    fun matches(model:TileModel):Boolean {
        if (model.hidden || pack.isNotEmpty() && pack!=model.pack || category.isNotEmpty() && category!=model.family ||
            decor!=null && decor!=model.hasDecor || lights!=null && lights!=(model.lightCount>0)) return false
        val term=search.trim()
        return term.isEmpty() || listOf(model.name,model.nameEn,model.code,model.variantCode,model.definitionId,
            model.groupName,model.groupNameEn,model.collectionName,model.collection).any { it.contains(term,true) }
    }
}

data class ModelSection(val title:String,val shape:String,val models:List<TileModel>)

private val numbers=Regex("[0-9]+")
private fun natural(a:String,b:String):Int {
    var i=0
    var j=0
    while (i<a.length && j<b.length) {
        if (a[i] in '0'..'9' && b[j] in '0'..'9') {
            val x=numbers.matchAt(a,i)!!.value
            val y=numbers.matchAt(b,j)!!.value
            val left=x.trimStart('0')
            val right=y.trimStart('0')
            if (left.length!=right.length) return left.length.compareTo(right.length)
            if (left!=right) return left.compareTo(right)
            i+=x.length
            j+=y.length
        } else {
            val order=a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (order!=0) return order
            i++;j++
        }
    }
    return (a.length-i).compareTo(b.length-j)
}

private val byVariant=Comparator<TileModel> { a,b ->
    val order=natural(a.variantCode.ifBlank { a.definitionId },b.variantCode.ifBlank { b.definitionId })
    if (order!=0) order else natural(a.definitionId,b.definitionId)
}

fun modelSections(models:List<TileModel>,filter:ModelFilter):List<ModelSection> {
    val groups=models.filter(filter::matches).groupBy { it.pack to it.code }
    val shapeOrder=wallShapes.keys.toList()
    return groups.values.sortedWith { a,b -> natural(a.first().code,b.first().code) }.flatMap { rows ->
        val title=rows.first().groupName.ifBlank { rows.first().code }
        val ordered=rows.sortedWith(byVariant)
        if (filter.category!="wall") listOf(ModelSection(title,"",ordered))
        else ordered.groupBy { it.tileType }.entries.sortedBy { shapeOrder.indexOf(it.key).takeIf { i->i>=0 } ?: Int.MAX_VALUE }
            .mapIndexed { index,entry -> ModelSection(if (index==0) title else "",wallShapes[entry.key].orEmpty(),entry.value) }
    }
}
