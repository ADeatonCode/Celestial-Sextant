package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Firestore document model for a recorded sextant sight stored under:
 * /users/{userId}/sights/{sightId}
 *
 * Includes celestial body, sextant & observed altitude (Hs/Ho), azimuth (Az),
 * almanac standard (USNO/IMCCE) ephemeris (GHA/Dec), dampening telemetry,
 * and the phone's GPS latitude & longitude at the time of sight.
 */
@Keep
@IgnoreExtraProperties
data class SightRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fixId: String = "",
    val bodyId: String = "SUN",
    val bodyName: String = "Sun",
    val limb: String = "LOWER",
    val almanacStandard: String = "USNO",
    val observedAtEpochMs: Long = 0L,
    val sextantAltDeg: Double = 0.0,
    val observedAltDeg: Double = 0.0,
    val azimuthDeg: Double = 0.0,
    val phoneLat: Double = 0.0,
    val phoneLon: Double = 0.0,
    val phoneLocationAvailable: Boolean = false,
    val ghaDeg: Double = 0.0,
    val decDeg: Double = 0.0,
    val dampingTauSec: Double = 1.2,
    val jitterArcMin: Double = 0.0,
    val includedInFix: Boolean = true,
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
