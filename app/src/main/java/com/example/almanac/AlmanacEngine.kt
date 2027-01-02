package com.example.almanac

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Our built-in pocket star book ("Nautical Almanac").
 * It knows where the Sun, Moon, 4 bright planets, Polaris, and 57 navigation stars are
 * at any date and time — all calculated right on your phone without internet!
 */
object AlmanacEngine {

    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI
    private const val DELTA_T_SECONDS = 69.2 // Tiny clock wobble offset between Earth spin and atomic clocks.

    // Turns hours, minutes, seconds of sky time into plain degrees (1 hour = 15 degrees).
    private fun hmsToDeg(hours: Int, minutes: Int, seconds: Double): Double =
        (hours + minutes / 60.0 + seconds / 3600.0) * 15.0

    // Turns degrees, arcminutes, and arcseconds into one decimal number of degrees.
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

    // Looks up a star or planet by its short ID name (like "JUPITER").
    fun bodyById(id: String): CelestialBody =
        catalog.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: catalog.first()

    // Converts normal phone clock time into "Julian Date", the continuous day counter astronomers use.
    fun julianDate(epochMs: Long): Double = epochMs / 86_400_000.0 + 2440587.5

    // Wraps any angle cleanly into a circle from 0° up to (but not including) 360°.
    fun normalizeDegrees(deg: Double): Double {
        var r = deg % 360.0
        if (r < 0.0) r += 360.0
        return r
    }

    /**
     * Figures out a sky object's exact Almanac numbers (GHA, Dec, size, hourly change) at a given UTC time.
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
     * Air gets thinner higher up a mountain or hill! This lowers sea-level air pressure
     * to match your real height above sea level so our light-bending fix stays accurate.
     */
    fun effectiveStationPressureMb(
        seaLevelPressureMb: Double,
        observerElevationMeters: Double
    ): Double {
        val elev = observerElevationMeters.coerceIn(-500.0, 12_000.0)
        if (elev == 0.0) return seaLevelPressureMb
        return seaLevelPressureMb * (1.0 - 2.25577e-5 * elev).pow(5.25588)
    }

    /**
     * Calculates a weather multiplier ("f") based on temperature and air pressure.
     * Cold, heavy air bends starlight more than warm, thin air!
     */
    fun computeAtmosphericFactorF(
        pressureMb: Double,
        temperatureCelsius: Double,
        observerElevationMeters: Double = 0.0
    ): Double {
        val localPressureMb = effectiveStationPressureMb(pressureMb, observerElevationMeters)
        val tempK = (temperatureCelsius + 273.0).coerceAtLeast(180.0)
        return (0.28 * localPressureMb) / tempK
    }

    /**
     * Earth's air bends light like a spoon in water, making stars look slightly HIGHER than they really are.
     * This gives the standard negative subtraction for normal weather (10 °C, 1010 mb).
     */
    fun computeStandardRefractionRoDeg(apparentAltDeg: Double): Double {
        if (apparentAltDeg <= -1.0 || apparentAltDeg >= 89.95) return 0.0
        val ha = apparentAltDeg.coerceAtLeast(0.0)
        return -0.0167 / tan((ha + 7.31 / (ha + 4.4)) * DEG_TO_RAD)
    }

    /**
     * Combines normal air bending (Ro) with today's weather factor (f) to get the final air-bending fix.
     */
    fun computeRefractionDeg(
        apparentAltDeg: Double,
        temperatureCelsius: Double = 10.0,
        pressureMb: Double = 1010.0,
        observerElevationMeters: Double = 0.0
    ): Double {
        val roDeg = computeStandardRefractionRoDeg(apparentAltDeg)
        val f = computeAtmosphericFactorF(pressureMb, temperatureCelsius, observerElevationMeters)
        return roDeg * f
    }

    /**
     * Because you stand on Earth's surface (not at Earth's center), nearby objects like the Moon
     * look slightly lower than they would from the center. This fixes that shift ("parallax").
     */
    fun computeParallaxInAltitudeDeg(
        hpDeg: Double,
        apparentAltDeg: Double,
        observerLatDeg: Double = 0.0
    ): Double {
        if (hpDeg == 0.0) return 0.0
        val haRad = apparentAltDeg.coerceIn(0.0, 90.0) * DEG_TO_RAD
        val sinLat = sin(observerLatDeg.coerceIn(-90.0, 90.0) * DEG_TO_RAD)
        val oblateness = 1.0 - (sinLat * sinLat) / 298.25
        return hpDeg * cos(haRad) * oblateness
    }

