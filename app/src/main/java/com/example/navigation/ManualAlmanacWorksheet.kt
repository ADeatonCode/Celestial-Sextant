package com.example.navigation

import com.example.almanac.AlmanacEngine
import com.example.almanac.ObservedLimb
import com.example.data.SightRecord
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Holds the numbers you ARE allowed to change in the Manual Almanac Form:
 * the star/planet name (if it was saved wrong) and the numbers from a paper Almanac book.
 * Your phone's captured time, GPS/DR spot, Ha, Ho, and compass heading stay locked!
 */
data class ManualAlmanacInputs(
    val bodyId: String = "SUN",
    val bodyName: String = "Sun",
    val limb: ObservedLimb = ObservedLimb.CENTER,
    val useStarSha: Boolean = false,
    val shaDeg: Int = 0,
    val shaMin: Double = 0.0,
    val ghaAriesDeg: Int = 0,
    val ghaAriesMin: Double = 0.0,
    val ghaTableDeg: Int = 0,
    val ghaTableMin: Double = 0.0,
    val vArcMin: Double = 0.0,
    val decIsSouth: Boolean = false,
    val decTableAbsDeg: Int = 0,
    val decTableMin: Double = 0.0,
    val dArcMin: Double = 0.0,
    val corrGhaDeg: Int = 0,
    val corrGhaMin: Double = 0.0,
    val corrVArcMin: Double = 0.0,
    val corrDArcMin: Double = 0.0
)

/**
 * Read-only copy of what your phone already measured when you shot the sight.
 */
data class LockedSightContext(
    val utYear: Int,
    val utMonth: Int,
    val utDay: Int,
    val utHour: Int,
    val utMin: Int,
    val utSec: Int,
    val latDeg: Double,
    val lonDeg: Double,
    val hasPhoneGps: Boolean,
    val haDeg: Double,
    val hoDeg: Double,
    val capturedAzDeg: Double
)

/**
 * The answers calculated by the worksheet using your locked sight + your Almanac numbers.
 */
data class ManualAlmanacResult(
    val effectiveGhaTableDeg: Double,
    val corrGhaTotalDeg: Double,
    val ghaTotalDeg: Double,
    val decTableSignedDeg: Double,
    val decTotalDeg: Double,
    val lhaDeg: Double,
    val hcDeg: Double,
    val hoMinusHcDeg: Double,
    val dOffsetNm: Double,
    val isToward: Boolean,
    val zoDeg: Double,
    val znDeg: Double,
    val isPreMeridian: Boolean
)

// Helper math that powers the Manual Almanac Data form (no internet needed).
object ManualAlmanacWorksheet {

    private const val DEG_TO_RAD = Math.PI / 180.0
    private const val RAD_TO_DEG = 180.0 / Math.PI
    private const val SERIAL_PREFIX_V2 = "v2"
    private const val SERIAL_PREFIX_V1 = "v1"

    /** Splits an angle in degrees into non-negative whole degrees and arcminutes [0, 60). */
    fun splitDegMin(valueDeg: Double): Pair<Int, Double> {
        val absVal = abs(valueDeg)
        val totalMin = absVal * 60.0
        var deg = floor(totalMin / 60.0).toInt()
        var min = totalMin - deg * 60.0
        if (min >= 59.995) {
            min = 0.0
            deg += 1
        }
        return deg to min
    }

