package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Firestore document model for an unlimited named celestial navigation Fix Session
 * stored under: /users/{userId}/fixes/{fixId}
 *
 * Each Fix Session holds unlimited sights (via SightRecord.fixId == id) and stores
 * the vessel motion & assumed position parameters required by Farley's
 * "Celestial Navigation in a Teacup" stationary and running fix equations.
 *
 * NOTE: Boolean field uses `runningFix` (never `isRunningFix`) for exact Firestore POJO parity.
 */
@Keep
@IgnoreExtraProperties
data class FixSessionRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "Fix #1",
    val runningFix: Boolean = false,
    val speedKnots: Double = 0.0,
    val trueCourseDeg: Double = 0.0,
    val assumedLatDeg: Double = 37.7749,
    val assumedLonDeg: Double = -122.4194,
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
