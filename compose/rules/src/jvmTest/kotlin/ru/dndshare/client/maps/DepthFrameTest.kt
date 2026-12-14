package ru.dndshare.client.maps

import kotlin.test.*

class DepthFrameTest {
    @Test fun intersectingFacesAreSelectedByPixelDepthInBothOrders() {
        val near = Vertex(0f,0f,1f)
        val far = Vertex(9f,0f,-1f)
        val edge = Vertex(0f,10f,0f)
        val red = 0xffdd0022.toInt()
        val blue = 0xff0022dd.toInt()
        for (reverse in listOf(false,true)) {
            val frame = DepthFrame(10,10)
            fun first() = frame.triangle(near,far,edge,red,7)
            fun second() = frame.triangle(near.copy(z=-1f),far.copy(z=1f),edge,blue,8)
            if (reverse) { second(); first() } else { first(); second() }
            assertEquals(7,frame.owner(0,0))
            assertEquals(8,frame.owner(7,0))
            assertNull(frame.owner(8,8))
            assertNull(frame.owner(-1,1))
            assertEquals(red,frame.colors.first())
            assertContentEquals(byteArrayOf(0xdd.toByte(),0,0x22,0xff.toByte()),frame.rgba().copyOf(4))
        }
    }

    @Test fun worldPositionRoundTripsAtAnyElevationAndWithPan() {
        for (angle in 0..360 step 10) for (pitch in listOf(18f,35f,66f,90f)) {
            val camera = MapCamera(20,30,640f,512f,2.4f,33f,-44f,angle.toFloat(),pitch)
            val projected = camera.project(4.25f,8.75f,2.125f)
            val point = camera.world(projected.x,projected.y,projected.z)
            assertEquals(4.25f,point.x,.0001f)
            assertEquals(8.75f,point.z,.0001f)
            assertEquals(2.125f,point.y,.0001f)
        }
    }

    @Test fun clipsBeforeRasterizing() {
        val frame = DepthFrame(32,32)
        frame.triangle(Vertex(-500f,-300f,1f),Vertex(1400f,80f,2f),Vertex(4f,900f,3f),-1,4)
        assertTrue(frame.colors.all { it == -1 })
        assertFailsWith<IllegalArgumentException> { DepthFrame(9999,9999) }
    }

    @Test fun directionalOcclusionDoesNotChangePicking() {
        val camera = MapCamera(4,4,128f,128f,1f,0f,0f,0f,90f)
        fun plane(frame: DepthFrame, z: Float,owner: Int) {
            val a = camera.project(0f,0f,z)
            val b = camera.project(4f,0f,z)
            val c = camera.project(4f,4f,z)
            val d = camera.project(0f,4f,z)
            frame.triangle(a,b,c,0xff808080.toInt(),owner,true)
            frame.triangle(a,c,d,0xff808080.toInt(),owner,true)
        }
        val screen = DepthFrame(128,128)
        val light = DepthFrame(128,128)
        plane(screen,0f,4)
        plane(light,1f,5)
        screen.finish(camera,false,camera,light)
        assertTrue(screen.colors[64*128+64] and 255 < 128)
        assertEquals(4,screen.owner(64,64))
        assertEquals(0f,screen.position(64,64,camera)?.y ?: -1f,.0001f)
    }
}
