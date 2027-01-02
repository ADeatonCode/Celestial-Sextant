package com.example.sensors

import com.example.almanac.ObservedLimb
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class LimbEdgeFit(
    val limb: ObservedLimb,
    val imgX: Float,
    val imgY: Float,
    val contrast: Double,
    val residualPx: Double,
    val reliable: Boolean,
    val rejectReason: String? = null
)

data class LimbDiskDetection(
    val centroidX: Float,
    val centroidY: Float,
    val diskRadiusPx: Double,
    val expectedSdPx: Double,
    val saturatedFraction: Double,
    val lower: LimbEdgeFit?,
    val upper: LimbEdgeFit?,
    val chosenLimb: ObservedLimb?,
    val chosenX: Float,
    val chosenY: Float,
    val contrast: Double,
    val residualPx: Double,
    val reliable: Boolean,
    val rejectReason: String?
)

/**
 * Finds the Sun/Moon limb edge along local vertical in image space.
 * [skyUpX]/[skyUpY] point toward the zenith, so a 180° phone flip does not swap
 * the physical upper and lower limbs.
 */
object LimbEdgeDetector {
    const val MIN_DISK_RADIUS_PX = 6.0
    const val MIN_EDGE_CONTRAST = 18.0
    const val MAX_RADIUS_FRACTION_ERROR = 0.45

    fun detect(
        luma: ByteArray,
        width: Int,
        height: Int,
        searchCenterX: Float,
        searchCenterY: Float,
        searchRadiusPx: Float,
        skyUpX: Float,
        skyUpY: Float,
        expectedSdPx: Double,
        bodyId: String,
        moonLitLimb: ObservedLimb? = null,
        moonIlluminatedFraction: Double = 1.0
    ): LimbDiskDetection {
        val fail = { reason: String ->
            LimbDiskDetection(
                centroidX = searchCenterX,
                centroidY = searchCenterY,
                diskRadiusPx = 0.0,
                expectedSdPx = expectedSdPx,
                saturatedFraction = 0.0,
                lower = null,
                upper = null,
                chosenLimb = null,
                chosenX = searchCenterX,
                chosenY = searchCenterY,
                contrast = 0.0,
                residualPx = 99.0,
                reliable = false,
                rejectReason = reason
            )
        }
        if (width < 8 || height < 8 || luma.size < width * height) {
            return fail("image too small")
        }

        val seed = findDiskSeed(luma, width, height, searchCenterX, searchCenterY, searchRadiusPx)
            ?: return fail("disk not found")

        val upLen = hypot(skyUpX.toDouble(), skyUpY.toDouble()).coerceAtLeast(1e-6)
        val ux = (skyUpX / upLen).toFloat()
        val uy = (skyUpY / upLen).toFloat()

        val radiusGuess = estimateRadiusPx(luma, width, height, seed.imgX, seed.imgY, searchRadiusPx)
        if (radiusGuess < MIN_DISK_RADIUS_PX) {
            return fail("disk too small in pixels")
        }

        val fitted = refineDiskCenter(luma, width, height, seed.imgX, seed.imgY, radiusGuess)
        val cx = fitted.first
        val cy = fitted.second
        val radiusFit = fitted.third
        if (radiusFit < MIN_DISK_RADIUS_PX) {
            return fail("disk too small in pixels")
        }
        if (expectedSdPx >= MIN_DISK_RADIUS_PX) {
            val frac = abs(radiusFit - expectedSdPx) / expectedSdPx
            if (frac > MAX_RADIUS_FRACTION_ERROR) {
                return fail("disk radius disagrees with almanac SD")
            }
        }

        val satFrac = saturatedFraction(luma, width, height, cx, cy, radiusFit)
        val lowerProfile = fitLimbEdge(
            luma, width, height, cx, cy, -ux, -uy, radiusFit, ObservedLimb.LOWER
        )
        val upperProfile = fitLimbEdge(
            luma, width, height, cx, cy, ux, uy, radiusFit, ObservedLimb.UPPER
        )
        val fitTrusted = expectedSdPx < MIN_DISK_RADIUS_PX ||
            abs(radiusFit - expectedSdPx) / expectedSdPx <= 0.12
        val lower = if (fitTrusted) placeLimbOnCircle(lowerProfile, cx, cy, -ux, -uy, radiusFit) else lowerProfile
        val upper = if (fitTrusted) placeLimbOnCircle(upperProfile, cx, cy, ux, uy, radiusFit) else upperProfile

        val choice = chooseLimb(
            bodyId = bodyId,
            lower = lower,
            upper = upper,
            moonLitLimb = moonLitLimb,
            moonIlluminatedFraction = moonIlluminatedFraction
        )
        val chosenFit = when (choice.limb) {
            ObservedLimb.LOWER -> lower
            ObservedLimb.UPPER -> upper
            else -> null
        }
        val reliable = choice.limb != null && chosenFit?.reliable == true && satFrac < 0.55
        val reason = when {
            satFrac >= 0.55 -> "limb saturated"
            !reliable -> choice.reason ?: chosenFit?.rejectReason ?: "limb edge unreliable"
            else -> null
        }
        return LimbDiskDetection(
            centroidX = cx,
            centroidY = cy,
            diskRadiusPx = radiusFit,
            expectedSdPx = expectedSdPx,
            saturatedFraction = satFrac,
            lower = lower,
            upper = upper,
            chosenLimb = if (reliable) choice.limb else null,
            chosenX = chosenFit?.imgX ?: seed.imgX,
            chosenY = chosenFit?.imgY ?: seed.imgY,
            contrast = chosenFit?.contrast ?: 0.0,
            residualPx = chosenFit?.residualPx ?: 99.0,
            reliable = reliable,
            rejectReason = reason
        )
    }