    /**
     * When the Moon climbs higher overhead, it's a tiny bit closer to you so it looks slightly wider.
     * This computes half the Moon's apparent width in degrees.
     */
    fun computeMoonSemiDiameterDeg(
        hpDeg: Double,
        apparentAltDeg: Double
    ): Double {
        val haRad = apparentAltDeg.coerceIn(0.0, 90.0) * DEG_TO_RAD
        return 0.2724 * hpDeg * (1.0 + sin(haRad) / 230.0)
    }

    data class MoonIllumination(
        val illuminatedFraction: Double,
        val brightLimbPositionAngleDeg: Double,
        val litVerticalLimb: ObservedLimb?
    )

    /**
     * Moon phase and which horizon limb is lit. [litVerticalLimb] is LOWER or UPPER
     * when the bright limb faces mostly down or up; otherwise null.
     */
    fun moonIllumination(
        epochMs: Long,
        observerLatDeg: Double,
        observerLonDeg: Double
    ): MoonIllumination {
        val moon = computeInstantCoords(bodyById("MOON"), epochMs)
        val sun = computeInstantCoords(bodyById("SUN"), epochMs)
        val (_, moonHc, moonZn) = com.example.navigation.CelestialFixSolver.computeHcAndZn(
            observerLatDeg, observerLonDeg, moon.ghaDeg, moon.decDeg
        )
        val (_, sunHc, sunZn) = com.example.navigation.CelestialFixSolver.computeHcAndZn(
            observerLatDeg, observerLonDeg, sun.ghaDeg, sun.decDeg
        )
        val dGha = normalizeSignedDelta(sun.ghaDeg - moon.ghaDeg)
        val cosElong = (
            sin(moon.decDeg * DEG_TO_RAD) * sin(sun.decDeg * DEG_TO_RAD) +
                cos(moon.decDeg * DEG_TO_RAD) * cos(sun.decDeg * DEG_TO_RAD) * cos(dGha * DEG_TO_RAD)
            ).coerceIn(-1.0, 1.0)
        val illuminated = ((1.0 + cosElong) / 2.0).coerceIn(0.0, 1.0)

        val moonRa = normalizeDegrees(moon.ghaAriesDeg - moon.ghaDeg)
        val sunRa = normalizeDegrees(sun.ghaAriesDeg - sun.ghaDeg)
        val dRa = normalizeSignedDelta(sunRa - moonRa) * DEG_TO_RAD
        val moonDec = moon.decDeg * DEG_TO_RAD
        val sunDec = sun.decDeg * DEG_TO_RAD
        val pa = atan2(
            cos(sunDec) * sin(dRa),
            sin(sunDec) * cos(moonDec) - cos(sunDec) * sin(moonDec) * cos(dRa)
        ) * RAD_TO_DEG

        val dAlt = sunHc - moonHc
        val dAz = normalizeSignedDelta(sunZn - moonZn) * cos(moonHc * DEG_TO_RAD)
        val sep = hypot(dAlt, dAz).coerceAtLeast(1e-6)
        val vertical = dAlt / sep
        val lit = when {
            illuminated < 0.04 -> null
            illuminated >= 0.95 -> ObservedLimb.LOWER
            vertical >= 0.35 -> ObservedLimb.UPPER
            vertical <= -0.35 -> ObservedLimb.LOWER
            else -> null
        }
        return MoonIllumination(illuminated, normalizeDegrees(pa), lit)
    }

