package com.example.almanac

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Precision Astronomical Ephemeris & Sight Reduction Engine supporting both:
 * - USNO / HMNAO Nautical Almanac conventions
 * - French IMCCE / Bureau des Longitudes (SHOM Éphémérides Nautiques) conventions
 *
 * All calculations run deterministically on-device for offline ocean navigation.
 */
object AlmanacEngine {

    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI
    private const val DELTA_T_SECONDS = 69.2 // IERS / USNO Bulletin A estimate for 2025-2027

    val catalog: List<CelestialBody> = listOf(
        CelestialBody("SUN", "Sun", "Soleil", BodyCategory.SOLAR_SYSTEM, hasDiskLimb = true, magnitude = -26.7),
        CelestialBody("MOON", "Moon", "Lune", BodyCategory.SOLAR_SYSTEM, hasDiskLimb = true, magnitude = -12.6),
        CelestialBody("VENUS", "Venus", "Vénus", BodyCategory.SOLAR_SYSTEM, magnitude = -4.2),
        CelestialBody("MARS", "Mars", "Mars", BodyCategory.SOLAR_SYSTEM, magnitude = -1.2),
        CelestialBody("JUPITER", "Jupiter", "Jupiter", BodyCategory.SOLAR_SYSTEM, magnitude = -2.5),
        CelestialBody("SATURN", "Saturn", "Saturne", BodyCategory.SOLAR_SYSTEM, magnitude = 0.5),
        // Primary USNO / IMCCE Selected Navigational Stars (J2000.0 RA & Dec in degrees)
        CelestialBody("POLARIS", "Polaris", "Étoile Polaire", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.0, j2000RaDeg = 37.9545, j2000DecDeg = 89.2641),
        CelestialBody("SIRIUS", "Sirius", "Sirius", BodyCategory.NAVIGATIONAL_STAR, magnitude = -1.46, j2000RaDeg = 101.2872, j2000DecDeg = -16.7161),
        CelestialBody("CANOPUS", "Canopus", "Canopus", BodyCategory.NAVIGATIONAL_STAR, magnitude = -0.74, j2000RaDeg = 95.9879, j2000DecDeg = -52.6957),
        CelestialBody("ARCTURUS", "Arcturus", "Arcturus", BodyCategory.NAVIGATIONAL_STAR, magnitude = -0.05, j2000RaDeg = 213.9153, j2000DecDeg = 19.1824),
        CelestialBody("VEGA", "Vega", "Véga", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.03, j2000RaDeg = 279.2347, j2000DecDeg = 38.7837),
        CelestialBody("CAPELLA", "Capella", "Capella", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.08, j2000RaDeg = 79.1723, j2000DecDeg = 45.9980),
        CelestialBody("RIGEL", "Rigel", "Rigel", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.13, j2000RaDeg = 78.6345, j2000DecDeg = -8.2016),
        CelestialBody("PROCYON", "Procyon", "Procyon", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.34, j2000RaDeg = 114.8255, j2000DecDeg = 5.2250),
        CelestialBody("BETELGEUSE", "Betelgeuse", "Bételgeuse", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.42, j2000RaDeg = 88.7929, j2000DecDeg = 7.4071),
        CelestialBody("ALTAIR", "Altair", "Altaïr", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.76, j2000RaDeg = 297.6958, j2000DecDeg = 8.8683),
        CelestialBody("ALDEBARAN", "Aldebaran", "Aldébaran", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.86, j2000RaDeg = 68.9802, j2000DecDeg = 16.5093),
        CelestialBody("SPICA", "Spica", "L'Épi (Spica)", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.97, j2000RaDeg = 201.2983, j2000DecDeg = -11.1613),
        CelestialBody("ANTARES", "Antares", "Antarès", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.06, j2000RaDeg = 247.3519, j2000DecDeg = -26.4320),
        CelestialBody("POLLUX", "Pollux", "Pollux", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.14, j2000RaDeg = 116.3290, j2000DecDeg = 28.0262),
        CelestialBody("FOMALHAUT", "Fomalhaut", "Fomalhaut", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.16, j2000RaDeg = 344.4127, j2000DecDeg = -29.6222),
        CelestialBody("DENEB", "Deneb", "Deneb", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.25, j2000RaDeg = 310.3580, j2000DecDeg = 45.2803),
        CelestialBody("REGULUS", "Regulus", "Régulus", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.35, j2000RaDeg = 152.0929, j2000DecDeg = 11.9672),
        CelestialBody("DUBHE", "Dubhe", "Dubhé", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.79, j2000RaDeg = 165.9319, j2000DecDeg = 61.7510)
    )

