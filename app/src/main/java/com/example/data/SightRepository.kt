package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Handles talking to the cloud database (Firestore) to save, load, update, and delete
 * your Fix Sessions and sights. Everything stays inside your own Google account folder.
 */
class SightRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : SightLogStore {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    // Double-checks that someone is signed in before we touch any cloud data.
    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing the sight logbook.")
        }
        return uid
    }

    // Trims extra spaces and only keeps safe letters/numbers for a Fix Session ID.
    private fun sanitizeFixId(raw: String): String {
        val cleaned = raw.trim().take(128)
        return if (cleaned.matches(VALID_FIX_ID_REGEX)) cleaned else ""
    }

    // Watches your list of Fix Sessions in real time so screen updates happen automatically.
    override fun observeFixSessions(userId: String): Flow<List<FixSessionRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch for fix session observation." }
        val path = "users/$uid/fixes"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("fixes")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FixSessionRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // Creates a brand-new Fix Session card in your cloud folder.
    override suspend fun createFixSession(session: FixSessionRecord): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fixes"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("fixes").document()
            docPath = docRef.path

            val sanitizedName = session.name.trim().take(80).ifBlank { "Celestial Fix" }
            val sanitizedNotes = session.notes.trim().take(300)
            val normCourse = ((session.trueCourseDeg % 360.0) + 360.0) % 360.0

            // Exact 1:1 field match with firestore.rules (NO "id" field!)
            val payload = mapOf(
                "userId" to uid,
                "name" to sanitizedName,
                "runningFix" to session.runningFix,
                "speedKnots" to session.speedKnots.coerceIn(0.0, 60.0),
                "trueCourseDeg" to normCourse,
                "assumedLatDeg" to session.assumedLatDeg.coerceIn(-90.0, 90.0),
                "assumedLonDeg" to session.assumedLonDeg.coerceIn(-180.0, 180.0),
                "notes" to sanitizedNotes,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    // Updates the name, speed, course, guess location, or notes on a Fix Session.
    override suspend fun updateFixSession(
        fixId: String,
        name: String,
        runningFix: Boolean,
        speedKnots: Double,
        trueCourseDeg: Double,
        assumedLatDeg: Double,
        assumedLonDeg: Double,
        notes: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fixes/$fixId"
        return try {
            val uid = requireUserId()
            require(fixId.isNotBlank()) { "Fix ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("fixes").document(fixId)
            docPath = docRef.path

            val sanitizedName = name.trim().take(80).ifBlank { "Celestial Fix" }
            val sanitizedNotes = notes.trim().take(300)
            val normCourse = ((trueCourseDeg % 360.0) + 360.0) % 360.0

            docRef.update(
                mapOf(
                    "name" to sanitizedName,
                    "runningFix" to runningFix,
                    "speedKnots" to speedKnots.coerceIn(0.0, 60.0),
                    "trueCourseDeg" to normCourse,
                    "assumedLatDeg" to assumedLatDeg.coerceIn(-90.0, 90.0),
                    "assumedLonDeg" to assumedLonDeg.coerceIn(-180.0, 180.0),
                    "notes" to sanitizedNotes,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteFixSession(fixId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fixes/$fixId"
        return try {
            val uid = requireUserId()
            require(fixId.isNotBlank()) { "Fix ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("fixes").document(fixId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override fun observeSights(userId: String): Flow<List<SightRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch for sight observation." }
        val path = "users/$uid/sights"
        emitAll(
            db.collection("users")
                .document(uid)
                .collection("sights")
                .orderBy("observedAtEpochMs", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SightRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // Saves one new star, planet, Moon, or Sun sight into your cloud logbook.
    // Guards against non-finite values and avoids hanging indefinitely when offline outdoors.
    override suspend fun saveSight(sight: SightRecord): Result<String> =
        saveSightWithStatus(sight).map { it.id }

    override suspend fun saveSightWithStatus(sight: SightRecord): Result<SaveSightStatus> =
        writeSightInternal(sight = sight, replaceSightId = null)

    // Atomically replaces an earlier sight document with its updated 2- or 3-sight rolling average.
    // Using batch(delete + create) preserves the exact mean UTC observedAtEpochMs & jitterArcMin
    // while matching existing firestore.rules strictly and working atomically offline.
    override suspend fun replaceSightWithStatus(previousSightId: String, sight: SightRecord): Result<SaveSightStatus> =
        writeSightInternal(sight = sight, replaceSightId = previousSightId.takeIf { it.isNotBlank() })

    private suspend fun writeSightInternal(sight: SightRecord, replaceSightId: String?): Result<SaveSightStatus> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("sights")
            val docRef = colRef.document()
            docPath = docRef.path

            val sanitizedFixId = sanitizeFixId(sight.fixId)
            val sanitizedBodyId = sight.bodyId.trim().take(40).ifBlank { "SUN" }
            val sanitizedBodyName = sight.bodyName.trim().take(60).ifBlank { "Sun" }
            val sanitizedLimb = when (sight.limb.uppercase()) {
                "LOWER", "UPPER", "CENTER" -> sight.limb.uppercase()
                else -> "LOWER"
            }
            val sanitizedAlmanac = when (sight.almanacStandard.uppercase()) {
                "USNO", "IMCCE" -> sight.almanacStandard.uppercase()
                else -> "USNO"
            }
            val sanitizedNotes = sight.notes.trim().take(200)
            val epochMs = if (sight.observedAtEpochMs > 0L) sight.observedAtEpochMs else System.currentTimeMillis()

            // Exact 1:1 field match with firestore.rules (NO "id" field!)
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "fixId" to sanitizedFixId,
                "bodyId" to sanitizedBodyId,
                "bodyName" to sanitizedBodyName,
                "limb" to sanitizedLimb,
                "almanacStandard" to sanitizedAlmanac,
                "observedAtEpochMs" to epochMs,
                "sextantAltDeg" to sanitizeFirestoreDouble(sight.sextantAltDeg, -10.0, 95.0),
                "observedAltDeg" to sanitizeFirestoreDouble(sight.observedAltDeg, -10.0, 95.0),
                "azimuthDeg" to sanitizeFirestoreAngleDeg(sight.azimuthDeg),
                "phoneLat" to sanitizeFirestoreDouble(sight.phoneLat, -90.0, 90.0),
                "phoneLon" to sanitizeFirestoreDouble(sight.phoneLon, -180.0, 180.0),
                "phoneLocationAvailable" to sight.phoneLocationAvailable,
                "ghaDeg" to sanitizeFirestoreAngleDeg(sight.ghaDeg),
                "decDeg" to sanitizeFirestoreDouble(sight.decDeg, -90.0, 90.0),
                "dampingTauSec" to sanitizeFirestoreDouble(sight.dampingTauSec, 0.05, 10.0, 1.2),
                "jitterArcMin" to sanitizeFirestoreDouble(sight.jitterArcMin, 0.0, 1000.0),
                "includedInFix" to sight.includedInFix,
                "notes" to sanitizedNotes,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            // Optional Lifeboat-Grade A–B–A telemetry fields (only written when populated).
            if (sight.captureMode in VALID_CAPTURE_MODES) {
                payload["captureMode"] = sight.captureMode
            }
            if (sight.confidenceTier in VALID_CONFIDENCE_TIERS) {
                payload["confidenceTier"] = sight.confidenceTier
            }
            sight.thetaADeg?.let { payload["thetaADeg"] = sanitizeFirestoreDouble(it, -90.0, 95.0) }
            sight.thetaBDeg?.let { payload["thetaBDeg"] = sanitizeFirestoreDouble(it, -90.0, 95.0) }
            sight.thetaAPrimeDeg?.let { payload["thetaAPrimeDeg"] = sanitizeFirestoreDouble(it, -90.0, 95.0) }
            sight.deltaFlipArcMin?.let { payload["deltaFlipArcMin"] = sanitizeFirestoreDouble(it, -5400.0, 5400.0) }
            sight.driftAAArcMin?.let { payload["driftAAArcMin"] = sanitizeFirestoreDouble(it, -5400.0, 5400.0) }
            sight.sigmaArcMin?.let { payload["sigmaArcMin"] = sanitizeFirestoreDouble(it, 0.0, 5400.0) }
            sight.quietSamples?.let { payload["quietSamples"] = it.coerceIn(0, 1000) }
            sight.tMidEpochMs?.takeIf { it > 0L }?.let { payload["tMidEpochMs"] = it }
            // Writes queue locally immediately; time out waiting for server ACK when offline outdoors.
            val acked = kotlinx.coroutines.withTimeoutOrNull(SAVE_ACK_TIMEOUT_MS) {
                if (replaceSightId != null) {
                    val batch = db.batch()
                    batch.delete(colRef.document(replaceSightId))
                    batch.set(docRef, payload)
                    batch.commit().await()
                } else {
                    docRef.set(payload).await()
                }
                true
            } ?: false
            Result.success(SaveSightStatus(id = docRef.id, syncedToServer = acked))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (replaceSightId != null) OperationType.WRITE else OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    // Turns the checkbox on or off for whether a sight counts toward solving your fix.
    override suspend fun toggleIncludedInFix(sightId: String, includedInFix: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights/$sightId"
        return try {
            val uid = requireUserId()
            require(sightId.isNotBlank()) { "Sight ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("sights").document(sightId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "includedInFix" to includedInFix,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // Moves a sight into a different Fix Session folder.
    override suspend fun assignSightToFix(sightId: String, fixId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights/$sightId"
        return try {
            val uid = requireUserId()
            require(sightId.isNotBlank()) { "Sight ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("sights").document(sightId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "fixId" to sanitizeFixId(fixId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // Saves your typed notes on a sight.
    override suspend fun updateSightNotes(sightId: String, notes: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights/$sightId"
        return try {
            val uid = requireUserId()
            require(sightId.isNotBlank()) { "Sight ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("sights").document(sightId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "notes" to notes.trim().take(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // Fixes a sight if you accidentally shot it under the wrong star or planet name.
    override suspend fun reassignSightBody(
        sightId: String,
        bodyId: String,
        bodyName: String,
        limb: String,
        observedAltDeg: Double,
        ghaDeg: Double,
        decDeg: Double,
        azimuthDeg: Double?,
        includedInFix: Boolean?,
        notes: String?
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights/$sightId"
        return try {
            val uid = requireUserId()
            require(sightId.isNotBlank()) { "Sight ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("sights").document(sightId)
            docPath = docRef.path
            val sanitizedLimb = when (limb.uppercase()) {
                "LOWER", "UPPER", "CENTER" -> limb.uppercase()
                else -> "CENTER"
            }
            val updates = mutableMapOf<String, Any>(
                "bodyId" to bodyId.trim().take(40).ifBlank { "SUN" },
                "bodyName" to bodyName.trim().take(60).ifBlank { "Sun" },
                "limb" to sanitizedLimb,
                "observedAltDeg" to observedAltDeg.coerceIn(-10.0, 95.0),
                "ghaDeg" to ((ghaDeg % 360.0) + 360.0) % 360.0,
                "decDeg" to decDeg.coerceIn(-90.0, 90.0),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (azimuthDeg != null) {
                updates["azimuthDeg"] = ((azimuthDeg % 360.0) + 360.0) % 360.0
            }
            if (includedInFix != null) {
                updates["includedInFix"] = includedInFix
            }
            if (notes != null) {
                updates["notes"] = notes.trim().take(200)
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // Saves body name, paper-Almanac numbers, and updated calculated Zn (leaves Ha, Ho, GPS, and UTC untouched).
    override suspend fun updateSightManualAlmanac(
        sightId: String,
        bodyId: String,
        bodyName: String,
        limb: String,
        ghaDeg: Double,
        decDeg: Double,
        manualAlmanac: String,
        azimuthDeg: Double?
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights/$sightId"
        return try {
            val uid = requireUserId()
            require(sightId.isNotBlank()) { "Sight ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("sights").document(sightId)
            docPath = docRef.path
            val sanitizedLimb = when (limb.uppercase()) {
                "LOWER", "UPPER", "CENTER" -> limb.uppercase()
                else -> "CENTER"
            }
            val updates = mutableMapOf<String, Any>(
                "bodyId" to bodyId.trim().take(40).ifBlank { "SUN" },
                "bodyName" to bodyName.trim().take(60).ifBlank { "Sun" },
                "limb" to sanitizedLimb,
                "ghaDeg" to ((ghaDeg % 360.0) + 360.0) % 360.0,
                "decDeg" to decDeg.coerceIn(-90.0, 90.0),
                "manualAlmanac" to manualAlmanac.trim().take(600),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (azimuthDeg != null) {
                updates["azimuthDeg"] = ((azimuthDeg % 360.0) + 360.0) % 360.0
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // Erases a single sight forever from your cloud logbook.
    override suspend fun deleteSight(sightId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights/$sightId"
        return try {
            val uid = requireUserId()
            require(sightId.isNotBlank()) { "Sight ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("sights").document(sightId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private companion object {
        val VALID_FIX_ID_REGEX = Regex("^$|^[a-zA-Z0-9_\\-]+$")
        val VALID_CAPTURE_MODES = setOf("ABA", "SINGLE", "MANUAL")
        val VALID_CONFIDENCE_TIERS = setOf("HIGH", "MEDIUM", "LOW")
        const val SAVE_ACK_TIMEOUT_MS = 8_000L
    }
}

data class SaveSightStatus(
    val id: String,
    val syncedToServer: Boolean
)

internal fun sanitizeFirestoreDouble(
    value: Double,
    min: Double,
    max: Double,
    fallback: Double = 0.0
): Double = (if (value.isFinite()) value else fallback).coerceIn(min, max)

internal fun sanitizeFirestoreAngleDeg(value: Double): Double {
    if (!value.isFinite()) return 0.0
    return ((value % 360.0) + 360.0) % 360.0
}
