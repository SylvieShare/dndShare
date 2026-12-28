package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CoverPlayerTest {
    private fun photo(id:String)=CoverPhoto(id,listOf("/api/storage/images/$id"),emptyList())
    private val a=photo("1")
    private val b=photo("2")
    private val horizontal=photo("3")
    private val square=photo("4")
    private val all=listOf(a,b,horizontal,square)
    private val vertical=CoverSize(500,1000)
    private val wide=CoverSize(1000,500)
    private class Files:CoverLoader<String> {
        val fetched=mutableListOf<String>()
        val warm=mutableListOf<String>()
        var fail=emptySet<String>()
        var slow:String?=null
        override suspend fun size(photo:CoverPhoto)=when(photo.uid) {
            "1" -> CoverSize(500,1000)
            "2" -> CoverSize(500,800)
            "3" -> CoverSize(1000,500)
            else -> CoverSize(300,300)
        }
        override suspend fun load(photo:CoverPhoto):String {
            fetched+=photo.uid
            if (photo.uid==slow) withContext(NonCancellable) { delay(2500) }
            if (photo.uid in fail) error("offline")
            return photo.uid
        }
        override suspend fun prefetch(photo:CoverPhoto) { warm+=photo.uid }
    }

    @Test fun bestFitThenCycleAndSquareFallback() {
        val sizes=linkedMapOf(a to vertical,b to CoverSize(500,800),horizontal to wide,square to CoverSize(10,10))
        assertEquals(a,chooseCover(sizes,vertical,null,false))
        assertEquals(b,chooseCover(sizes,vertical,"1",true))
        assertEquals(a,chooseCover(sizes,vertical,"2",true))
        assertEquals(horizontal,chooseCover(sizes,wide,"1",true))
        assertEquals(square,chooseCover(sizes-horizontal,wide,null,false))
        assertEquals(b,chooseCover(sizes-horizontal-square,wide,null,false))
        assertNull(chooseCover(emptyMap(),wide,null,false))
    }

    @Test fun timeRunsOnlyWhenVisibleAndRotationChoosesAgain()=runTest {
        val files=Files()
        val p=CoverPlayer(backgroundScope,files)
        p.show("hero",all)
        runCurrent()
        assertEquals("1",p.image.value)
        assertEquals(setOf("2","3"),files.warm.toSet())
        advanceTimeBy(120000)
        assertEquals(listOf("1"),files.fetched)
        p.visible(true)
        advanceTimeBy(59999)
        assertEquals("1",p.image.value)
        advanceTimeBy(1);runCurrent()
        assertEquals("2",p.image.value)
        p.viewport(wide);runCurrent()
        assertEquals("3",p.image.value)
        p.pause("hero")
        p.viewport(vertical);advanceTimeBy(120000)
        assertEquals("3",p.image.value)
        assertFalse(p.status.value.automatic)
        p.stop("other")
        assertEquals("3",p.image.value)
        p.stop("hero")
        assertNull(p.image.value)
    }

    @Test fun lastSelectionWinsAndLateCompletionDoesNotResurrectAnImage()=runTest {
        val files=Files().apply { slow="1" }
        val p=CoverPlayer(backgroundScope,files)
        p.show("hero",all,"1");runCurrent()
        p.show("hero",all,"2");runCurrent()
        advanceTimeBy(3000)
        assertEquals("2",p.image.value)
        p.show("hero",all,"1");runCurrent()
        p.update("hero",listOf(b));advanceTimeBy(3000)
        assertNull(p.image.value)
        p.show("hero",all,"1");runCurrent()
        p.reset();advanceTimeBy(3000)
        assertEquals(CoverStatus(),p.status.value)
        assertNull(p.image.value)
    }

    @Test fun unavailablePhotosAreSkippedAndRemovalReplacesTheActiveFrame()=runTest {
        val files=Files().apply { fail=setOf("1") }
        val p=CoverPlayer(backgroundScope,files)
        p.show("hero",all);runCurrent()
        assertEquals("2",p.image.value)
        p.update("hero",listOf(horizontal,square));runCurrent()
        assertEquals("4",p.image.value)
        p.denied("cancelled");advanceTimeBy(90000)
        assertFalse(p.status.value.automatic)
        assertFalse(p.status.value.visible)
        assertEquals("cancelled",p.status.value.error)
        p.update("hero",emptyList())
        assertNull(p.image.value)
        p.show("hero",listOf(a));runCurrent()
        assertNotNull(p.status.value.error)
        assertFalse(p.status.value.loading)
        assertFalse(p.status.value.automatic)
    }
}
