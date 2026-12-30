package ru.dndshare.preview

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.data.*
import ru.dndshare.client.model.GameContext
import ru.dndshare.client.model.ItemType

@RunWith(AndroidJUnit4::class)
class CatalogueMediaTest {
    @Test fun secondImageUsesUpdatedRevision() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="catalogue-media")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName=="ru.dndshare.preview.smoke")
        val api=AndroidServices(context)
        val path="/api/items"
        val created=api.exchange(path,"POST","""{"typeId":8,"name":"Роща","data":{}}""")
        val row=Json.parseToJsonElement(created.body).jsonObject
        val id=row.getValue("id").jsonPrimitive.long
        suspend fun current()=Json.parseToJsonElement(api.exchange("$path/by-ids?ids=$id","GET",null).body)
            .jsonObject.getValue("items").jsonArray.single().jsonObject
        val png=ByteArrayOutputStream().use {
            Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it)
            it.toByteArray()
        }
        AndroidStorage(context).use { storage ->
            lateinit var prior:PhotoDestination
            val client=Client(api,storage,photos=PhotoUpload { bytes,target ->
                prior=target
                api.post(bytes,target)
            })
            client.account.restore()
            val space=client.workspace(client.account.state.value)
            val original=space.catalogue.item(id)
            space.catalogueEdits.artwork(original,false,png)
            val saved=space.catalogue.item(id)
            assertNotEquals(original.changedAt,saved.changedAt)
            assertNotNull(saved.iconImageUrl)
            assertEquals(409,api.post(png,prior).status)
            assertEquals(saved,space.catalogue.item(id))
            space.catalogueEdits.artwork(saved,true,png)
            val result=current()
            assertNotNull(result["coverImageUrl"])
            assertEquals(saved.iconImageUrl,result.getValue("iconImageUrl").jsonPrimitive.content)
            val oldCover=space.catalogue.item(id)
            space.catalogueEdits.artwork(oldCover,true,png)
            val latest=space.catalogue.item(id)
            assertNotEquals(oldCover.coverImageUrl,latest.coverImageUrl)
            val removal=CatalogueSubmission(GameContext(1,"DND5e",1,"2014"),ItemType(8,"Раса"),
                oldCover,ItemForm.from(oldCover),mapOf(ItemImage.Cover to null))
            val failure=runCatching { removal.submit(space.catalogueEdits) }.exceptionOrNull()
            assertTrue(failure is ItemImageConflict && failure.slot==ItemImage.Cover && failure.replacement)
            assertEquals(latest,space.catalogue.item(id))
            space.catalogueEdits.artwork(latest,true,null)
            assertNull(space.catalogue.item(id).coverImageUrl)
        }
    }
}