    fun bodyById(id: String): CelestialBody =
        catalog.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: catalog.first()

    fun julianDate(epochMs: Long): Double = epochMs / 86_400_000.0 + 2440587.5

    fun normalizeDegrees(deg: Double): Double {
        var r = deg % 360.0
        if (r < 0.0) r += 360.0
        return r
    }

    /**
     * Computes full ephemeris for [body] at UTC [epochMs] under [standard] (USNO or IMCCE).
     */
    fun computeEphemeris(
        body: CelestialBody,
        epochMs: Long,
        standard: AlmanacStandard
    ): EphemerisData {
        val current = computeInstantCoords(body, epochMs)
        val plusOneHour = computeInstantCoords(body, epochMs + 3_600_000L)

        val baseHourlyRate = when (body.id) {
            "SUN" -> 15.0
            "MOON" -> 14.3166667 // 14° 19.0'
            else -> 15.0 // planets & stars (stars use Aries rate 15° 02.46' -> v = 0)
        }
        val deltaGha = normalizeSignedDelta(plusOneHour.ghaDeg - current.ghaDeg)
        val vCorr = if (body.category == BodyCategory.NAVIGATIONAL_STAR) {
            0.0
        } else {
            (deltaGha - baseHourlyRate) * 60.0
        }
        val dCorr = (plusOneHour.decDeg - current.decDeg) * 60.0

        return EphemerisData(
            body = body,
            epochMs = epochMs,
            standard = standard,
            julianDate = current.jd,
            ghaAriesDeg = current.ghaAriesDeg,
            ghaDeg = current.ghaDeg,
            decDeg = current.decDeg,
            shaDeg = current.shaDeg,
            semiDiameterArcMin = current.sdArcMin,
            horizontalParallaxArcMin = current.hpArcMin,
            vCorrectionArcMinPerHr = vCorr,
            dCorrectionArcMinPerHr = dCorr,
            equationOfTimeMin = current.eotMin
        )
    }

    /**
     * Full sight altitude correction (Hs -> Ha -> Ho) using either:
     * - USNO Nautical Almanac (Bennett refraction & 1.76' sqrt(m) dip)
     * - French IMCCE / SHOM Éphémérides Nautiques (Bureau des Longitudes refraction & 1.775' sqrt(m) dip)
     */
    fun correctAltitude(
        sextantAltDeg: Double,
        limb: ObservedLimb,
        ephemeris: EphemerisData,
        standard: AlmanacStandard,
        indexErrorArcMin: Double,
        heightOfEyeMeters: Double,
        artificialHorizon: Boolean,
        temperatureCelsius: Double = 15.0,
        pressureHpa: Double = 1013.25
    ): AltitudeCorrectionBreakdown {
        val dip = if (artificialHorizon || heightOfEyeMeters <= 0.0) {
            0.0
        } else {
            val k = if (standard == AlmanacStandard.IMCCE) -1.775 else -1.76
            k * sqrt(heightOfEyeMeters)
        }

        val haDeg = sextantAltDeg + (indexErrorArcMin + dip) / 60.0

        // Standard refraction (always subtracted from Ha)
        val refraction = computeRefractionArcMin(
            apparentAltDeg = haDeg,
            standard = standard,
            temperatureCelsius = temperatureCelsius,
            pressureHpa = pressureHpa
        )

        val sdSign = if (!ephemeris.body.hasDiskLimb) {
            0.0
        } else {
            when (limb) {
                ObservedLimb.LOWER -> 1.0
                ObservedLimb.UPPER -> -1.0
                ObservedLimb.CENTER -> 0.0
            }
        }
        val sdApplied = sdSign * ephemeris.semiDiameterArcMin
        val centerHaDeg = (haDeg + sdApplied / 60.0).coerceIn(0.0, 90.0)
        val parallaxApplied = ephemeris.horizontalParallaxArcMin * cos(centerHaDeg * DEG_TO_RAD)

        val hoDeg = haDeg + (-refraction + sdApplied + parallaxApplied) / 60.0

        return AltitudeCorrectionBreakdown(
            sextantAltDeg = sextantAltDeg,
            indexErrorArcMin = indexErrorArcMin,
            dipArcMin = dip,
            apparentAltDeg = haDeg,
            refractionArcMin = -refraction,
            semiDiameterArcMin = sdApplied,
            parallaxArcMin = parallaxApplied,
            observedAltDeg = hoDeg
        )
    }

