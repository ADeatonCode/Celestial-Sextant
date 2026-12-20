package com.example.almanac

enum class AlmanacStandard(
    val code: String,
    val shortLabel: String,
    val fullName: String,
    val authority: String,
    val ghaLabel: String,
    val decLabel: String,
    val ariesLabel: String,
    val shaLabel: String,
    val sdLabel: String,
    val hpLabel: String,
    val timeLabel: String
) {
    USNO(
        code = "USNO",
        shortLabel = "USNO",
        fullName = "USNO Nautical Almanac",
        authority = "U.S. Naval Observatory / HMNAO",
        ghaLabel = "GHA",
        decLabel = "Dec",
        ariesLabel = "GHA ♈",
        shaLabel = "SHA",
        sdLabel = "SD",
        hpLabel = "HP",
        timeLabel = "UTC"
    ),
    IMCCE(
        code = "IMCCE",
        shortLabel = "IMCCE",
        fullName = "Éphémérides Nautiques",
        authority = "IMCCE / Bureau des Longitudes (SHOM)",
        ghaLabel = "AHvo",
        decLabel = "Décl.",
        ariesLabel = "AHγ",
        shaLabel = "Asc. V.",
        sdLabel = "1/2 Ø",
        hpLabel = "Par. H",
        timeLabel = "TU"
    );

    companion object {
        fun fromCode(raw: String?): AlmanacStandard =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: USNO
    }
}

enum class ObservedLimb(val code: String, val usnoShort: String, val imcceShort: String) {
    LOWER("LOWER", "LL", "BI"),
    UPPER("UPPER", "UL", "BS"),
    CENTER("CENTER", "CTR", "CTR");

    fun label(standard: AlmanacStandard): String =
        if (standard == AlmanacStandard.IMCCE) imcceShort else usnoShort

    companion object {
        fun fromCode(raw: String?): ObservedLimb =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: LOWER
    }
}

enum class BodyCategory {
    SOLAR_SYSTEM,
    NAVIGATIONAL_STAR
}

data class CelestialBody(
    val id: String,
    val englishName: String,
    val frenchName: String,
    val category: BodyCategory,
    val hasDiskLimb: Boolean = false,
    val magnitude: Double = 0.0,
    val j2000RaDeg: Double = 0.0,
    val j2000DecDeg: Double = 0.0,
    val almanacNumber: Int? = null,
    val bayerName: String = "",
    val pmRaArcSecPerYr: Double = 0.0,
    val pmDecArcSecPerYr: Double = 0.0
) {
    fun displayName(standard: AlmanacStandard): String =
        if (standard == AlmanacStandard.IMCCE) frenchName else englishName
}

data class EphemerisData(
    val body: CelestialBody,
    val epochMs: Long,
    val standard: AlmanacStandard,
    val julianDate: Double,
    val ghaAriesDeg: Double,
    val ghaDeg: Double,
    val decDeg: Double,
    val shaDeg: Double?,
    val semiDiameterArcMin: Double,
    val horizontalParallaxArcMin: Double,
    val vCorrectionArcMinPerHr: Double,
    val dCorrectionArcMinPerHr: Double,
    val equationOfTimeMin: Double?
)

data class AltitudeCorrectionBreakdown(
    val sextantAltDeg: Double,
    val indexErrorArcMin: Double,
    val dipArcMin: Double,
    val apparentAltDeg: Double,
    val refractionArcMin: Double,
    val semiDiameterArcMin: Double,
    val parallaxArcMin: Double,
    val observedAltDeg: Double,
    val standardRefractionRoArcMin: Double = 0.0,
    val atmosphericFactorF: Double = 1.0,
    val observerElevationMeters: Double = 0.0
)