    data class LimbChoice(val limb: ObservedLimb?, val reason: String?)

    fun chooseLimb(
        bodyId: String,
        lower: LimbEdgeFit?,
        upper: LimbEdgeFit?,
        moonLitLimb: ObservedLimb?,
        moonIlluminatedFraction: Double
    ): LimbChoice {
        val lowerOk = lower?.reliable == true
        val upperOk = upper?.reliable == true
        if (bodyId.equals("SUN", ignoreCase = true)) {
            return when {
                lowerOk -> LimbChoice(ObservedLimb.LOWER, null)
                upperOk -> LimbChoice(ObservedLimb.UPPER, null)
                else -> LimbChoice(null, "Sun limb not found")
            }
        }
        if (bodyId.equals("MOON", ignoreCase = true)) {
            val fullish = moonIlluminatedFraction >= 0.95
            if (fullish) {
                return when {
                    lowerOk -> LimbChoice(ObservedLimb.LOWER, null)
                    upperOk -> LimbChoice(ObservedLimb.UPPER, null)
                    else -> LimbChoice(null, "Moon limb not found")
                }
            }
            return when (moonLitLimb) {
                ObservedLimb.LOWER -> if (lowerOk) LimbChoice(ObservedLimb.LOWER, null)
                else LimbChoice(null, "Moon lower limb not lit or unreliable")
                ObservedLimb.UPPER -> if (upperOk) LimbChoice(ObservedLimb.UPPER, null)
                else LimbChoice(null, "Moon upper limb not lit or unreliable")
                else -> LimbChoice(null, "Moon limb not found: neither upper nor lower limb is lit")
            }
        }
        return LimbChoice(ObservedLimb.CENTER, null)
    }

    fun skyUpInViewport(opticalRollDeg: Double): Pair<Float, Float> {
        val r = Math.toRadians(opticalRollDeg)
        return (-kotlin.math.sin(r)).toFloat() to (-kotlin.math.cos(r)).toFloat()
    }

    private data class DiskSeed(val imgX: Float, val imgY: Float)

