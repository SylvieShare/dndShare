package ru.dndshare.preview

import androidx.compose.ui.geometry.*
import kotlin.test.*
import ru.dndshare.data.*
import ru.dndshare.preview.sessions.*

class StoryWiresTest {
    private val a=Rect(0f,0f,200f,100f)
    private val b=Rect(300f,20f,420f,160f)
    private val c=Rect(0f,400f,120f,500f)
    private val cards=mapOf(1L to a,2L to b,3L to c)

    @Test fun nearestSidesAndHitTestingShareTheSameCurve() {
        val link=storyCurve(a,b)
        assertEquals(Offset(200f,50f),link.start)
        assertEquals(Offset(300f,90f),link.end)
        assertEquals(.5f,link.nearest(link.point(.5f)).first,.001f)
        assertTrue(link.nearest(link.point(.23f)).second<1f)
        val vertical=storyCurve(c,a)
        assertEquals(Offset(60f,400f),vertical.start)
        assertEquals(Offset(100f,100f),vertical.end)
    }

    @Test fun rewireEitherEndRetainsMetadataAndRejectsSelfLoops() {
        val old=StoryLink(42,1,2,"Порт",true)
        val start=StoryWire(2,c.center,old,true)
        val end=StoryWire(1,c.center,old)
        assertEquals(old.copy(from=3),start.draft(cards))
        assertEquals(old.copy(to=3),end.draft(cards))
        assertEquals(storyCurve(c,b),start.curve(cards))
        assertEquals(storyCurve(a,c),end.curve(cards))
        assertNull(StoryWire(1,a.center).draft(cards))
        assertNull(StoryWire(1,b.center,old).draft(cards))
        val cursor=Offset(-20f,190f)
        assertEquals(cursor,StoryWire(1,cursor).curve(cards)?.end)
        assertNull(StoryWire(1,cursor).draft(cards))
    }
}