    /**
     * Full sight altitude correction (Hs -> Ha -> Ho) in decimal degrees:
     *   Ha = Hs + IC + Corr_DIP
     *   Ro = -0.0167 / tan(Ha + 7.31 / (Ha + 4.4))
     *   f  = 0.28 * Pressure_local_mb / (Temperature_C + 273)
     *   R  = Ro * f                                  (always negative)
     *   PA = HP * cos(Ha) * (1 - sin^2(Lat)/298.25)  (Earth oblateness)
     *   SD_Moon = 0.2724 * HP * (1 + sin(Ha) / 230)  (augmented from HP)
     *   Ho = Ha + R + PA + SD * sign_limb            (LL = +1, UL = -1, CTR = 0)
     */
    fun correctAltitude(
        sextantAltDeg: Double,
        limb: ObservedLimb,
        ephemeris: EphemerisData,
        standard: AlmanacStandard,
        indexErrorArcMin: Double,
        heightOfEyeMeters: Double,
        artificialHorizon: Boolean,
        temperatureCelsius: Double = 10.0,
        pressureHpa: Double = 1010.0,
        observerLatDeg: Double = 0.0,
        observerElevationMeters: Double = 0.0
    ): AltitudeCorrectionBreakdown {
        val dipArcMin = if (artificialHorizon || heightOfEyeMeters <= 0.0) {
            0.0
        } else {
            val k = if (standard == AlmanacStandard.IMCCE) -1.775 else -1.76
            k * sqrt(heightOfEyeMeters)
        }

        val haDeg = sextantAltDeg + (indexErrorArcMin + dipArcMin) / 60.0

        val roDeg = computeStandardRefractionRoDeg(haDeg)
        val f = computeAtmosphericFactorF(
            pressureMb = pressureHpa,
            temperatureCelsius = temperatureCelsius,
            observerElevationMeters = observerElevationMeters
        )
        val rDeg = roDeg * f // Always negative

        val hpDeg = ephemeris.horizontalParallaxArcMin / 60.0
        val paDeg = computeParallaxInAltitudeDeg(
            hpDeg = hpDeg,
            apparentAltDeg = haDeg,
            observerLatDeg = observerLatDeg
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

        // For the Moon (or whenever Almanac SD is absent), compute augmented SD from hourly HP
        val bodySdDeg = when {
            !ephemeris.body.hasDiskLimb -> 0.0
            ephemeris.body.id == "MOON" || ephemeris.semiDiameterArcMin <= 0.0 ->
                computeMoonSemiDiameterDeg(hpDeg = hpDeg, apparentAltDeg = haDeg)
            else -> ephemeris.semiDiameterArcMin / 60.0
        }
        val sdAppliedDeg = sdSign * bodySdDeg

        val hoDeg = haDeg + rDeg + paDeg + sdAppliedDeg

        return AltitudeCorrectionBreakdown(
            sextantAltDeg = sextantAltDeg,
            indexErrorArcMin = indexErrorArcMin,
            dipArcMin = dipArcMin,
            apparentAltDeg = haDeg,
            refractionArcMin = rDeg * 60.0,
            semiDiameterArcMin = sdAppliedDeg * 60.0,
            parallaxArcMin = paDeg * 60.0,
            observedAltDeg = hoDeg,
            standardRefractionRoArcMin = roDeg * 60.0,
            atmosphericFactorF = f,
            observerElevationMeters = observerElevationMeters
        )
    }

    /**
     * Converts geocentric computed altitude [hcDeg] of a body's center to its apparent optical
     * altitude in the sky (including atmospheric refraction lift and oblate parallax drop)
     * so AR sky markers align accurately with the real camera image.
     */
    fun apparentSkyAltitudeDeg(
        hcDeg: Double,
        ephemeris: EphemerisData,
        standard: AlmanacStandard,
        temperatureCelsius: Double = 10.0,
        pressureHpa: Double = 1010.0,
        observerLatDeg: Double = 0.0,
        observerElevationMeters: Double = 0.0
    ): Double {
        var ha = hcDeg
        val hpDeg = ephemeris.horizontalParallaxArcMin / 60.0
        repeat(2) {
            val rDeg = computeRefractionDeg(
                apparentAltDeg = ha,
                temperatureCelsius = temperatureCelsius,
                pressureMb = pressureHpa,
                observerElevationMeters = observerElevationMeters
            )
            val paDeg = computeParallaxInAltitudeDeg(
                hpDeg = hpDeg,
                apparentAltDeg = ha,
                observerLatDeg = observerLatDeg
            )
            // Ho = Ha + R + PA  =>  Ha = Hc - R - PA (since R < 0, -R lifts apparent altitude)
            ha = (hcDeg - rDeg - paDeg).coerceIn(-89.5, 89.5)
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
        temperatureCelsius: Double = 10.0,
        pressureHpa: Double = 1010.0,
        observerLatDeg: Double = 0.0,
        observerElevationMeters: Double = 0.0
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
            pressureHpa = pressureHpa,
            observerLatDeg = observerLatDeg,
            observerElevationMeters = observerElevationMeters
        )
        var ieArcMin = (trueHcDeg - firstPass.observedAltDeg) * 60.0
        // Single refinement step so refraction, augmentation, and parallax are evaluated at calibrated Ha
        val refined = correctAltitude(
            sextantAltDeg = measuredHsDeg,
            limb = limb,
            ephemeris = ephemeris,
            standard = standard,
            indexErrorArcMin = ieArcMin,
            heightOfEyeMeters = heightOfEyeMeters,
            artificialHorizon = artificialHorizon,
            temperatureCelsius = temperatureCelsius,
            pressureHpa = pressureHpa,
            observerLatDeg = observerLatDeg,
            observerElevationMeters = observerElevationMeters
        )
        ieArcMin += (trueHcDeg - refined.observedAltDeg) * 60.0
        return ieArcMin.coerceIn(-600.0, 600.0)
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

    private fun deltaTSeconds(jd: Double): Double {
        val y = 2000.0 + (jd - 2451545.0) / 365.25
        return when {
            y < 2005.0 -> {
                val u = y - 2000.0
                (63.86 + 0.3345 * u - 0.060374 * u * u + 0.0017275 * u * u * u).coerceIn(20.0, 75.0)
            }
            y <= 2020.0 -> {
                64.69 + (y - 2005.0) * (69.18 - 64.69) / 15.0
            }
            else -> {
                69.18 + (y - 2020.0) * 0.04
            }
        }
    }

    private fun computeInstantCoords(body: CelestialBody, epochMs: Long): InstantCoords {
        val jd = julianDate(epochMs)
        val jde = jd + deltaTSeconds(jd) / 86_400.0
        val d = jd - 2451545.0
        val t = (jde - 2451545.0) / 36525.0

        // Mean obliquity & nutation (IAU 1980 / Meeus Ch. 22)
        val omega = normalizeDegrees(125.04452 - 1934.136261 * t)
        val lSunMean = normalizeDegrees(280.46646 + 36000.76983 * t + 0.0003032 * t * t)
        val lMoonMean = normalizeDegrees(218.3165 + 481267.8813 * t)
        val dPsiDeg = (
            -17.20 * sin(omega * DEG_TO_RAD) -
                1.32 * sin(2.0 * lSunMean * DEG_TO_RAD) -
                0.23 * sin(2.0 * lMoonMean * DEG_TO_RAD) +
                0.21 * sin(2.0 * omega * DEG_TO_RAD)
            ) / 3600.0
        val dEpsDeg = (
            9.20 * cos(omega * DEG_TO_RAD) +
                0.57 * cos(2.0 * lSunMean * DEG_TO_RAD) +
                0.10 * cos(2.0 * lMoonMean * DEG_TO_RAD) -
                0.09 * cos(2.0 * omega * DEG_TO_RAD)
            ) / 3600.0
        val eps0 = 23.4392911 - 0.013004167 * t - 1.638889e-7 * t * t + 5.036111e-7 * t * t * t
        val eps = eps0 + dEpsDeg

        // Greenwich Apparent Sidereal Time = GHA Aries (AHγ)
        val gmst = normalizeDegrees(
            280.46061837 + 360.98564736629 * d + 0.000387933 * t * t - (t * t * t) / 38710000.0
        )
        val gast = normalizeDegrees(gmst + dPsiDeg * cos(eps * DEG_TO_RAD))

        return when (body.id) {
            "SUN" -> computeSun(jd, t, dPsiDeg, eps, gast)
            "MOON" -> computeMoon(jd, t, dPsiDeg, eps, gast)
            "VENUS", "MARS", "JUPITER", "SATURN" -> computePlanet(body.id, jd, t, dPsiDeg, dEpsDeg, eps0, eps, gast)
            else -> computeStar(body, jd, t, dPsiDeg, dEpsDeg, eps, gast)
        }
    }

    private fun computeSun(
        jd: Double,
        t: Double,
        dPsiDeg: Double,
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

        // Meeus planetary & lunar perturbations on Earth's heliocentric longitude
        val aPert = (153.23 + 22518.7541 * t) * DEG_TO_RAD
        val bPert = (216.57 + 45037.5082 * t) * DEG_TO_RAD
        val cPert = (312.69 + 32964.3577 * t) * DEG_TO_RAD
        val dPert = (350.74 + 445267.1142 * t - 0.00144 * t * t) * DEG_TO_RAD
        val ePert = (231.19 + 20.20 * t) * DEG_TO_RAD
        val dLongPert = 0.00134 * cos(aPert) +
            0.00154 * cos(bPert) +
            0.00200 * cos(cPert) +
            0.00179 * sin(dPert) +
            0.00178 * sin(ePert)

        val trueLong = l0 + c + dLongPert
        val trueAnom = m + c
        val rAu = (1.000001018 * (1.0 - e * e)) / (1.0 + e * cos(trueAnom * DEG_TO_RAD))
        val aberrationDeg = -20.4898 / (3600.0 * rAu)
        val appLong = trueLong + aberrationDeg + dPsiDeg

        val lambdaRad = appLong * DEG_TO_RAD
        val epsRad = eps * DEG_TO_RAD

        val raDeg = normalizeDegrees(atan2(cos(epsRad) * sin(lambdaRad), cos(lambdaRad)) * RAD_TO_DEG)
        val decDeg = asin((sin(epsRad) * sin(lambdaRad)).coerceIn(-1.0, 1.0)) * RAD_TO_DEG
        val ghaDeg = normalizeDegrees(gast - raDeg)

        val sdArcMin = 15.993 / rAu
        val hpArcMin = 0.1466 / rAu

        // Equation of Time in minutes (Apparent Solar Time - Mean Solar Time)
        val eotDeg = normalizeSignedDelta(l0 - 0.0057183 - raDeg + dPsiDeg * cos(epsRad))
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
        dPsiDeg: Double,
        eps: Double,
        gast: Double
    ): InstantCoords {
        // Meeus Chapter 47 / Bureau des Longitudes ELP-2000/82 periodic lunar model
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t
        val lp = normalizeDegrees(218.3164477 + 481267.88123421 * t - 0.0015786 * t2 + t3 / 538841.0 - t4 / 65194000.0)
        val d = normalizeDegrees(297.8501921 + 445267.1114034 * t - 0.0018819 * t2 + t3 / 545868.0 - t4 / 113065000.0)
        val m = normalizeDegrees(357.5291092 + 35999.0502909 * t - 0.0001536 * t2 + t3 / 24490000.0)
        val mp = normalizeDegrees(134.9633964 + 477198.8675055 * t + 0.0087414 * t2 + t3 / 69699.0 - t4 / 14712000.0)
        val f = normalizeDegrees(93.2720950 + 483202.0175233 * t - 0.0036539 * t2 - t3 / 3526000.0 + t4 / 863310000.0)

        val lpR = lp * DEG_TO_RAD
        val dR = d * DEG_TO_RAD
        val mR = m * DEG_TO_RAD
        val mpR = mp * DEG_TO_RAD
        val fR = f * DEG_TO_RAD

        val a1 = normalizeDegrees(119.75 + 131.849 * t) * DEG_TO_RAD
        val a2 = normalizeDegrees(53.09 + 479264.290 * t) * DEG_TO_RAD
        val a3 = normalizeDegrees(313.45 + 481266.484 * t) * DEG_TO_RAD

        val e = 1.0 - 0.002516 * t - 0.0000074 * t2
        val e2 = e * e

        // Leading 40 longitude terms (10^-6 deg) from Meeus Table 47.A + additive terms
        val sumL = (
            6288774.0 * sin(mpR) +
                1274027.0 * sin(2 * dR - mpR) +
                658314.0 * sin(2 * dR) +
                213618.0 * sin(2 * mpR) -
                185116.0 * e * sin(mR) -
                114332.0 * sin(2 * fR) +
                58793.0 * sin(2 * dR - 2 * mpR) +
                57066.0 * e * sin(2 * dR - mR - mpR) +
                53322.0 * sin(2 * dR + mpR) +
                45758.0 * e * sin(2 * dR - mR) -
                40923.0 * e * sin(mR - mpR) -
                34720.0 * sin(dR) -
                30383.0 * e * sin(mR + mpR) +
                15327.0 * sin(2 * dR - 2 * fR) -
                12528.0 * sin(mpR + 2 * fR) +
                10980.0 * sin(mpR - 2 * fR) +
                10675.0 * sin(4 * dR - mpR) +
                10034.0 * sin(3 * mpR) +
                8548.0 * sin(4 * dR - 2 * mpR) -
                7888.0 * e * sin(2 * dR + mR - mpR) -
                6766.0 * e * sin(2 * dR + mR) -
                5163.0 * sin(dR - mpR) +
                4987.0 * e * sin(dR + mR) +
                4036.0 * e * sin(2 * dR - mR + mpR) +
                3994.0 * sin(2 * dR + 2 * mpR) +
                3861.0 * sin(4 * dR) +
                3665.0 * sin(2 * dR - 3 * mpR) -
                2689.0 * e * sin(mR - 2 * mpR) -
                2602.0 * sin(2 * dR - mpR + 2 * fR) +
                2390.0 * e * sin(2 * dR - mR - 2 * mpR) -
                2348.0 * sin(dR + mpR) +
                2236.0 * e2 * sin(2 * dR - 2 * mR) -
                2120.0 * e * sin(mR + 2 * mpR) -
                2069.0 * e2 * sin(2 * mR) +
                2048.0 * e2 * sin(2 * dR - 2 * mR - mpR) -
                1773.0 * sin(2 * dR + mpR - 2 * fR) -
                1595.0 * sin(2 * dR + 2 * fR) +
                1215.0 * e * sin(4 * dR - mR - mpR) -
                1110.0 * sin(2 * mpR + 2 * fR) -
                892.0 * sin(3 * dR - mpR) +
                3958.0 * sin(a1) +
                1962.0 * sin(lpR - fR) +
                318.0 * sin(a2)
            ) / 1_000_000.0

        // Leading 25 latitude terms (10^-6 deg) from Meeus Table 47.B + additive terms
        val sumB = (
            5128122.0 * sin(fR) +
                280602.0 * sin(mpR + fR) +
                277693.0 * sin(mpR - fR) +
                173237.0 * sin(2 * dR - fR) +
                55413.0 * sin(2 * dR - mpR + fR) +
                46271.0 * sin(2 * dR - mpR - fR) +
                32573.0 * sin(2 * dR + fR) +
                17198.0 * sin(2 * mpR + fR) +
                9266.0 * sin(2 * dR + mpR - fR) +
                8822.0 * sin(2 * mpR - fR) +
                8216.0 * e * sin(2 * dR - mR - fR) +
                4324.0 * sin(2 * dR - 2 * mpR - fR) +
                4200.0 * sin(2 * dR + mpR + fR) -
                3359.0 * e * sin(2 * dR + mR - fR) +
                2463.0 * e * sin(2 * dR - mR - mpR + fR) +
                2211.0 * e * sin(2 * dR - mR + fR) +
                2065.0 * e * sin(2 * dR - mR - mpR - fR) -
                1870.0 * e * sin(mR - mpR - fR) +
                1828.0 * sin(4 * dR - mpR - fR) -
                1794.0 * e * sin(mR + fR) -
                1749.0 * sin(3 * fR) -
                1565.0 * e * sin(mR - mpR + fR) -
                1491.0 * sin(dR + fR) -
                1475.0 * e * sin(mR + mpR + fR) -
                1410.0 * e * sin(mR + mpR - fR) -
                2235.0 * sin(lpR) +
                382.0 * sin(a3) +
                175.0 * sin(a1 - fR) +
                175.0 * sin(a1 + fR) +
                127.0 * sin(lpR - mpR) -
                115.0 * sin(lpR + mpR)
            ) / 1_000_000.0

        val sumR = -20905.355 * cos(mpR) -
            3699.111 * cos(2 * dR - mpR) -
            2955.968 * cos(2 * dR) -
            569.925 * cos(2 * mpR) +
            48.888 * e * cos(mR) -
            3.149 * cos(2 * fR) +
            246.158 * cos(2 * dR - 2 * mpR) -
            152.138 * e * cos(2 * dR - mR - mpR) -
            170.733 * cos(2 * dR + mpR) -
            204.586 * e * cos(2 * dR - mR) -
            129.620 * e * cos(mR - mpR) +
            108.743 * cos(dR) +
            104.755 * e * cos(mR + mpR) +
            10.321 * cos(2 * dR - 2 * fR) +
            79.661 * cos(mpR - 2 * fR) -
            34.782 * cos(4 * dR - mpR) -
            23.210 * cos(3 * mpR) -
            21.636 * cos(4 * dR - 2 * mpR)

        // Include nutation in longitude (dPsiDeg) to match apparent GAST
        val lambdaRad = normalizeDegrees(lp + sumL + dPsiDeg) * DEG_TO_RAD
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
        val sdArcMin = 0.2724 * hpArcMin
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
        val node: Double, val nodeDot: Double,
        val b: Double = 0.0, val c: Double = 0.0, val s: Double = 0.0, val f: Double = 0.0
    )

    private fun computePlanet(
        id: String,
        jd: Double,
        t: Double,
        dPsiDeg: Double,
        dEpsDeg: Double,
        eps0: Double,
        eps: Double,
        gast: Double
    ): InstantCoords {
        // JPL / Standish J2000.0 Keplerian Elements (Table 1, valid 1800-2050)
        // with great-inequality terms (b, c, s, f) for Jupiter & Saturn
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
                100.47390909, 0.20469106,
                b = -0.00012452, c = 0.06064060, s = -0.35635438, f = 38.35125000
            )
            else -> OrbitalElements( // SATURN
                9.53667594, -0.00125060,
                0.05386179, -0.00050991,
                2.48599187, 0.00193609,
                49.95424423, 1222.49362201,
                92.59887831, -0.41897216,
                113.66242448, -0.28867794,
                b = 0.00025899, c = -0.13434469, s = 0.87320147, f = 38.35125000
            )
        }

        val (xe, ye, ze) = heliocentricEclipticXYZ(earth, t)
        val (xp0, yp0, zp0) = heliocentricEclipticXYZ(target, t)
        val dist0 = sqrt((xp0 - xe) * (xp0 - xe) + (yp0 - ye) * (yp0 - ye) + (zp0 - ze) * (zp0 - ze))

        // Re-evaluate planet at light-time-corrected epoch (tau = 0.0057755183 days/AU).
        // Subtracting xe(t) from xp(t - tau) naturally accounts for planetary aberration.
        val tLight = t - (dist0 * 0.0057755183) / 36525.0
        val (xp, yp, zp) = heliocentricEclipticXYZ(target, tLight)

        val dx = xp - xe
        val dy = yp - ye
        val dz = zp - ze
        val distAu = sqrt(dx * dx + dy * dy + dz * dz)

        // Geocentric J2000.0 ecliptic -> J2000.0 equatorial (using J2000 obliquity 23.4392911°)
        val eps2000Rad = 23.4392911 * DEG_TO_RAD
        val xEq0 = dx
        val yEq0 = dy * cos(eps2000Rad) - dz * sin(eps2000Rad)
        val zEq0 = dy * sin(eps2000Rad) + dz * cos(eps2000Rad)

        val raJ2000Deg = normalizeDegrees(atan2(yEq0, xEq0) * RAD_TO_DEG)
        val decJ2000Deg = asin((zEq0 / distAu).coerceIn(-1.0, 1.0)) * RAD_TO_DEG

        // Rigorous IAU precession from J2000.0 to epoch of date + nutation only.
        // Light-time subtraction xp(t - tau) - xe(t) already incorporates planetary aberration.
        val (raPrecessed, decPrecessed) = precessJ2000ToDate(raJ2000Deg, decJ2000Deg, t)
        val (raApp, decApp) = applyNutationOnly(
            raDeg = raPrecessed,
            decDeg = decPrecessed,
            dPsiDeg = dPsiDeg,
            dEpsDeg = dEpsDeg,
            epsDeg = eps
        )

        val ghaDeg = normalizeDegrees(gast - raApp)
        val hpArcMin = 0.1466 / distAu

        return InstantCoords(
            jd = jd,
            ghaAriesDeg = gast,
            ghaDeg = ghaDeg,
            decDeg = decApp,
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
        val nodeDeg = el.node + el.nodeDot * t
        val node = nodeDeg * DEG_TO_RAD
        val omega = (wBar - nodeDeg) * DEG_TO_RAD
        val extraM = el.b * t * t +
            el.c * cos((el.f * t) * DEG_TO_RAD) +
            el.s * sin((el.f * t) * DEG_TO_RAD)
        val mDeg = normalizeDegrees(l - wBar + extraM)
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

    private fun precessJ2000ToDate(raJ2000Deg: Double, decJ2000Deg: Double, t: Double): Pair<Double, Double> {
        val ra0 = raJ2000Deg * DEG_TO_RAD
        val dec0 = decJ2000Deg * DEG_TO_RAD
        val t2 = t * t
        val t3 = t2 * t

        val zeta = ((2306.2181 * t + 0.30188 * t2 + 0.017998 * t3) / 3600.0) * DEG_TO_RAD
        val z = ((2306.2181 * t + 1.09468 * t2 + 0.018203 * t3) / 3600.0) * DEG_TO_RAD
        val theta = ((2004.3109 * t - 0.42665 * t2 - 0.041833 * t3) / 3600.0) * DEG_TO_RAD

        val a = cos(dec0) * sin(ra0 + zeta)
        val b = cos(theta) * cos(dec0) * cos(ra0 + zeta) - sin(theta) * sin(dec0)
        val c = sin(theta) * cos(dec0) * cos(ra0 + zeta) + cos(theta) * sin(dec0)

        val raDeg = normalizeDegrees((atan2(a, b) + z) * RAD_TO_DEG)
        val decDeg = asin(c.coerceIn(-1.0, 1.0)) * RAD_TO_DEG
        return raDeg to decDeg
    }

    private fun applyNutationOnly(
        raDeg: Double,
        decDeg: Double,
        dPsiDeg: Double,
        dEpsDeg: Double,
        epsDeg: Double
    ): Pair<Double, Double> {
        val raRad = raDeg * DEG_TO_RAD
        val decRad = decDeg * DEG_TO_RAD
        val epsRad = epsDeg * DEG_TO_RAD
        val dRaNut = (cos(epsRad) + sin(epsRad) * sin(raRad) * tan(decRad)) * dPsiDeg -
            (cos(raRad) * tan(decRad)) * dEpsDeg
        val dDecNut = (sin(epsRad) * cos(raRad)) * dPsiDeg + sin(raRad) * dEpsDeg
        return normalizeDegrees(raDeg + dRaNut) to (decDeg + dDecNut).coerceIn(-89.999, 89.999)
    }

    private fun applyNutationAndAberration(
        raDeg: Double,
        decDeg: Double,
        t: Double,
        dPsiDeg: Double,
        dEpsDeg: Double,
        epsDeg: Double
    ): Pair<Double, Double> {
        val raRad = raDeg * DEG_TO_RAD
        val decRad = decDeg * DEG_TO_RAD
        val epsRad = epsDeg * DEG_TO_RAD
        val cosDec = cos(decRad).let { if (abs(it) < 1e-4) 1e-4 else it }

        // Nutation in RA and Dec (Meeus Ch. 23)
        val dRaNut = (cos(epsRad) + sin(epsRad) * sin(raRad) * tan(decRad)) * dPsiDeg -
            (cos(raRad) * tan(decRad)) * dEpsDeg
        val dDecNut = (sin(epsRad) * cos(raRad)) * dPsiDeg + sin(raRad) * dEpsDeg

        // Annual aberration (kappa = 20.49552")
        val lSun = normalizeDegrees(280.46646 + 36000.76983 * t)
        val mSun = normalizeDegrees(357.52911 + 35999.05029 * t) * DEG_TO_RAD
        val sunTrueLongRad = (lSun + 1.914602 * sin(mSun) + 0.019993 * sin(2.0 * mSun)) * DEG_TO_RAD
        val kappaDeg = 20.49552 / 3600.0
        val dRaAber = -kappaDeg * (cos(raRad) * cos(sunTrueLongRad) * cos(epsRad) + sin(raRad) * sin(sunTrueLongRad)) / cosDec
        val dDecAber = -kappaDeg * (
            cos(sunTrueLongRad) * cos(epsRad) * (tan(epsRad) * cos(decRad) - sin(raRad) * sin(decRad)) +
                cos(raRad) * sin(decRad) * sin(sunTrueLongRad)
            )

        val appRa = normalizeDegrees(raDeg + dRaNut + dRaAber)
        val appDec = (decDeg + dDecNut + dDecAber).coerceIn(-89.999, 89.999)
        return appRa to appDec
    }

    private fun computeStar(
        body: CelestialBody,
        jd: Double,
        t: Double,
        dPsiDeg: Double,
        dEpsDeg: Double,
        eps: Double,
        gast: Double
    ): InstantCoords {
        // Apply annual proper motion from J2000.0 to epoch T
        val yearsFromJ2000 = t * 100.0
        val cosDec0 = cos(body.j2000DecDeg * DEG_TO_RAD).coerceAtLeast(0.01)
        val raWithPmDeg = body.j2000RaDeg + (body.pmRaArcSecPerYr * yearsFromJ2000) / (3600.0 * cosDec0)
        val decWithPmDeg = (body.j2000DecDeg + (body.pmDecArcSecPerYr * yearsFromJ2000) / 3600.0)
            .coerceIn(-89.99, 89.99)

        // Rigorous IAU precession from J2000.0 to epoch T + nutation + annual aberration
        val (raPrecessed, decPrecessed) = precessJ2000ToDate(raWithPmDeg, decWithPmDeg, t)
        val (raDeg, decDeg) = applyNutationAndAberration(
            raDeg = raPrecessed,
            decDeg = decPrecessed,
            t = t,
            dPsiDeg = dPsiDeg,
            dEpsDeg = dEpsDeg,
            epsDeg = eps
        )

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
