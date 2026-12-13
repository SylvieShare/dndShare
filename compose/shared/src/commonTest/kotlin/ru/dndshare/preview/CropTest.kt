package ru.dndshare.preview

import kotlin.test.*

class CropTest {
    @Test fun cropInsideImageAtAllEdgesAndZooms() {
        for ((w,h) in listOf(1600 to 900, 800 to 1500, 1000 to 1000, 3 to 1)) {
            for (zoom in listOf(1f, 2.5f, 6f)) for (position in listOf(-1f,.5f,2f)) for (icon in listOf(true,false)) {
                val area = Crop(zoom, position, position).bounds(w,h,icon)
                assertTrue(area.left >= 0 && area.top >= 0 && area.right <= w && area.bottom <= h)
                assertTrue(area.width > 0 && area.height > 0)
                if (icon) assertEquals(area.width, area.height)
                else assertTrue(kotlin.math.abs(area.width - area.height * .8f) < 1)
            }
        }
    }
}
