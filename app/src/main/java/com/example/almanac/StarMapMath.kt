package com.example.almanac

import com.example.navigation.CelestialFixSolver
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * One spot on our round sky map (center is straight overhead, outer ring is the ground).
 */
data class DomePoint(
    val x: Float,
    val y: Float,
    val altDeg: Double,
    val azDeg: Double
)

/**
 * One star pattern placed where it appears in your sky right now.
 */
data class ProjectedConstellation(
    val id: String,
    val name: String,
    val vertices: List<DomePoint>,
    val edges: List<Pair<Int, Int>>,
    val labelPoint: DomePoint?
)

/**
 * Math that flattens the curved sky onto a round map you can tap and zoom.
 *
 * Middle = straight overhead. Outer edge = the horizon where sky meets ground.
 * When [topAzimuthDeg] is 0°, North is at the top. When it uses your phone's compass,
 * the map turns so whatever is in front of you sits at the top.
 */
object StarMapMath {

    fun projectAltAz(
        altDeg: Double,
        azDeg: Double,
        topAzimuthDeg: Double
    ): DomePoint {
        val clampedAlt = altDeg.coerceIn(-10.0, 90.0)
        val r = ((90.0 - clampedAlt) / 90.0).toFloat()
        val relAzRad = ((azDeg - topAzimuthDeg) * PI) / 180.0
        val x = (r * sin(relAzRad)).toFloat()
        val y = (-r * cos(relAzRad)).toFloat()
        return DomePoint(
            x = x,
            y = y,
            altDeg = altDeg,
            azDeg = AlmanacEngine.normalizeDegrees(azDeg)
        )
    }

    /**
     * Turns a spot on the unit circle into real screen pixels after zooming and dragging.
     */
    fun domeToScreen(
        point: DomePoint,
        centerX: Float,
        centerY: Float,
        domeRadiusPx: Float,
        zoom: Float,
        panX: Float,
        panY: Float
    ): Pair<Float, Float> = Pair(
        centerX + panX + point.x * domeRadiusPx * zoom,
        centerY + panY + point.y * domeRadiusPx * zoom
    )

    /**
     * Finds where each star pattern sits in your sky right now for the given time and spot on Earth.
     *
     * Lines stay visible if at least one end is near or above the horizon so shapes don't break.
     */
    fun projectConstellations(
        ghaAriesDeg: Double,
        latDeg: Double,
        lonDeg: Double,
        topAzimuthDeg: Double
    ): List<ProjectedConstellation> {
        return ConstellationCatalog.constellations.mapNotNull { def ->
            val vertices = def.stars.map { star ->
                val raDeg = star.raHours * 15.0
                val ghaDeg = AlmanacEngine.normalizeDegrees(ghaAriesDeg - raDeg)
                val (_, hcDeg, znDeg) = CelestialFixSolver.computeHcAndZn(
                    latDeg = latDeg,
                    lonDeg = lonDeg,
                    ghaDeg = ghaDeg,
                    decDeg = star.decDeg
                )
                projectAltAz(altDeg = hcDeg, azDeg = znDeg, topAzimuthDeg = topAzimuthDeg)
            }
            val visibleEdges = def.edges.filter { (a, b) ->
                vertices[a].altDeg >= -3.0 || vertices[b].altDeg >= -3.0
            }
            if (visibleEdges.isEmpty()) return@mapNotNull null

            val labelVertex = vertices.getOrNull(def.labelIndex)?.takeIf { it.altDeg >= 2.0 }
                ?: vertices.firstOrNull { it.altDeg >= 2.0 }

            ProjectedConstellation(
                id = def.id,
                name = def.name,
                vertices = vertices,
                edges = visibleEdges,
                labelPoint = labelVertex
            )
        }
    }

    /**
     * Finds the star closest to where your finger tapped, or returns null if you tapped empty sky.
     */
    fun findTappedBodyId(
        tapX: Float,
        tapY: Float,
        bodyPositions: List<Pair<String, Pair<Float, Float>>>,
        hitRadiusPx: Float
    ): String? {
        var bestId: String? = null
        var bestDist = hitRadiusPx
        for ((id, pos) in bodyPositions) {
            val dist = hypot(tapX - pos.first, tapY - pos.second)
            if (dist <= bestDist) {
                bestDist = dist
                bestId = id
            }
        }
        return bestId
    }
}