    private fun findDiskSeed(
        luma: ByteArray,
        width: Int,
        height: Int,
        searchCenterX: Float,
        searchCenterY: Float,
        searchRadiusPx: Float
    ): DiskSeed? {
        val r = searchRadiusPx.coerceAtLeast(8f)
        val rSq = r * r
        val minX = max(1, (searchCenterX - r).toInt())
        val maxX = min(width - 2, (searchCenterX + r).toInt())
        val minY = max(1, (searchCenterY - r).toInt())
        val maxY = min(height - 2, (searchCenterY + r).toInt())
        if (minX >= maxX || minY >= maxY) return null
        val border = ArrayList<Int>()
        for (x in minX..maxX) {
            border += luma[minY * width + x].toInt() and 0xFF
            border += luma[maxY * width + x].toInt() and 0xFF
        }
        border.sort()
        val bg = if (border.isEmpty()) 12.0 else border[border.size / 2].toDouble()
        val floor = bg + 22.0
        var wSum = 0.0
        var wx = 0.0
        var wy = 0.0
        var n = 0
        for (y in minY..maxY) {
            val dy = y - searchCenterY
            for (x in minX..maxX) {
                val dx = x - searchCenterX
                if (dx * dx + dy * dy > rSq) continue
                val v = (luma[y * width + x].toInt() and 0xFF).toDouble()
                if (v >= floor) {
                    val w = v - bg
                    wSum += w
                    wx += w * x
                    wy += w * y
                    n++
                }
            }
        }
        if (n < 12 || wSum <= 0.0) return null
        return DiskSeed((wx / wSum).toFloat(), (wy / wSum).toFloat())
    }

    private fun estimateRadiusPx(
        luma: ByteArray,
        width: Int,
        height: Int,
        cx: Float,
        cy: Float,
        searchRadiusPx: Float
    ): Double {
        val maxR = min(searchRadiusPx.toDouble(), min(width, height) / 2.0 - 2.0)
        val dirs = arrayOf(
            1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f,
            0.707f to 0.707f, -0.707f to 0.707f, 0.707f to -0.707f, -0.707f to -0.707f
        )
        val radii = ArrayList<Double>()
        for ((dx, dy) in dirs) {
            var bestR = 0.0
            var bestDrop = 0.0
            var r = 3.0
            while (r < maxR) {
                val inside = sample(luma, width, height, cx + dx * (r - 1.2).toFloat(), cy + dy * (r - 1.2).toFloat())
                val outside = sample(luma, width, height, cx + dx * (r + 1.2).toFloat(), cy + dy * (r + 1.2).toFloat())
                val drop = inside - outside
                if (drop > bestDrop) {
                    bestDrop = drop
                    bestR = r
                }
                r += 0.5
            }
            if (bestDrop >= 10.0) radii += bestR
        }
        if (radii.isEmpty()) return 0.0
        // Outer limb is the farthest strong edge. A crescent terminator is closer
        // to a lit-side seed and must not shrink the disk radius.
        return radii.maxOrNull() ?: 0.0
    }

