package ru.dndshare.client.maps

import kotlin.math.*
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*

class CameraEditingTest {
    private val source=SceneView(Vertex(5f,6f,11f),Vertex(5f,0f,3f),Vertex(0f,1f,0f),12f,1.5f)
    private fun camera(view:SceneView)=MapCamera(14,12,900f,600f,1f,0f,0f,0f,90f,view)

    @Test fun shorterMarkerPreservesViewForManyAnglesAndZooms() {
        for (yaw in 0..330 step 30) for (pitch in listOf(18f,45f,89f,90f)) for (scale in listOf(.75f,1f,4f)) {
            val view=MapCamera(30,26,900f,600f,scale,23f,-14f,yaw.toFloat(),pitch)
            val snapshot=assertNotNull(view.capture())
            val stored=snapshot.editorCamera()
            val delta=stored.position-stored.target
            assertEquals((stored.width/4f).coerceIn(1f,6f),sqrt(delta.dot(delta)),.0001f)
            val restored=camera(stored)
            for (p in listOf(Vertex(0f,0f,0f),Vertex(13.5f,2f,9f),Vertex(29f,7f,25f))) {
                val a=view.project(p.x,p.z,p.y)
                val b=restored.project(p.x,p.z,p.y)
                assertEquals(a.x,b.x,.02f)
                assertEquals(a.y,b.y,.02f)
            }
        }
    }

    @Test fun moveAndAimOnTheSelectedPlaneAndRejectDegeneratePoses() {
        val edited=source.translated(-2f,5f)!!
        assertEquals(Vertex(3f,6f,16f),edited.position)
        assertEquals(Vertex(3f,0f,8f),edited.target)
        assertEquals(source.eye,edited.eye)
        assertNull(source.translated(2001f,0f))
        val vertical=source.lookingAt(5f,11f)!!
        assertEquals(Vertex(0f,0f,-1f),vertical.up)
        assertNull(vertical.adjusted(0f,11f))
        assertNull(source.adjusted(1f,0f))
        val observer=camera(source)
        val point=observer.project(4.5f,7f,3f)
        val restored=assertNotNull(observer.onPlane(point.x,point.y,3f))
        assertEquals(4.5f,restored.x,.0001f)
        assertEquals(7f,restored.z,.0001f)
    }

    @Test fun oppositeShotsHaveAnOrthonormalPathWithExactEndpoints() {
        val back=SceneView(Vertex(5f,-6f,-5f),source.target,source.up,48f,.5f)
        val transition=CameraTransition(source,back)
        assertEquals(source,transition.at(0f))
        assertEquals(back,transition.at(1f))
        assertEquals(24f,transition.at(.5f).width,.001f)
        var previous=source
        for (step in 1..100) {
            val pose=transition.at(step/100f)
            assertTrue(pose.eye.dot(previous.eye)>.99f)
            // The wire "up" is an orientation hint. The actual screen axes are right and down.
            assertTrue(pose.down.dot(previous.down)>.99f)
            assertEquals(0f,pose.eye.dot(pose.down),.0001f)
            assertEquals(0f,pose.eye.dot(pose.right),.0001f)
            assertEquals(1f,pose.down.dot(pose.down),.0001f)
            assertEquals(0f,pose.right.dot(pose.down),.0001f)
            assertEquals(1f,pose.right.dot(pose.right),.0001f)
            assertNotNull(SceneView.read(pose.json()))
            previous=pose
        }
    }

    @Test fun reCapturePreservesLetterboxAndFrameDimensions() {
        val view=camera(source).copy(viewWidth=320f,viewHeight=915f)
        assertEquals(source,view.capture())
        val zoom=view.copy(zoom=2f,panX=8f,panY=4f).capture()!!
        assertEquals(6f,zoom.width)
        assertEquals(source.aspect,zoom.aspect)
        val camera=camera(zoom)
        val frame=zoom.frame().map { camera.project(it.x,it.z,it.y) }
        assertEquals(900f,frame[1].x-frame[0].x,.001f)
        assertEquals(600f,frame[2].y-frame[1].y,.001f)
        val turned=assertNotNull(zoom.orbitBy(90f,0f))
        assertEquals(zoom.target,turned.target)
        assertTrue(turned.eye.x>.7f)
    }

    @Test fun oneCameraGestureCreatesOneUndoStepAndLastRemovalOmitsTheArray() {
        val original=MapDraft(buildJsonObject {
            put("owned",true);put("revision",1);put("document",newMapDocument(10,8))
        })
        val added=original.change(original.document.saveCamera("Зал",source))
        val id=added.document.rows("cameras").single().getValue("id").jsonPrimitive.content
        val moved=added.change(added.document.saveCamera("Зал",source.translated(1f,1f)!!,id))
        assertEquals(added.document,moved.undo().document)
        val removed=moved.change(moved.document.deleteCamera(id))
        assertFalse("cameras" in removed.document)
        assertEquals(moved.document,removed.undo().document)
        val another=removed.change(removed.document.saveCamera("У входа",source))
        assertEquals(1,another.document.rows("cameras").size)
    }
}
