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

    private fun hmsToDeg(hours: Int, minutes: Int, seconds: Double): Double =
        (hours + minutes / 60.0 + seconds / 3600.0) * 15.0

    private fun dmsToDeg(sign: Int, degrees: Int, arcMin: Int, arcSec: Double): Double =
        sign * (degrees + arcMin / 60.0 + arcSec / 3600.0)

    /**
     * Complete official USNO / HMNAO / IMCCE Nautical Almanac catalog (64 bodies):
     * - Sun & Moon (with limb semi-diameter & parallax)
     * - 4 Navigational Planets (Venus, Mars, Jupiter, Saturn)
     * - Polaris (special latitude pole star)
     * - All 57 Official Selected Navigational Stars (#1 Alpheratz through #57 Markab)
     *   with ICRS/Hipparcos J2000.0 coordinates and annual proper motion.
     */
    val catalog: List<CelestialBody> = listOf(
        // 6 Solar System Navigational Bodies
        CelestialBody("SUN", "Sun", "Soleil", BodyCategory.SOLAR_SYSTEM, hasDiskLimb = true, magnitude = -26.7),
        CelestialBody("MOON", "Moon", "Lune", BodyCategory.SOLAR_SYSTEM, hasDiskLimb = true, magnitude = -12.6),
        CelestialBody("VENUS", "Venus", "Vénus", BodyCategory.SOLAR_SYSTEM, magnitude = -4.2),
        CelestialBody("MARS", "Mars", "Mars", BodyCategory.SOLAR_SYSTEM, magnitude = -1.2),
        CelestialBody("JUPITER", "Jupiter", "Jupiter", BodyCategory.SOLAR_SYSTEM, magnitude = -2.5),
        CelestialBody("SATURN", "Saturn", "Saturne", BodyCategory.SOLAR_SYSTEM, magnitude = 0.5),

        // Polaris (tabulated separately in the Nautical Almanac for direct latitude & azimuth)
        CelestialBody("POLARIS", "Polaris", "Étoile Polaire", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.98, j2000RaDeg = hmsToDeg(2, 31, 49.1), j2000DecDeg = dmsToDeg(+1, 89, 15, 50.8), bayerName = "α UMi", pmRaArcSecPerYr = 0.044, pmDecArcSecPerYr = -0.015),

        // Official 57 Selected Navigational Stars (#1 Alpheratz .. #57 Markab, ordered by SHA)
        CelestialBody("ALPHERATZ", "Alpheratz", "Alpheratz", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.06, j2000RaDeg = hmsToDeg(0, 8, 23.3), j2000DecDeg = dmsToDeg(+1, 29, 5, 25.5), almanacNumber = 1, bayerName = "α And", pmRaArcSecPerYr = 0.137, pmDecArcSecPerYr = -0.163),
        CelestialBody("ANKAA", "Ankaa", "Ankaa", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.39, j2000RaDeg = hmsToDeg(0, 26, 17.1), j2000DecDeg = dmsToDeg(-1, 42, 18, 21.6), almanacNumber = 2, bayerName = "α Phe", pmRaArcSecPerYr = 0.233, pmDecArcSecPerYr = -0.356),
        CelestialBody("SCHEDAR", "Schedar", "Schédar", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.23, j2000RaDeg = hmsToDeg(0, 40, 30.4), j2000DecDeg = dmsToDeg(+1, 56, 32, 14.4), almanacNumber = 3, bayerName = "α Cas", pmRaArcSecPerYr = 0.050, pmDecArcSecPerYr = -0.032),
        CelestialBody("DIPHDA", "Diphda", "Diphda", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.04, j2000RaDeg = hmsToDeg(0, 43, 35.4), j2000DecDeg = dmsToDeg(-1, 17, 59, 11.8), almanacNumber = 4, bayerName = "β Cet", pmRaArcSecPerYr = 0.233, pmDecArcSecPerYr = 0.032),
        CelestialBody("ACHERNAR", "Achernar", "Achernar", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.46, j2000RaDeg = hmsToDeg(1, 37, 42.8), j2000DecDeg = dmsToDeg(-1, 57, 14, 12.3), almanacNumber = 5, bayerName = "α Eri", pmRaArcSecPerYr = 0.088, pmDecArcSecPerYr = -0.040),
        CelestialBody("HAMAL", "Hamal", "Hamal", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.00, j2000RaDeg = hmsToDeg(2, 7, 10.4), j2000DecDeg = dmsToDeg(+1, 23, 27, 44.7), almanacNumber = 6, bayerName = "α Ari", pmRaArcSecPerYr = 0.191, pmDecArcSecPerYr = -0.146),
        CelestialBody("ACAMAR", "Acamar", "Acamar", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.91, j2000RaDeg = hmsToDeg(2, 58, 15.7), j2000DecDeg = dmsToDeg(-1, 40, 18, 16.9), almanacNumber = 7, bayerName = "θ¹ Eri", pmRaArcSecPerYr = -0.051, pmDecArcSecPerYr = 0.025),
        CelestialBody("MENKAR", "Menkar", "Menkar", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.53, j2000RaDeg = hmsToDeg(3, 2, 16.8), j2000DecDeg = dmsToDeg(+1, 4, 5, 23.1), almanacNumber = 8, bayerName = "α Cet", pmRaArcSecPerYr = -0.012, pmDecArcSecPerYr = -0.079),
        CelestialBody("MIRFAK", "Mirfak", "Mirfak", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.79, j2000RaDeg = hmsToDeg(3, 24, 19.4), j2000DecDeg = dmsToDeg(+1, 49, 51, 40.2), almanacNumber = 9, bayerName = "α Per", pmRaArcSecPerYr = 0.024, pmDecArcSecPerYr = -0.026),
        CelestialBody("ALDEBARAN", "Aldebaran", "Aldébaran", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.85, j2000RaDeg = hmsToDeg(4, 35, 55.2), j2000DecDeg = dmsToDeg(+1, 16, 30, 33.5), almanacNumber = 10, bayerName = "α Tau", pmRaArcSecPerYr = 0.063, pmDecArcSecPerYr = -0.190),
        CelestialBody("RIGEL", "Rigel", "Rigel", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.13, j2000RaDeg = hmsToDeg(5, 14, 32.3), j2000DecDeg = dmsToDeg(-1, 8, 12, 5.9), almanacNumber = 11, bayerName = "β Ori", pmRaArcSecPerYr = 0.002, pmDecArcSecPerYr = -0.001),
        CelestialBody("CAPELLA", "Capella", "Capella", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.08, j2000RaDeg = hmsToDeg(5, 16, 41.4), j2000DecDeg = dmsToDeg(+1, 45, 59, 52.8), almanacNumber = 12, bayerName = "α Aur", pmRaArcSecPerYr = 0.076, pmDecArcSecPerYr = -0.427),
        CelestialBody("BELLATRIX", "Bellatrix", "Bellatrix", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.64, j2000RaDeg = hmsToDeg(5, 25, 7.9), j2000DecDeg = dmsToDeg(+1, 6, 20, 58.9), almanacNumber = 13, bayerName = "γ Ori", pmRaArcSecPerYr = -0.009, pmDecArcSecPerYr = -0.013),
        CelestialBody("ELNATH", "Elnath", "Elnath", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.65, j2000RaDeg = hmsToDeg(5, 26, 17.5), j2000DecDeg = dmsToDeg(+1, 28, 36, 26.8), almanacNumber = 14, bayerName = "β Tau", pmRaArcSecPerYr = 0.023, pmDecArcSecPerYr = -0.174),
        CelestialBody("ALNILAM", "Alnilam", "Alnilam", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.70, j2000RaDeg = hmsToDeg(5, 36, 12.8), j2000DecDeg = dmsToDeg(-1, 1, 12, 6.9), almanacNumber = 15, bayerName = "ε Ori", pmRaArcSecPerYr = 0.001, pmDecArcSecPerYr = -0.001),
        CelestialBody("BETELGEUSE", "Betelgeuse", "Bételgeuse", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.42, j2000RaDeg = hmsToDeg(5, 55, 10.3), j2000DecDeg = dmsToDeg(+1, 7, 24, 25.4), almanacNumber = 16, bayerName = "α Ori", pmRaArcSecPerYr = 0.027, pmDecArcSecPerYr = 0.011),
        CelestialBody("CANOPUS", "Canopus", "Canopus", BodyCategory.NAVIGATIONAL_STAR, magnitude = -0.74, j2000RaDeg = hmsToDeg(6, 23, 57.1), j2000DecDeg = dmsToDeg(-1, 52, 41, 44.4), almanacNumber = 17, bayerName = "α Car", pmRaArcSecPerYr = 0.020, pmDecArcSecPerYr = 0.024),
        CelestialBody("SIRIUS", "Sirius", "Sirius", BodyCategory.NAVIGATIONAL_STAR, magnitude = -1.46, j2000RaDeg = hmsToDeg(6, 45, 8.9), j2000DecDeg = dmsToDeg(-1, 16, 42, 58.0), almanacNumber = 18, bayerName = "α CMa", pmRaArcSecPerYr = -0.546, pmDecArcSecPerYr = -1.223),
        CelestialBody("ADHARA", "Adhara", "Adhara", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.50, j2000RaDeg = hmsToDeg(6, 58, 37.5), j2000DecDeg = dmsToDeg(-1, 28, 58, 19.5), almanacNumber = 19, bayerName = "ε CMa", pmRaArcSecPerYr = 0.003, pmDecArcSecPerYr = 0.002),
        CelestialBody("PROCYON", "Procyon", "Procyon", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.34, j2000RaDeg = hmsToDeg(7, 39, 18.1), j2000DecDeg = dmsToDeg(+1, 5, 13, 30.0), almanacNumber = 20, bayerName = "α CMi", pmRaArcSecPerYr = -0.717, pmDecArcSecPerYr = -1.035),
        CelestialBody("POLLUX", "Pollux", "Pollux", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.14, j2000RaDeg = hmsToDeg(7, 45, 18.9), j2000DecDeg = dmsToDeg(+1, 28, 1, 34.3), almanacNumber = 21, bayerName = "β Gem", pmRaArcSecPerYr = -0.626, pmDecArcSecPerYr = -0.046),
        CelestialBody("AVIOR", "Avior", "Avior", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.86, j2000RaDeg = hmsToDeg(8, 22, 30.8), j2000DecDeg = dmsToDeg(-1, 59, 30, 34.1), almanacNumber = 22, bayerName = "ε Car", pmRaArcSecPerYr = -0.025, pmDecArcSecPerYr = 0.022),
        CelestialBody("SUHAIL", "Suhail", "Suhail", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.21, j2000RaDeg = hmsToDeg(9, 7, 59.8), j2000DecDeg = dmsToDeg(-1, 43, 25, 57.3), almanacNumber = 23, bayerName = "λ Vel", pmRaArcSecPerYr = -0.024, pmDecArcSecPerYr = 0.014),
        CelestialBody("MIAPLACIDUS", "Miaplacidus", "Miaplacidus", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.68, j2000RaDeg = hmsToDeg(9, 13, 12.0), j2000DecDeg = dmsToDeg(-1, 69, 43, 1.9), almanacNumber = 24, bayerName = "β Car", pmRaArcSecPerYr = -0.156, pmDecArcSecPerYr = 0.109),
        CelestialBody("ALPHARD", "Alphard", "Alphard", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.98, j2000RaDeg = hmsToDeg(9, 27, 35.2), j2000DecDeg = dmsToDeg(-1, 8, 39, 31.0), almanacNumber = 25, bayerName = "α Hya", pmRaArcSecPerYr = -0.014, pmDecArcSecPerYr = 0.034),
        CelestialBody("REGULUS", "Regulus", "Régulus", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.35, j2000RaDeg = hmsToDeg(10, 8, 22.3), j2000DecDeg = dmsToDeg(+1, 11, 58, 1.9), almanacNumber = 26, bayerName = "α Leo", pmRaArcSecPerYr = -0.249, pmDecArcSecPerYr = 0.005),
        CelestialBody("DUBHE", "Dubhe", "Dubhé", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.79, j2000RaDeg = hmsToDeg(11, 3, 43.7), j2000DecDeg = dmsToDeg(+1, 61, 45, 3.2), almanacNumber = 27, bayerName = "α UMa", pmRaArcSecPerYr = -0.136, pmDecArcSecPerYr = -0.035),
        CelestialBody("DENEBOLA", "Denebola", "Dénébola", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.14, j2000RaDeg = hmsToDeg(11, 49, 3.6), j2000DecDeg = dmsToDeg(+1, 14, 34, 19.4), almanacNumber = 28, bayerName = "β Leo", pmRaArcSecPerYr = -0.499, pmDecArcSecPerYr = -0.114),
        CelestialBody("GIENAH", "Gienah", "Gienah", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.59, j2000RaDeg = hmsToDeg(12, 15, 48.4), j2000DecDeg = dmsToDeg(-1, 17, 32, 30.9), almanacNumber = 29, bayerName = "γ Crv", pmRaArcSecPerYr = -0.160, pmDecArcSecPerYr = 0.022),
        CelestialBody("ACRUX", "Acrux", "Acrux", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.77, j2000RaDeg = hmsToDeg(12, 26, 35.9), j2000DecDeg = dmsToDeg(-1, 63, 5, 56.7), almanacNumber = 30, bayerName = "α Cru", pmRaArcSecPerYr = -0.035, pmDecArcSecPerYr = -0.015),
        CelestialBody("GACRUX", "Gacrux", "Gacrux", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.63, j2000RaDeg = hmsToDeg(12, 31, 9.9), j2000DecDeg = dmsToDeg(-1, 57, 6, 47.6), almanacNumber = 31, bayerName = "γ Cru", pmRaArcSecPerYr = 0.028, pmDecArcSecPerYr = -0.265),
        CelestialBody("ALIOTH", "Alioth", "Alioth", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.77, j2000RaDeg = hmsToDeg(12, 54, 1.7), j2000DecDeg = dmsToDeg(+1, 55, 57, 35.4), almanacNumber = 32, bayerName = "ε UMa", pmRaArcSecPerYr = 0.112, pmDecArcSecPerYr = -0.009),
        CelestialBody("SPICA", "Spica", "L'Épi (Spica)", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.97, j2000RaDeg = hmsToDeg(13, 25, 11.6), j2000DecDeg = dmsToDeg(-1, 11, 9, 40.8), almanacNumber = 33, bayerName = "α Vir", pmRaArcSecPerYr = -0.043, pmDecArcSecPerYr = -0.032),
        CelestialBody("ALKAID", "Alkaid", "Alkaïd", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.86, j2000RaDeg = hmsToDeg(13, 47, 32.4), j2000DecDeg = dmsToDeg(+1, 49, 18, 47.8), almanacNumber = 34, bayerName = "η UMa", pmRaArcSecPerYr = -0.121, pmDecArcSecPerYr = -0.016),
        CelestialBody("HADAR", "Hadar", "Hadar", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.61, j2000RaDeg = hmsToDeg(14, 3, 49.4), j2000DecDeg = dmsToDeg(-1, 60, 22, 22.9), almanacNumber = 35, bayerName = "β Cen", pmRaArcSecPerYr = -0.034, pmDecArcSecPerYr = -0.025),
        CelestialBody("MENKENT", "Menkent", "Menkent", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.06, j2000RaDeg = hmsToDeg(14, 6, 41.0), j2000DecDeg = dmsToDeg(-1, 36, 22, 11.8), almanacNumber = 36, bayerName = "θ Cen", pmRaArcSecPerYr = -0.520, pmDecArcSecPerYr = -0.518),
        CelestialBody("ARCTURUS", "Arcturus", "Arcturus", BodyCategory.NAVIGATIONAL_STAR, magnitude = -0.05, j2000RaDeg = hmsToDeg(14, 15, 39.7), j2000DecDeg = dmsToDeg(+1, 19, 10, 56.7), almanacNumber = 37, bayerName = "α Boo", pmRaArcSecPerYr = -1.093, pmDecArcSecPerYr = -1.999),
        CelestialBody("RIGIL_KENTAURUS", "Rigil Kentaurus", "Rigil Kentaurus", BodyCategory.NAVIGATIONAL_STAR, magnitude = -0.27, j2000RaDeg = hmsToDeg(14, 39, 36.5), j2000DecDeg = dmsToDeg(-1, 60, 50, 2.3), almanacNumber = 38, bayerName = "α Cen", pmRaArcSecPerYr = -3.679, pmDecArcSecPerYr = 0.474),
        CelestialBody("ZUBENELGENUBI", "Zubenelgenubi", "Zubenelgenubi", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.75, j2000RaDeg = hmsToDeg(14, 50, 52.7), j2000DecDeg = dmsToDeg(-1, 16, 2, 30.4), almanacNumber = 39, bayerName = "α² Lib", pmRaArcSecPerYr = -0.106, pmDecArcSecPerYr = -0.069),
        CelestialBody("KOCHAB", "Kochab", "Kochab", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.08, j2000RaDeg = hmsToDeg(14, 50, 42.3), j2000DecDeg = dmsToDeg(+1, 74, 9, 19.8), almanacNumber = 40, bayerName = "β UMi", pmRaArcSecPerYr = -0.032, pmDecArcSecPerYr = 0.012),
        CelestialBody("ALPHECCA", "Alphecca", "Alphecca", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.23, j2000RaDeg = hmsToDeg(15, 34, 41.3), j2000DecDeg = dmsToDeg(+1, 26, 42, 52.9), almanacNumber = 41, bayerName = "α CrB", pmRaArcSecPerYr = 0.121, pmDecArcSecPerYr = -0.090),
        CelestialBody("ANTARES", "Antares", "Antarès", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.96, j2000RaDeg = hmsToDeg(16, 29, 24.5), j2000DecDeg = dmsToDeg(-1, 26, 25, 55.2), almanacNumber = 42, bayerName = "α Sco", pmRaArcSecPerYr = -0.012, pmDecArcSecPerYr = -0.023),
        CelestialBody("ATRIA", "Atria", "Atria", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.92, j2000RaDeg = hmsToDeg(16, 48, 39.9), j2000DecDeg = dmsToDeg(-1, 69, 1, 39.8), almanacNumber = 43, bayerName = "α TrA", pmRaArcSecPerYr = 0.018, pmDecArcSecPerYr = -0.031),
        CelestialBody("SABIK", "Sabik", "Sabik", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.43, j2000RaDeg = hmsToDeg(17, 10, 22.7), j2000DecDeg = dmsToDeg(-1, 15, 43, 29.7), almanacNumber = 44, bayerName = "η Oph", pmRaArcSecPerYr = 0.040, pmDecArcSecPerYr = 0.099),
        CelestialBody("SHAULA", "Shaula", "Shaula", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.63, j2000RaDeg = hmsToDeg(17, 33, 36.5), j2000DecDeg = dmsToDeg(-1, 37, 6, 13.8), almanacNumber = 45, bayerName = "λ Sco", pmRaArcSecPerYr = -0.009, pmDecArcSecPerYr = -0.031),
        CelestialBody("RASALHAGUE", "Rasalhague", "Rasalhague", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.07, j2000RaDeg = hmsToDeg(17, 34, 56.1), j2000DecDeg = dmsToDeg(+1, 12, 33, 36.1), almanacNumber = 46, bayerName = "α Oph", pmRaArcSecPerYr = 0.109, pmDecArcSecPerYr = -0.222),
        CelestialBody("ELTANIN", "Eltanin", "Eltanin", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.23, j2000RaDeg = hmsToDeg(17, 56, 36.4), j2000DecDeg = dmsToDeg(+1, 51, 29, 20.0), almanacNumber = 47, bayerName = "γ Dra", pmRaArcSecPerYr = -0.009, pmDecArcSecPerYr = -0.023),
        CelestialBody("KAUS_AUSTRALIS", "Kaus Australis", "Kaus Australis", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.85, j2000RaDeg = hmsToDeg(18, 24, 10.3), j2000DecDeg = dmsToDeg(-1, 34, 23, 4.6), almanacNumber = 48, bayerName = "ε Sgr", pmRaArcSecPerYr = -0.039, pmDecArcSecPerYr = -0.124),
        CelestialBody("VEGA", "Vega", "Véga", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.03, j2000RaDeg = hmsToDeg(18, 36, 56.3), j2000DecDeg = dmsToDeg(+1, 38, 47, 1.3), almanacNumber = 49, bayerName = "α Lyr", pmRaArcSecPerYr = 0.201, pmDecArcSecPerYr = 0.286),
        CelestialBody("NUNKI", "Nunki", "Nunki", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.02, j2000RaDeg = hmsToDeg(18, 55, 15.9), j2000DecDeg = dmsToDeg(-1, 26, 17, 48.2), almanacNumber = 50, bayerName = "σ Sgr", pmRaArcSecPerYr = 0.015, pmDecArcSecPerYr = -0.053),
        CelestialBody("ALTAIR", "Altair", "Altaïr", BodyCategory.NAVIGATIONAL_STAR, magnitude = 0.77, j2000RaDeg = hmsToDeg(19, 50, 47.0), j2000DecDeg = dmsToDeg(+1, 8, 52, 6.0), almanacNumber = 51, bayerName = "α Aql", pmRaArcSecPerYr = 0.536, pmDecArcSecPerYr = 0.385),
        CelestialBody("PEACOCK", "Peacock", "Peacock", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.94, j2000RaDeg = hmsToDeg(20, 25, 38.9), j2000DecDeg = dmsToDeg(-1, 56, 44, 6.3), almanacNumber = 52, bayerName = "α Pav", pmRaArcSecPerYr = 0.008, pmDecArcSecPerYr = -0.086),
        CelestialBody("DENEB", "Deneb", "Deneb", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.25, j2000RaDeg = hmsToDeg(20, 41, 25.9), j2000DecDeg = dmsToDeg(+1, 45, 16, 49.2), almanacNumber = 53, bayerName = "α Cyg", pmRaArcSecPerYr = 0.002, pmDecArcSecPerYr = 0.002),
        CelestialBody("ENIF", "Enif", "Enif", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.39, j2000RaDeg = hmsToDeg(21, 44, 11.2), j2000DecDeg = dmsToDeg(+1, 9, 52, 30.0), almanacNumber = 54, bayerName = "ε Peg", pmRaArcSecPerYr = 0.027, pmDecArcSecPerYr = 0.000),
        CelestialBody("AL_NAIR", "Al Na'ir", "Al Naïr", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.74, j2000RaDeg = hmsToDeg(22, 8, 14.0), j2000DecDeg = dmsToDeg(-1, 46, 57, 39.5), almanacNumber = 55, bayerName = "α Gru", pmRaArcSecPerYr = 0.127, pmDecArcSecPerYr = -0.148),
        CelestialBody("FOMALHAUT", "Fomalhaut", "Fomalhaut", BodyCategory.NAVIGATIONAL_STAR, magnitude = 1.16, j2000RaDeg = hmsToDeg(22, 57, 39.0), j2000DecDeg = dmsToDeg(-1, 29, 37, 20.1), almanacNumber = 56, bayerName = "α PsA", pmRaArcSecPerYr = 0.329, pmDecArcSecPerYr = -0.165),
        CelestialBody("MARKAB", "Markab", "Markab", BodyCategory.NAVIGATIONAL_STAR, magnitude = 2.49, j2000RaDeg = hmsToDeg(23, 4, 45.7), j2000DecDeg = dmsToDeg(+1, 15, 12, 19.0), almanacNumber = 57, bayerName = "α Peg", pmRaArcSecPerYr = 0.060, pmDecArcSecPerYr = -0.043)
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
        // Apply annual proper motion from J2000.0 to epoch T (important for Rigil Kentaurus, Arcturus, Sirius, Procyon)
        val yearsFromJ2000 = t * 100.0
        val cosDec0 = cos(body.j2000DecDeg * DEG_TO_RAD).coerceAtLeast(0.01)
        val raWithPmDeg = body.j2000RaDeg + (body.pmRaArcSecPerYr * yearsFromJ2000) / (3600.0 * cosDec0)
        val decWithPmDeg = (body.j2000DecDeg + (body.pmDecArcSecPerYr * yearsFromJ2000) / 3600.0)
            .coerceIn(-89.99, 89.99)

        // Rigorous IAU precession from J2000.0 to epoch T (important especially for Polaris!)
        val ra0 = raWithPmDeg * DEG_TO_RAD
        val dec0 = decWithPmDeg * DEG_TO_RAD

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
