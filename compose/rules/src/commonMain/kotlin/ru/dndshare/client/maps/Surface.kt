package ru.dndshare.client.maps

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable
data class GridCell(val x: Int, val y: Int)

@Serializable
data class SurfacePoint(val x: Float, val y: Float, val elevation: Float, val cell: GridCell? = null)

@Serializable
data class Socket(
    val x: Int, val y: Int, val width: Int, val height: Int, val elevation: Float,
    val insertionRise: Float = 0f, val insertionRises: Map<String, Float>? = null,
)

data class Placement(val elevation: Float, val supports: Set<String>)

fun TileView.covers(col: Int, row: Int) = col in x until x + width && row in y until y + height

fun TileView.transform(px: Float, py: Float, elevation: Float): SurfacePoint {
    val u = if (mirrored) model.width - px else px
    val v = py
    return when (rotation) {
        90 -> SurfacePoint(x + model.height - v, y + u, elevation)
        180 -> SurfacePoint(x + model.width - u, y + model.height - v, elevation)
        270 -> SurfacePoint(x + v, y + model.width - u, elevation)
        else -> SurfacePoint(x + u, y + v, elevation)
    }
}

fun TileView.surface(index: Int, elevation: Float): SurfacePoint {
    val point = requireNotNull(model.placementPoints?.getOrNull(index)) { "Опора недоступна." }
    return transform(point.x, point.y, elevation + point.elevation - model.mountDepth)
}

fun TileView.pointIndices(col: Int, row: Int): List<Int> {
    if (!model.canStand) return emptyList()
    return model.placementPoints.orEmpty().mapIndexedNotNull { index, p ->
        val local = p.cell ?: GridCell(floor(p.x).toInt(), floor(p.y).toInt())
        val world = transform(local.x + .5f, local.y + .5f, 0f)
        index.takeIf { floor(world.x).toInt() == col && floor(world.y).toInt() == row }
    }
}

private data class Support(val tile: String, val socket: Socket, val base: Float) {
    fun height(model: TileModel) = base + if (model.mountDepth <= 0f) 0f else
        socket.insertionRises?.get(model.mountProfile) ?: socket.insertionRise
}

// Shared with internal/battlemap/placement.go. The highest overlapping sockets support the next floor.
fun List<TileView>.placements(): Map<String, Placement> {
    val planes = mutableMapOf<String, Placement>()
    var sockets = mutableMapOf<GridCell, Support>()
    var previous = -1
    for ((level, tiles) in groupBy { it.level }.entries.sortedBy { it.key }) {
        require(level in 0..15 && level == previous + 1) { "Не найден опорный уровень." }
        val next = mutableMapOf<GridCell, Support>()
        for (tile in tiles) {
            require(tile.width in 1..160 && tile.height in 1..160)
            val hits = mutableListOf<Support>()
            if (level > 0) {
                for (y in tile.y until tile.y + tile.height) for (x in tile.x until tile.x + tile.width) {
                    sockets[GridCell(x, y)]?.let(hits::add)
                }
                require(hits.isNotEmpty()) { "Для верхнего уровня нужен опорный слот под плиткой." }
            }
            val elevation = max(0f, hits.maxOfOrNull { it.height(tile.model) } ?: 0f)
            val parents = hits.filter { abs(it.height(tile.model) - elevation) <= .015f }.map { it.tile }.toSet()
            planes[tile.id] = Placement(elevation, parents)
            for (slot in tile.model.supportSlots.orEmpty()) {
                require(slot.width in 1..160 && slot.height in 1..160)
                val entry = Support(tile.id, slot, elevation + slot.elevation - tile.model.mountDepth)
                for (y in slot.y until slot.y + slot.height) for (x in slot.x until slot.x + slot.width) {
                    val point = tile.transform(x + .5f, y + .5f, 0f)
                    next[GridCell(floor(point.x).toInt(), floor(point.y).toInt())] = entry
                }
            }
        }
        sockets = next
        previous = level
    }
    return planes
}