    /**
     * Converts geocentric computed altitude [hcDeg] of a body's center to its apparent optical
     * altitude in the sky (including atmospheric refraction lift and lunar/solar parallax drop)
     * so AR sky markers align accurately with the real camera image.
     */
    fun apparentSkyAltitudeDeg(
        hcDeg: Double,
        ephemeris: EphemerisData,
        standard: AlmanacStandard,
        temperatureCelsius: Double = 15.0,
        pressureHpa: Double = 1013.25
    ): Double {
        var ha = hcDeg
        repeat(2) {
            val refraction = computeRefractionArcMin(
                apparentAltDeg = ha,
                standard = standard,
                temperatureCelsius = temperatureCelsius,
                pressureHpa = pressureHpa
            )
            val parallax = ephemeris.horizontalParallaxArcMin * cos(ha.coerceIn(0.0, 90.0) * DEG_TO_RAD)
            ha = (hcDeg + (refraction - parallax) / 60.0).coerceIn(-89.5, 89.5)
        }
        return ha
    }

    /**
     * Solves the exact instrument Index Error (in arcminutes) required so that a measured raw
     * sextant altitude [measuredHsDeg] aimed at [limb] (Lower Limb, Upper Limb, or Center) of a
     * known celestial target produces an observed altitude Ho matching true almanac [trueHcDeg].
     */
    fun solveIndexErrorForKnownTarget(
        measuredHsDeg: Double,
        trueHcDeg: Double,
        limb: ObservedLimb,
        ephemeris: EphemerisData,
        standard: AlmanacStandard,
        heightOfEyeMeters: Double,
        artificialHorizon: Boolean,
        temperatureCelsius: Double = 15.0,
        pressureHpa: Double = 1013.25
    ): Double {
        val firstPass = correctAltitude(
            sextantAltDeg = measuredHsDeg,
            limb = limb,
            ephemeris = ephemeris,
            standard = standard,
            indexErrorArcMin = 0.0,
            heightOfEyeMeters = heightOfEyeMeters,
            artificialHorizon = artificialHorizon,
            temperatureCelsius = temperatureCelsius,
            pressureHpa = pressureHpa
        )
        var ieArcMin = (trueHcDeg - firstPass.observedAltDeg) * 60.0
        // Single refinement step so refraction & parallax are evaluated at the calibrated Ha
        val refined = correctAltitude(
            sextantAltDeg = measuredHsDeg,
            limb = limb,
            ephemeris = ephemeris,
            standard = standard,
            indexErrorArcMin = ieArcMin,
            heightOfEyeMeters = heightOfEyeMeters,
            artificialHorizon = artificialHorizon,
            temperatureCelsius = temperatureCelsius,
            pressureHpa = pressureHpa
        )
        ieArcMin += (trueHcDeg - refined.observedAltDeg) * 60.0
        return ieArcMin.coerceIn(-600.0, 600.0)
    }

    private fun computeRefractionArcMin(
        apparentAltDeg: Double,
        standard: AlmanacStandard,
        temperatureCelsius: Double,
        pressureHpa: Double
    ): Double {
        if (apparentAltDeg <= -1.0 || apparentAltDeg >= 89.95) return 0.0
        val h = apparentAltDeg.coerceAtLeast(0.0)
        val tempPressFactor = (pressureHpa / 1010.0) * (283.0 / (273.0 + temperatureCelsius))

        val r0 = if (standard == AlmanacStandard.IMCCE && h >= 15.0) {
            // Bureau des Longitudes / Connaissance des Temps cotangent expansion
            val cotH = 1.0 / tan(h * DEG_TO_RAD)
            0.97127 * cotH - 0.00137 * cotH * cotH * cotH
        } else {
            // USNO Nautical Almanac / Bennett (1982) formula (accurate to 0.07' down to horizon)
            1.0 / tan((h + 7.31 / (h + 4.4)) * DEG_TO_RAD)
        }
        return (r0 * tempPressFactor).coerceAtLeast(0.0)
    }

