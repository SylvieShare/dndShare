package ru.dndshare.client

import kotlin.test.*
import ru.dndshare.client.maps.*

class ModelPaletteTest {
    private val floor=TileModel("uuid","Пол","floor",1,1,collection="castle",collectionName="Замок",
        category="floor",code="FL-2",groupName="Мозаика",variantCode="set-10",definitionId="STONE-20")

    @Test fun packsVariantsNumericOrderAndSearch() {
        val early=floor.copy(id="2",variantCode="set-2",definitionId="STONE-2",hasDecor=true,lightCount=1)
        val rows=listOf(floor,floor.copy(id="3",code="FL-10"),early,floor.copy(id="4",collection="garden"),
            floor.copy(id="hidden",hidden=true))
        val sections=modelSections(rows,ModelFilter())
        assertEquals(3,sections.size)
        assertEquals(listOf("2","uuid"),sections[0].models.map { it.id })
        assertEquals("4",sections[1].models.single().id)
        assertEquals("3",sections[2].models.single().id)
        val both=ModelFilter(pack="castle",decor=true,lights=true,search="  Моза ")
        assertEquals(early,modelSections(rows,both).single().models.single())
        assertTrue(modelSections(rows,both.copy(lights=false)).isEmpty())
        assertTrue(ModelFilter(search="stone-20").matches(floor))
    }

    @Test fun explicitCategoryWinsOverWallGeometryAndShapesStaySeparate() {
        val straight=floor.copy(category="wall",tileType="wall-straight")
        val angle=straight.copy(id="2",tileType="wall-angle")
        val water=straight.copy(id="3",category="water")
        val rows=listOf(water,angle,straight)
        val walls=modelSections(rows,ModelFilter(category="wall"))
        assertEquals(listOf("Прямые стены","Внутренние углы"),walls.map { it.shape })
        assertEquals(water,modelSections(rows,ModelFilter(category="water")).single().models.single())
        assertEquals("wall",angle.copy(category="").family)
    }
}
