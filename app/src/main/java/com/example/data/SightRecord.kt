package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Holds everything saved for one single sighting of the Sun, Moon, planet, or star.
 * Each sight is stored privately under your Google account in the cloud.
 */
@Keep
@IgnoreExtraProperties
data class SightRecord(
    @DocumentId val id: String = "",                // Unique ID name made by the cloud.
    val userId: String = "",                        // Which Google account owns this sight.
    val fixId: String = "",                         // Which Fix Session folder this sight belongs to.
    val bodyId: String = "SUN",                     // Short code name like "SUN" or "JUPITER".
    val bodyName: String = "Sun",                   // Friendly name shown on screen.
    val limb: String = "LOWER",                     // Bottom edge (LOWER), top edge (UPPER), or CENTER.
    val almanacStandard: String = "USNO",           // Which star book rules we used (USNO or IMCCE).
    val observedAtEpochMs: Long = 0L,               // Exact UTC clock time when you took the sight.
    val sextantAltDeg: Double = 0.0,                // How high the phone measured it (Ha).
    val observedAltDeg: Double = 0.0,               // True height after air and size fixes (Ho).
    val azimuthDeg: Double = 0.0,                   // Calculated true azimuth toward the body (Zn, 0–360°).
    val phoneLat: Double = 0.0,                     // Phone GPS (or guess) latitude at capture time.
    val phoneLon: Double = 0.0,                     // Phone GPS (or guess) longitude at capture time.
    val phoneLocationAvailable: Boolean = false,    // True if real GPS was working when captured.
    val ghaDeg: Double = 0.0,                       // Almanac angle west of Greenwich (GHA).
    val decDeg: Double = 0.0,                       // Almanac angle north/south of equator (Dec).
    val dampingTauSec: Double = 1.2,                // How strongly shaking was smoothed out.
    val jitterArcMin: Double = 0.0,                 // How much your hand wobbled during capture.
    val includedInFix: Boolean = true,              // Checkbox: use this sight to solve the fix?
    val notes: String = "",                         // Any extra notes you typed.
    val manualAlmanac: String = "",                 // Saved paper-Almanac numbers if you edited them.
    // Optional Lifeboat-Grade A–B–A quality & diagnostic fields (null/empty on legacy sights).
    val captureMode: String = "",                   // "ABA", "SINGLE", or "MANUAL".
    val confidenceTier: String = "",                // "HIGH", "MEDIUM", or "LOW".
    val thetaADeg: Double? = null,                  // Shot A upright elevation (°).
    val thetaBDeg: Double? = null,                  // Shot B 180°-flipped elevation (°).
    val thetaAPrimeDeg: Double? = null,             // Shot A' return upright elevation (°).
    val deltaFlipArcMin: Double? = null,            // (θA - θB) / 2 in arcminutes.
    val driftAAArcMin: Double? = null,              // (θA' - θA) in arcminutes.
    val sigmaArcMin: Double? = null,                // Combined burst standard deviation σ (arcmin).
    val quietSamples: Int? = null,                  // Total surviving quiet burst samples.
    val tMidEpochMs: Long? = null,                  // Interpolated midpoint UTC timestamp (ms).
    @ServerTimestamp val createdAt: Timestamp? = null, // When this sight was first saved.
    @ServerTimestamp val updatedAt: Timestamp? = null  // When this sight was last changed.
)
