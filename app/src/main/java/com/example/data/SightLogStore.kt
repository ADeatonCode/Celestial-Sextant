package com.example.data

import kotlinx.coroutines.flow.Flow

/**
 * Common storage contract for both Cloud Firestore ([SightRepository]) and
 * on-device offline local storage ([LocalOfflineSightStore]).
 */
interface SightLogStore {
    fun observeFixSessions(userId: String): Flow<List<FixSessionRecord>>

    suspend fun createFixSession(session: FixSessionRecord): Result<String>

    suspend fun updateFixSession(
        fixId: String,
        name: String,
        runningFix: Boolean,
        speedKnots: Double,
        trueCourseDeg: Double,
        assumedLatDeg: Double,
        assumedLonDeg: Double,
        notes: String
    ): Result<Unit>

    suspend fun deleteFixSession(fixId: String): Result<Unit>

    fun observeSights(userId: String): Flow<List<SightRecord>>

    suspend fun saveSight(sight: SightRecord): Result<String>

    suspend fun saveSightWithStatus(sight: SightRecord): Result<SaveSightStatus>

    suspend fun replaceSightWithStatus(previousSightId: String, sight: SightRecord): Result<SaveSightStatus>

    suspend fun toggleIncludedInFix(sightId: String, includedInFix: Boolean): Result<Unit>

    suspend fun assignSightToFix(sightId: String, fixId: String): Result<Unit>

    suspend fun updateSightNotes(sightId: String, notes: String): Result<Unit>

    suspend fun reassignSightBody(
        sightId: String,
        bodyId: String,
        bodyName: String,
        limb: String,
        observedAltDeg: Double,
        ghaDeg: Double,
        decDeg: Double,
        azimuthDeg: Double? = null,
        includedInFix: Boolean? = null,
        notes: String? = null
    ): Result<Unit>

    suspend fun updateSightManualAlmanac(
        sightId: String,
        bodyId: String,
        bodyName: String,
        limb: String,
        ghaDeg: Double,
        decDeg: Double,
        manualAlmanac: String,
        azimuthDeg: Double? = null
    ): Result<Unit>

    suspend fun deleteSight(sightId: String): Result<Unit>
}