    private fun refineDiskCenter(
        luma: ByteArray,
        width: Int,
        height: Int,
        seedX: Float,
        seedY: Float,
        radiusGuess: Double
    ): Triple<Float, Float, Double> {
        val pts = ArrayList<Pair<Float, Float>>()
        for (k in 0 until 24) {
            val ang = k * Math.PI / 12.0
            val dx = kotlin.math.cos(ang).toFloat()
            val dy = kotlin.math.sin(ang).toFloat()
            val edge = fitLimbEdge(luma, width, height, seedX, seedY, dx, dy, radiusGuess, ObservedLimb.CENTER)
            val outside = sample(
                luma, width, height,
                edge.imgX + dx * 2.2f,
                edge.imgY + dy * 2.2f
            )
            val inside = sample(
                luma, width, height,
                edge.imgX - dx * 2.2f,
                edge.imgY - dy * 2.2f
            )
            // Keep outer-limb edges only. A crescent terminator stays bright on the lit side
            // and must not pull the circle fit inward.
            if (edge.contrast >= MIN_EDGE_CONTRAST && outside < inside - 12.0 && outside < 40.0) {
                pts += edge.imgX to edge.imgY
            }
        }
        if (pts.size < 6) return Triple(seedX, seedY, radiusGuess)
        // Algebraic circle fit: x^2 + y^2 + Dx + Ey + F = 0
        var sX = 0.0; var sY = 0.0; var sX2 = 0.0; var sY2 = 0.0; var sXY = 0.0
        var sX3 = 0.0; var sY3 = 0.0; var sX2Y = 0.0; var sXY2 = 0.0
        for ((x, y) in pts) {
            val xd = x.toDouble(); val yd = y.toDouble()
            val x2 = xd * xd; val y2 = yd * yd
            sX += xd; sY += yd; sX2 += x2; sY2 += y2; sXY += xd * yd
            sX3 += x2 * xd; sY3 += y2 * yd; sX2Y += x2 * yd; sXY2 += xd * y2
        }
        val n = pts.size.toDouble()
        val c = n * sX2 - sX * sX
        val d = n * sXY - sX * sY
        val e = n * sY2 - sY * sY
        val g = 0.5 * (n * sX3 + n * sXY2 - sX * (sX2 + sY2))
        val h = 0.5 * (n * sY3 + n * sX2Y - sY * (sX2 + sY2))
        val denom = c * e - d * d
        if (abs(denom) < 1e-6) return Triple(seedX, seedY, radiusGuess)
        val cx = ((g * e - d * h) / denom).toFloat()
        val cy = ((c * h - d * g) / denom).toFloat()
        var rSum = 0.0
        for ((x, y) in pts) rSum += hypot((x - cx).toDouble(), (y - cy).toDouble())
        val r = rSum / pts.size
        if (!cx.isFinite() || !cy.isFinite() || r < MIN_DISK_RADIUS_PX) {
            return Triple(seedX, seedY, radiusGuess)
        }
        return Triple(cx, cy, r)
    }

    private fun placeLimbOnCircle(
        profile: LimbEdgeFit,
        cx: Float,
        cy: Float,
        dirX: Float,
        dirY: Float,
        radius: Double
    ): LimbEdgeFit {
        if (profile.contrast < MIN_EDGE_CONTRAST) return profile
        val imgX = cx + dirX * radius.toFloat()
        val imgY = cy + dirY * radius.toFloat()
        val profileDist = hypot((profile.imgX - cx).toDouble(), (profile.imgY - cy).toDouble())
        val residual = abs(profileDist - radius)
        val reliable = residual <= max(0.8, radius * 0.12)
        return profile.copy(
            imgX = imgX,
            imgY = imgY,
            residualPx = residual,
            reliable = reliable,
            rejectReason = if (reliable) null else "edge disagrees with disk fit"
        )
    }