    private data class InstantCoords(
        val jd: Double,
        val ghaAriesDeg: Double,
        val ghaDeg: Double,
        val decDeg: Double,
        val shaDeg: Double?,
        val sdArcMin: Double,
        val hpArcMin: Double,
        val eotMin: Double?
    )

    private fun computeInstantCoords(body: CelestialBody, epochMs: Long): InstantCoords {
        val jd = julianDate(epochMs)
        val jde = jd + DELTA_T_SECONDS / 86_400.0
        val d = jd - 2451545.0
        val t = (jde - 2451545.0) / 36525.0

        // Mean obliquity & nutation (IAU 1980 / USNO low-precision)
        val omega = normalizeDegrees(125.04452 - 1934.136261 * t)
        val lSunMean = normalizeDegrees(280.46646 + 36000.76983 * t + 0.0003032 * t * t)
        val dPsiDeg = -0.00478 * sin(omega * DEG_TO_RAD) - 0.00036 * sin(2.0 * lSunMean * DEG_TO_RAD)
        val dEpsDeg = 0.00256 * cos(omega * DEG_TO_RAD) + 0.00016 * cos(2.0 * lSunMean * DEG_TO_RAD)
        val eps0 = 23.4392911 - 0.013004167 * t - 1.638889e-7 * t * t
        val eps = eps0 + dEpsDeg

        // Greenwich Apparent Sidereal Time = GHA Aries (AHγ)
        val gmst = normalizeDegrees(
            280.46061837 + 360.98564736629 * d + 0.000387933 * t * t - (t * t * t) / 38710000.0
        )
        val gast = normalizeDegrees(gmst + dPsiDeg * cos(eps * DEG_TO_RAD))

        return when (body.id) {
            "SUN" -> computeSun(jd, t, omega, eps, gast)
            "MOON" -> computeMoon(jd, t, eps, gast)
            "VENUS", "MARS", "JUPITER", "SATURN" -> computePlanet(body.id, jd, t, eps, gast)
            else -> computeStar(body, jd, t, gast)
        }
    }

    private fun computeSun(
        jd: Double,
        t: Double,
        omega: Double,
        eps: Double,
        gast: Double
    ): InstantCoords {
        val l0 = normalizeDegrees(280.46646 + 36000.76983 * t + 0.0003032 * t * t)
        val m = normalizeDegrees(357.52911 + 35999.05029 * t - 0.0001537 * t * t)
        val e = 0.016708634 - 0.000042037 * t - 0.0000001267 * t * t
        val mRad = m * DEG_TO_RAD

        val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(mRad) +
            (0.019993 - 0.000101 * t) * sin(2.0 * mRad) +
            0.000289 * sin(3.0 * mRad)

        val trueLong = l0 + c
        val trueAnom = m + c
        val rAu = (1.000001018 * (1.0 - e * e)) / (1.0 + e * cos(trueAnom * DEG_TO_RAD))
        val appLong = trueLong - 0.00569 - 0.00478 * sin(omega * DEG_TO_RAD)

        val lambdaRad = appLong * DEG_TO_RAD
        val epsRad = eps * DEG_TO_RAD

        val raDeg = normalizeDegrees(atan2(cos(epsRad) * sin(lambdaRad), cos(lambdaRad)) * RAD_TO_DEG)
        val decDeg = asin((sin(epsRad) * sin(lambdaRad)).coerceIn(-1.0, 1.0)) * RAD_TO_DEG
        val ghaDeg = normalizeDegrees(gast - raDeg)

        val sdArcMin = 15.993 / rAu
        val hpArcMin = 0.1466 / rAu

        // Equation of Time in minutes (Apparent Solar Time - Mean Solar Time)
        val eotDeg = normalizeSignedDelta(l0 - 0.0057183 - raDeg)
        val eotMin = eotDeg * 4.0

        return InstantCoords(
            jd = jd,
            ghaAriesDeg = gast,
            ghaDeg = ghaDeg,
            decDeg = decDeg,
            shaDeg = null,
            sdArcMin = sdArcMin,
            hpArcMin = hpArcMin,
            eotMin = eotMin
        )
    }

