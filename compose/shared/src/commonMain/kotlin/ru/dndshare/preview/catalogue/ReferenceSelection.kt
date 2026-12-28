package ru.dndshare.preview.catalogue

import androidx.compose.runtime.*
import ru.dndshare.preview.CataloguePick
import ru.dndshare.preview.LocalCataloguePicker

/** The form owns the pending choice across switches between the phone sheet and the wide dialog. */
internal class ReferenceSelection {
    private class Field(
        val label:String, val item:Boolean, val type:Long?, val keys:List<String>, val multiple:Boolean,
        val choose:(Long,String)->Unit,
    )
    private var pending by mutableStateOf<Field?>(null)

    fun open(label:String,item:Boolean,type:Long?,keys:List<String>,multiple:Boolean,choose:(Long,String)->Unit) {
        pending=Field(label,item,type,keys,multiple,choose)
    }

    @Composable
    fun Panel(scope:FormScope) {
        val field=pending ?: return
        fun close() { pending=null }
        fun apply(id:Long,title:String) {
            if (pending!==field) return
            field.choose(id,title)
            close()
        }
        if (field.item) {
            LocalCataloguePicker.current(CataloguePick(field.label,scope.game,{ listOfNotNull(field.type) },::close,
                allowEditing=false,confirm={ if (field.multiple && it.id.toString() in field.keys) "Убрать" else "Выбрать" }) {
                apply(it.id,it.name)
            })
        } else if (field.type!=null) {
            DictionaryPicker(scope,field.type,field.label,field.keys,::close) { apply(it.id,it.value) }
        }
    }
}
