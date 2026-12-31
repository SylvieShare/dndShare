package ru.dndshare.preview

import androidx.compose.ui.geometry.*
import kotlin.test.*
import ru.dndshare.data.*
import ru.dndshare.preview.sessions.*

class StoryWiresTest {
    @Test fun migratedCameraAccountsForPanelsAndFitsSmallGraphs() {
        val prior=PriorCamera(1.15f,BoardPoint(398.7f,253.8f))
        val content=Rect(0f,0f,640f,432f)
        val frame=androidx.compose.ui.geometry.Size(1039f,651f)
        assertEquals(Offset(12f,12f),prior.localPan(Offset(401f,289f),frame,content))
        val moved=PriorCamera(1f,BoardPoint(510f,350f))
        assertEquals(Offset(109f,61f),moved.localPan(Offset(401f,289f),frame,content))
        val phone=androidx.compose.ui.geometry.Size(314f,740f)
        val panned=PriorCamera(1f,BoardPoint(-100f,350f))
        assertEquals(Offset(-176f,120f),panned.localPan(Offset(76f,230f),phone,content))
    }

    @Test fun explicitFitCentersTheContentBetweenToolbarsAndAdaptsToTheViewport() {
        val content=Rect(-120f,20f,520f,452f)
        for(width in listOf(313f, 1040f)) for(chapters in listOf(false,true)) {
            val viewport=androidx.compose.ui.geometry.Size(width,690f)
            val camera=fittedStoryCamera(content,viewport,chapters)
            assertTrue(camera.fitted)
            assertEquals(if(width==313f) .4453125f else 1f,camera.scale,.0001f)
            val pan=viewport.center-camera.center.offset()*camera.scale
            val projected=content.center*camera.scale+pan
            assertEquals(width/2f,projected.x,.01f)
            assertEquals(if(chapters) 346f else 318f,projected.y,.01f)
            assertTrue(content.left*camera.scale+pan.x >= 13.99f)
            assertTrue(content.bottom*camera.scale+pan.y <= viewport.height-68f)
        }
    }

    @Test fun connectionHandleLeavesRoomForTitleAndClearsDialogue() {
        for(scale in listOf(.4453125f,1f,2f)) for(density in listOf(1f,2.625f)){
            val card=Rect(16f,52f,16f+300*scale*density,52f+165*scale*density)
            val port=storyPort(card,density,scale)
            val titleEnd=card.right-(12f+port.headerInset.value)*scale*density
            assertTrue(titleEnd < port.origin.x)
            assertTrue(port.origin.y>=card.top)
            assertTrue(port.origin.y+port.size.value*density<=card.top+55f*scale*density)
        }
    }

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