    private fun computeMoon(
        jd: Double,
        t: Double,
        eps: Double,
        gast: Double
    ): InstantCoords {
        // Meeus / Bureau des Longitudes ELP-2000 periodic lunar model
        val lp = normalizeDegrees(218.3164477 + 481267.88123421 * t - 0.0015786 * t * t)
        val d = normalizeDegrees(297.8501921 + 445267.1114034 * t - 0.0018819 * t * t)
        val m = normalizeDegrees(357.5291092 + 35999.0502909 * t - 0.0001536 * t * t)
        val mp = normalizeDegrees(134.9633964 + 477198.8675055 * t + 0.0087414 * t * t)
        val f = normalizeDegrees(93.2720950 + 483202.0175233 * t - 0.0036539 * t * t)

        val dR = d * DEG_TO_RAD
        val mR = m * DEG_TO_RAD
        val mpR = mp * DEG_TO_RAD
        val fR = f * DEG_TO_RAD

        val eCorr = 1.0 - 0.002516 * t - 0.0000074 * t * t

        val sumL = 6.288774 * sin(mpR) +
            1.274027 * sin(2 * dR - mpR) +
            0.658314 * sin(2 * dR) +
            0.213618 * sin(2 * mpR) -
            0.185116 * eCorr * sin(mR) -
            0.114332 * sin(2 * fR) +
            0.058793 * sin(2 * dR - 2 * mpR) +
            0.057066 * eCorr * sin(2 * dR - mR - mpR) +
            0.053322 * sin(2 * dR + mpR) +
            0.045758 * eCorr * sin(2 * dR - mR) -
            0.040923 * eCorr * sin(mR - mpR) -
            0.034720 * sin(dR) -
            0.030383 * eCorr * sin(mR + mpR) +
            0.015327 * sin(2 * dR - 2 * fR) -
            0.012528 * sin(mpR + 2 * fR) +
            0.010980 * sin(mpR - 2 * fR)

        val sumB = 5.128122 * sin(fR) +
            0.280602 * sin(mpR + fR) +
            0.277693 * sin(mpR - fR) +
            0.173237 * sin(2 * dR - fR) +
            0.055413 * sin(2 * dR - mpR + fR) +
            0.046271 * sin(2 * dR - mpR - fR) +
            0.032573 * sin(2 * dR + fR) +
            0.017198 * sin(2 * mpR + fR) +
            0.009266 * sin(2 * dR + mpR - fR) +
            0.008822 * sin(2 * mpR - fR)

        val sumR = -20905.355 * cos(mpR) -
            3699.111 * cos(2 * dR - mpR) -
            2955.968 * cos(2 * dR) -
            569.925 * cos(2 * mpR) +
            48.888 * eCorr * cos(mR) -
            3.149 * cos(2 * fR) +
            246.158 * cos(2 * dR - 2 * mpR) -
            152.138 * eCorr * cos(2 * dR - mR - mpR) -
            170.733 * cos(2 * dR + mpR) -
            204.586 * eCorr * cos(2 * dR - mR)

        val lambdaRad = normalizeDegrees(lp + sumL) * DEG_TO_RAD
        val betaRad = sumB * DEG_TO_RAD
        val epsRad = eps * DEG_TO_RAD

        val raDeg = normalizeDegrees(
            atan2(
                sin(lambdaRad) * cos(epsRad) - tan(betaRad) * sin(epsRad),
                cos(lambdaRad)
            ) * RAD_TO_DEG
        )
        val decDeg = asin(
            (sin(betaRad) * cos(epsRad) + cos(betaRad) * sin(epsRad) * sin(lambdaRad)).coerceIn(-1.0, 1.0)
        ) * RAD_TO_DEG

        val distKm = 385000.56 + sumR
        val hpArcMin = asin((6378.14 / distKm).coerceIn(0.0, 0.99)) * RAD_TO_DEG * 60.0
        val sdArcMin = 0.27249 * hpArcMin
        val ghaDeg = normalizeDegrees(gast - raDeg)

        return InstantCoords(
            jd = jd,
            ghaAriesDeg = gast,
            ghaDeg = ghaDeg,
            decDeg = decDeg,
            shaDeg = null,
            sdArcMin = sdArcMin,
            hpArcMin = hpArcMin,
            eotMin = null
        )
    }