    private fun fitLimbEdge(
        luma: ByteArray,
        width: Int,
        height: Int,
        cx: Float,
        cy: Float,
        dirX: Float,
        dirY: Float,
        radiusGuess: Double,
        limb: ObservedLimb
    ): LimbEdgeFit {
        val samples = ArrayList<Pair<Double, Double>>()
        var t = max(1.0, radiusGuess - 6.0)
        val tMax = radiusGuess + 6.0
        while (t <= tMax) {
            val x = cx + dirX * t.toFloat()
            val y = cy + dirY * t.toFloat()
            samples += t to sample(luma, width, height, x, y)
            t += 0.10
        }
        if (samples.size < 8) {
            return LimbEdgeFit(limb, cx, cy, 0.0, 99.0, false, "edge profile too short")
        }
        var bestIdx = 1
        var bestGrad = 0.0
        for (i in 1 until samples.size) {
            val grad = samples[i - 1].second - samples[i].second
            if (grad > bestGrad) {
                bestGrad = grad
                bestIdx = i
            }
        }
        val inside = samples.first().second
        val outside = samples.last().second
        val contrast = inside - outside
        if (contrast < MIN_EDGE_CONTRAST || bestGrad < 4.0) {
            return LimbEdgeFit(limb, cx, cy, contrast, 99.0, false, "low edge contrast")
        }
        val half = (inside + outside) / 2.0
        var edgeT = samples[bestIdx].first
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            if (a.second >= half && b.second <= half) {
                val span = (a.second - b.second).coerceAtLeast(1e-6)
                val frac = ((a.second - half) / span).coerceIn(0.0, 1.0)
                edgeT = a.first + frac * (b.first - a.first)
                break
            }
        }
        val imgX = cx + dirX * edgeT.toFloat()
        val imgY = cy + dirY * edgeT.toFloat()
        val residual = abs(edgeT - radiusGuess)
        val reliable = residual <= max(1.8, radiusGuess * 0.28) && contrast >= MIN_EDGE_CONTRAST
        return LimbEdgeFit(
            limb = limb,
            imgX = imgX,
            imgY = imgY,
            contrast = contrast,
            residualPx = residual,
            reliable = reliable,
            rejectReason = if (reliable) null else "edge residual too large"
        )
    }

    private fun saturatedFraction(
        luma: ByteArray,
        width: Int,
        height: Int,
        cx: Float,
        cy: Float,
        radius: Double
    ): Double {
        val r = radius.coerceAtLeast(2.0)
        val minX = max(0, (cx - r).toInt())
        val maxX = min(width - 1, (cx + r).toInt())
        val minY = max(0, (cy - r).toInt())
        val maxY = min(height - 1, (cy + r).toInt())
        var sat = 0
        var n = 0
        val rSq = r * r
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy > rSq) continue
                n++
                if ((luma[y * width + x].toInt() and 0xFF) >= 250) sat++
            }
        }
        return if (n == 0) 0.0 else sat.toDouble() / n.toDouble()
    }

    private fun sample(luma: ByteArray, width: Int, height: Int, x: Float, y: Float): Double {
        val x0 = x.toInt().coerceIn(0, width - 2)
        val y0 = y.toInt().coerceIn(0, height - 2)
        val fx = (x - x0).coerceIn(0f, 1f)
        val fy = (y - y0).coerceIn(0f, 1f)
        fun p(ix: Int, iy: Int) = (luma[iy * width + ix].toInt() and 0xFF).toDouble()
        val a = p(x0, y0) * (1 - fx) + p(x0 + 1, y0) * fx
        val b = p(x0, y0 + 1) * (1 - fx) + p(x0 + 1, y0 + 1) * fx
        return a * (1 - fy) + b * fy
    }

    fun renderSyntheticDisk(
        width: Int,
        height: Int,
        cx: Float,
        cy: Float,
        radius: Float,
        skyUpX: Float,
        skyUpY: Float,
        litDirX: Float,
        litDirY: Float,
        crescent: Boolean,
        background: Int = 12,
        disk: Int = 210
    ): ByteArray {
        val out = ByteArray(width * height) { background.toByte() }
        val litLen = hypot(litDirX.toDouble(), litDirY.toDouble()).coerceAtLeast(1e-6)
        val lx = (litDirX / litLen).toFloat()
        val ly = (litDirY / litLen).toFloat()
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                val d = hypot(dx.toDouble(), dy.toDouble())
                if (d <= radius + 0.4f) {
                    val lit = if (!crescent) {
                        true
                    } else {
                        dx * lx + dy * ly > 0.05f * radius
                    }
                    // 50% contour sits on the geometric radius.
                    val edge = ((radius + 0.4f - d) / 0.8f).coerceIn(0.0, 1.0)
                    val value = if (lit) {
                        (background + (disk - background) * edge).roundToInt()
                    } else {
                        (background + 18 * edge).roundToInt()
                    }
                    out[y * width + x] = value.coerceIn(0, 255).toByte()
                }
            }
        }
        return out
    }
}
