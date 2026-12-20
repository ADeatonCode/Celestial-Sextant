package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Holds info for one named "Fix Session" (a group of star or sun sights used together
 * to find your spot on Earth). Saved privately in your Google cloud folder.
 *
 * It also remembers if your boat was parked (stationary) or moving (running fix),
 * plus your speed, direction, and best-guess starting spot.
 */
@Keep
@IgnoreExtraProperties
data class FixSessionRecord(
    @DocumentId val id: String = "",          // Unique ID name made by the cloud.
    val userId: String = "",                  // Which Google account owns this fix.
    val name: String = "Fix #1",              // Friendly name like "Morning Sun Run".
    val runningFix: Boolean = false,          // True if the boat was moving between sights.
    val speedKnots: Double = 0.0,             // How fast the boat is moving (in knots).
    val trueCourseDeg: Double = 0.0,          // Direction the boat is heading (0 to 360 degrees).
    val assumedLatDeg: Double = 37.7749,      // Best-guess latitude (north/south).
    val assumedLonDeg: Double = -122.4194,    // Best-guess longitude (east/west).
    val notes: String = "",                   // Extra notes you want to remember.
    @ServerTimestamp val createdAt: Timestamp? = null, // When this fix was first saved.
    @ServerTimestamp val updatedAt: Timestamp? = null  // When this fix was last changed.
)