    private data class OrbitalElements(
        val a: Double, val aDot: Double,
        val e: Double, val eDot: Double,
        val i: Double, val iDot: Double,
        val l: Double, val lDot: Double,
        val wBar: Double, val wBarDot: Double,
        val node: Double, val nodeDot: Double
    )

    private fun computePlanet(
        id: String,
        jd: Double,
        t: Double,
        eps: Double,
        gast: Double
    ): InstantCoords {
        // JPL / Standish J2000.0 Keplerian Elements (valid 1800-2050)
        val earth = OrbitalElements(
            1.00000261, 0.00000562,
            0.01671123, -0.00004392,
            -0.00001531, -0.01294668,
            100.46457166, 35999.37244981,
            102.93768193, 0.32327364,
            0.0, 0.0
        )
        val target = when (id) {
            "VENUS" -> OrbitalElements(
                0.72333566, 0.00000390,
                0.00677672, -0.00004107,
                3.39467605, -0.00078890,
                181.97909950, 58517.81538729,
                131.60246718, 0.00268329,
                76.67984255, -0.27769418
            )
            "MARS" -> OrbitalElements(
                1.52371034, 0.00001847,
                0.09339410, 0.00007882,
                1.84969142, -0.00813131,
                -4.55343205, 19140.30268499,
                -23.94362959, 0.44441088,
                49.55953891, -0.29257343
            )
            "JUPITER" -> OrbitalElements(
                5.20288700, -0.00011607,
                0.04838624, -0.00013253,
                1.30439695, -0.00183714,
                34.39644051, 3034.74612775,
                14.72847983, 0.21252668,
                100.47390909, 0.20469106
            )
            else -> OrbitalElements( // SATURN
                9.53667594, -0.00125060,
                0.05386179, -0.00050991,
                2.48599187, 0.00193609,
                49.95424423, 1222.49362201,
                92.59887831, -0.41897216,
                113.66242448, -0.28867794
            )
        }

        val (xe, ye, ze) = heliocentricEclipticXYZ(earth, t)
        val (xp, yp, zp) = heliocentricEclipticXYZ(target, t)

        val dx = xp - xe
        val dy = yp - ye
        val dz = zp - ze
        val distAu = sqrt(dx * dx + dy * dy + dz * dz)

        val epsRad = eps * DEG_TO_RAD
        val xEq = dx
        val yEq = dy * cos(epsRad) - dz * sin(epsRad)
        val zEq = dy * sin(epsRad) + dz * cos(epsRad)

        val raDeg = normalizeDegrees(atan2(yEq, xEq) * RAD_TO_DEG)
        val decDeg = asin((zEq / distAu).coerceIn(-1.0, 1.0)) * RAD_TO_DEG
        val ghaDeg = normalizeDegrees(gast - raDeg)
        val hpArcMin = 0.1466 / distAu

        return InstantCoords(
            jd = jd,
            ghaAriesDeg = gast,
            ghaDeg = ghaDeg,
            decDeg = decDeg,
            shaDeg = null,
            sdArcMin = 0.0,
            hpArcMin = hpArcMin,
            eotMin = null
        )
    }