    /** Extracts immutable captured values from a sight record for display and math preview. */
    fun lockedContextFromSight(
        sight: SightRecord,
        assumedLatDeg: Double,
        assumedLonDeg: Double
    ): LockedSightContext {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = if (sight.observedAtEpochMs > 0L) {
                sight.observedAtEpochMs
            } else {
                System.currentTimeMillis()
            }
        }
        return LockedSightContext(
            utYear = cal.get(Calendar.YEAR),
            utMonth = cal.get(Calendar.MONTH) + 1,
            utDay = cal.get(Calendar.DAY_OF_MONTH),
            utHour = cal.get(Calendar.HOUR_OF_DAY),
            utMin = cal.get(Calendar.MINUTE),
            utSec = cal.get(Calendar.SECOND),
            latDeg = if (sight.phoneLocationAvailable) sight.phoneLat else assumedLatDeg,
            lonDeg = if (sight.phoneLocationAvailable) sight.phoneLon else assumedLonDeg,
            hasPhoneGps = sight.phoneLocationAvailable,
            haDeg = sight.sextantAltDeg,
            hoDeg = sight.observedAltDeg,
            capturedAzDeg = sight.azimuthDeg
        )
    }

    /** Computes GHA, DEC, LHA, Hc, Doffset, Zo, and Zn using locked Ho/Lat/Lon. */
    fun calculate(
        input: ManualAlmanacInputs,
        locked: LockedSightContext
    ): ManualAlmanacResult {
        val effectiveGhaTableDeg = if (input.useStarSha) {
            AlmanacEngine.normalizeDegrees(
                (input.shaDeg + input.shaMin / 60.0) +
                    (input.ghaAriesDeg + input.ghaAriesMin / 60.0)
            )
        } else {
            AlmanacEngine.normalizeDegrees(input.ghaTableDeg + input.ghaTableMin / 60.0)
        }

        val corrGhaTotalDeg = input.corrGhaDeg + input.corrGhaMin / 60.0
        val ghaTotalDeg = AlmanacEngine.normalizeDegrees(
            effectiveGhaTableDeg + corrGhaTotalDeg + input.corrVArcMin / 60.0
        )

        val decMagnitudeDeg = input.decTableAbsDeg + input.decTableMin / 60.0
        val decTableSignedDeg = if (input.decIsSouth) -decMagnitudeDeg else decMagnitudeDeg
        val decTotalDeg = (decTableSignedDeg + input.corrDArcMin / 60.0).coerceIn(-90.0, 90.0)

        val lhaDeg = AlmanacEngine.normalizeDegrees(ghaTotalDeg + locked.lonDeg)
        val latRad = locked.latDeg.coerceIn(-89.9, 89.9) * DEG_TO_RAD
        val decRad = decTotalDeg * DEG_TO_RAD
        val lhaRad = lhaDeg * DEG_TO_RAD

        val sinHc = (sin(decRad) * sin(latRad) + cos(latRad) * cos(decRad) * cos(lhaRad))
            .coerceIn(-1.0, 1.0)
        val hcRad = asin(sinHc)
        val hcDeg = hcRad * RAD_TO_DEG

        val hoMinusHcDeg = locked.hoDeg - hcDeg
        val dOffsetNm = hoMinusHcDeg * 60.0

        val cosLatCosHc = (cos(latRad) * cos(hcRad)).let { if (abs(it) < 1e-9) 1e-9 else it }
        val cosZ = ((sin(decRad) - sin(latRad) * sinHc) / cosLatCosHc).coerceIn(-1.0, 1.0)
        val zoDeg = acos(cosZ) * RAD_TO_DEG

        val isPreMeridian = lhaDeg > 180.0
        val znDeg = if (isPreMeridian) {
            AlmanacEngine.normalizeDegrees(zoDeg)
        } else {
            AlmanacEngine.normalizeDegrees(360.0 - zoDeg)
        }

        return ManualAlmanacResult(
            effectiveGhaTableDeg = effectiveGhaTableDeg,
            corrGhaTotalDeg = corrGhaTotalDeg,
            ghaTotalDeg = ghaTotalDeg,
            decTableSignedDeg = decTableSignedDeg,
            decTotalDeg = decTotalDeg,
            lhaDeg = lhaDeg,
            hcDeg = hcDeg,
            hoMinusHcDeg = hoMinusHcDeg,
            dOffsetNm = dOffsetNm,
            isToward = dOffsetNm >= 0.0,
            zoDeg = zoDeg,
            znDeg = znDeg,
            isPreMeridian = isPreMeridian
        )
    }

    /**
     * Computes standard Nautical Almanac GHA increment (for m minutes and s seconds),
     * v correction, and d correction from the sight's locked UTC minute/second.
     */
    fun computeIncrements(
        bodyId: String,
        useStarSha: Boolean,
        utMin: Int,
        utSec: Int,
        vArcMin: Double,
        dArcMin: Double
    ): Triple<Pair<Int, Double>, Double, Double> {
        val elapsedHours = (utMin.coerceIn(0, 59) + utSec.coerceIn(0, 59) / 60.0) / 60.0
        val hourlyRateDeg = when {
            useStarSha -> 15.04106864 // Aries (15° 02.46'/h)
            bodyId.equals("MOON", ignoreCase = true) -> 14.31666667 // 14° 19.0'/h
            else -> 15.0 // Sun & Planets
        }
        val ghaIncSplit = splitDegMin(hourlyRateDeg * elapsedHours)
        val corrV = vArcMin * elapsedHours
        val corrD = dArcMin * elapsedHours
        return Triple(ghaIncSplit, corrV, corrD)
    }

    /** Builds initial editable Almanac inputs from a logged sight (restoring saved values if any). */
    fun fromSight(sight: SightRecord): ManualAlmanacInputs {
        val decoded = decode(sight.manualAlmanac, sight)
        if (decoded != null) {
            return decoded
        }

        val (ghaDeg, ghaMin) = splitDegMin(AlmanacEngine.normalizeDegrees(sight.ghaDeg))
        val decIsSouth = sight.decDeg < 0.0
        val (decAbsDeg, decMin) = splitDegMin(abs(sight.decDeg))
        val body = AlmanacEngine.bodyById(sight.bodyId)
        val isStar = !body.hasDiskLimb && body.almanacNumber != null

        return ManualAlmanacInputs(
            bodyId = sight.bodyId,
            bodyName = sight.bodyName,
            limb = ObservedLimb.fromCode(sight.limb),
            useStarSha = isStar,
            ghaTableDeg = ghaDeg,
            ghaTableMin = ghaMin,
            decIsSouth = decIsSouth,
            decTableAbsDeg = decAbsDeg,
            decTableMin = decMin
        )
    }

    /** Compact pipe-delimited encoding (guaranteed well under Firestore's 600-char limit). */
    fun encode(input: ManualAlmanacInputs): String {
        fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
        fun f2(v: Double) = String.format(Locale.US, "%.2f", v)
        return listOf(
            SERIAL_PREFIX_V2,
            input.limb.code,
            if (input.useStarSha) "1" else "0",
            input.shaDeg,
            f1(input.shaMin),
            input.ghaAriesDeg,
            f1(input.ghaAriesMin),
            input.ghaTableDeg,
            f1(input.ghaTableMin),
            f2(input.vArcMin),
            if (input.decIsSouth) "S" else "N",
            input.decTableAbsDeg,
            f1(input.decTableMin),
            f2(input.dArcMin),
            input.corrGhaDeg,
            f1(input.corrGhaMin),
            f2(input.corrVArcMin),
            f2(input.corrDArcMin)
        ).joinToString("|").take(600)
    }

    /** Parses a saved v2 (or legacy v1) Almanac string, returning null if empty/malformed. */
    fun decode(raw: String, sight: SightRecord): ManualAlmanacInputs? {
        if (raw.isBlank()) return null
        val parts = raw.split("|")
        return try {
            when {
                parts.size == 18 && parts[0] == SERIAL_PREFIX_V2 -> ManualAlmanacInputs(
                    bodyId = sight.bodyId,
                    bodyName = sight.bodyName,
                    limb = ObservedLimb.fromCode(parts[1]),
                    useStarSha = parts[2] == "1",
                    shaDeg = parts[3].toInt().coerceIn(0, 360),
                    shaMin = parts[4].toDouble().coerceIn(0.0, 60.0),
                    ghaAriesDeg = parts[5].toInt().coerceIn(0, 360),
                    ghaAriesMin = parts[6].toDouble().coerceIn(0.0, 60.0),
                    ghaTableDeg = parts[7].toInt().coerceIn(0, 360),
                    ghaTableMin = parts[8].toDouble().coerceIn(0.0, 60.0),
                    vArcMin = parts[9].toDouble().coerceIn(-60.0, 60.0),
                    decIsSouth = parts[10] == "S",
                    decTableAbsDeg = parts[11].toInt().coerceIn(0, 90),
                    decTableMin = parts[12].toDouble().coerceIn(0.0, 60.0),
                    dArcMin = parts[13].toDouble().coerceIn(-60.0, 60.0),
                    corrGhaDeg = parts[14].toInt().coerceIn(0, 360),
                    corrGhaMin = parts[15].toDouble().coerceIn(0.0, 60.0),
                    corrVArcMin = parts[16].toDouble().coerceIn(-60.0, 60.0),
                    corrDArcMin = parts[17].toDouble().coerceIn(-60.0, 60.0)
                )

                parts.size == 32 && parts[0] == SERIAL_PREFIX_V1 -> ManualAlmanacInputs(
                    bodyId = sight.bodyId,
                    bodyName = sight.bodyName,
                    limb = ObservedLimb.fromCode(parts[1]),
                    useStarSha = parts[16] == "1",
                    shaDeg = parts[17].toInt().coerceIn(0, 360),
                    shaMin = parts[18].toDouble().coerceIn(0.0, 60.0),
                    ghaAriesDeg = parts[19].toInt().coerceIn(0, 360),
                    ghaAriesMin = parts[20].toDouble().coerceIn(0.0, 60.0),
                    ghaTableDeg = parts[21].toInt().coerceIn(0, 360),
                    ghaTableMin = parts[22].toDouble().coerceIn(0.0, 60.0),
                    vArcMin = parts[23].toDouble().coerceIn(-60.0, 60.0),
                    decIsSouth = parts[24] == "S",
                    decTableAbsDeg = parts[25].toInt().coerceIn(0, 90),
                    decTableMin = parts[26].toDouble().coerceIn(0.0, 60.0),
                    dArcMin = parts[27].toDouble().coerceIn(-60.0, 60.0),
                    corrGhaDeg = parts[28].toInt().coerceIn(0, 360),
                    corrGhaMin = parts[29].toDouble().coerceIn(0.0, 60.0),
                    corrVArcMin = parts[30].toDouble().coerceIn(-60.0, 60.0),
                    corrDArcMin = parts[31].toDouble().coerceIn(-60.0, 60.0)
                )

                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}