    private fun heliocentricEclipticXYZ(el: OrbitalElements, t: Double): Triple<Double, Double, Double> {
        val a = el.a + el.aDot * t
        val e = el.e + el.eDot * t
        val inc = (el.i + el.iDot * t) * DEG_TO_RAD
        val l = el.l + el.lDot * t
        val wBar = el.wBar + el.wBarDot * t
        val node = (el.node + el.nodeDot * t) * DEG_TO_RAD
        val omega = (wBar - (el.node + el.nodeDot * t)) * DEG_TO_RAD
        val mDeg = normalizeDegrees(l - wBar)
        val mRad = mDeg * DEG_TO_RAD

        // Solve Kepler's equation E - e*sin(E) = M via Newton-Raphson
        var eccAnom = mRad + e * sin(mRad)
        repeat(6) {
            val delta = (eccAnom - e * sin(eccAnom) - mRad) / (1.0 - e * cos(eccAnom))
            eccAnom -= delta
        }

        val xv = a * (cos(eccAnom) - e)
        val yv = a * sqrt(1.0 - e * e) * sin(eccAnom)

        val cosN = cos(node)
        val sinN = sin(node)
        val cosW = cos(omega)
        val sinW = sin(omega)
        val cosI = cos(inc)
        val sinI = sin(inc)

        val x = (cosW * cosN - sinW * sinN * cosI) * xv + (-sinW * cosN - cosW * sinN * cosI) * yv
        val y = (cosW * sinN + sinW * cosN * cosI) * xv + (-sinW * sinN + cosW * cosN * cosI) * yv
        val z = (sinW * sinI) * xv + (cosW * sinI) * yv
        return Triple(x, y, z)
    }

    private fun computeStar(
        body: CelestialBody,
        jd: Double,
        t: Double,
        gast: Double
    ): InstantCoords {
        // Rigorous IAU precession from J2000.0 to epoch T (important especially for Polaris!)
        val ra0 = body.j2000RaDeg * DEG_TO_RAD
        val dec0 = body.j2000DecDeg * DEG_TO_RAD

        val zeta = ((2306.2181 * t + 0.30188 * t * t + 0.017998 * t * t * t) / 3600.0) * DEG_TO_RAD
        val z = ((2306.2181 * t + 1.09468 * t * t + 0.018203 * t * t * t) / 3600.0) * DEG_TO_RAD
        val theta = ((2004.3109 * t - 0.42665 * t * t - 0.041833 * t * t * t) / 3600.0) * DEG_TO_RAD

        val a = cos(dec0) * sin(ra0 + zeta)
        val b = cos(theta) * cos(dec0) * cos(ra0 + zeta) - sin(theta) * sin(dec0)
        val c = sin(theta) * cos(dec0) * cos(ra0 + zeta) + cos(theta) * sin(dec0)

        val raDeg = normalizeDegrees((atan2(a, b) + z) * RAD_TO_DEG)
        val decDeg = asin(c.coerceIn(-1.0, 1.0)) * RAD_TO_DEG

        val shaDeg = normalizeDegrees(360.0 - raDeg)
        val ghaDeg = normalizeDegrees(gast + shaDeg)

        return InstantCoords(
            jd = jd,
            ghaAriesDeg = gast,
            ghaDeg = ghaDeg,
            decDeg = decDeg,
            shaDeg = shaDeg,
            sdArcMin = 0.0,
            hpArcMin = 0.0,
            eotMin = null
        )
    }

    private fun normalizeSignedDelta(delta: Double): Double {
        var d = delta % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    /** Formats degrees as Nautical Almanac DD° MM.m' */
    fun formatDegMin(valueDeg: Double, showSign: Boolean = false): String {
        val sign = if (valueDeg < 0) "-" else if (showSign) "+" else ""
        val absVal = abs(valueDeg)
        var d = floor(absVal).toInt()
        var m = (absVal - d) * 60.0
        if (m >= 59.95) {
            d += 1
            m = 0.0
        }
        return String.format("%s%02d° %04.1f'", sign, d, m)
    }

    fun formatLat(latDeg: Double): String {
        val hemi = if (latDeg >= 0) "N" else "S"
        return "${formatDegMin(abs(latDeg))} $hemi"
    }

    fun formatLon(lonDeg: Double): String {
        val hemi = if (lonDeg >= 0) "E" else "W"
        val absVal = abs(lonDeg)
        var d = floor(absVal).toInt()
        var m = (absVal - d) * 60.0
        if (m >= 59.95) {
            d += 1
            m = 0.0
        }
        return String.format("%03d° %04.1f' %s", d, m, hemi)
    }

    fun formatDec(decDeg: Double): String {
        val hemi = if (decDeg >= 0) "N" else "S"
        return "${formatDegMin(abs(decDeg))} $hemi"
    }
}
