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
 * Authenticated Firestore repository for the navigator's unlimited Fix Sessions
 * (/users/{uid}/fixes/{fixId}) and celestial sight logbook (/users/{uid}/sights/{sightId}).
 */
class SightRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("User must be signed in with Google before accessing the sight logbook.")
        }
        return uid
    }

    private fun sanitizeFixId(raw: String): String {
        val cleaned = raw.trim().take(128)
        return if (cleaned.matches(VALID_FIX_ID_REGEX)) cleaned else ""
    }

    fun observeFixSessions(userId: String): Flow<List<FixSessionRecord>> = flow {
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

    suspend fun createFixSession(session: FixSessionRecord): Result<String> {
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

    suspend fun updateFixSession(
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

    suspend fun deleteFixSession(fixId: String): Result<Unit> {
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

    fun observeSights(userId: String): Flow<List<SightRecord>> = flow {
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

    suspend fun saveSight(sight: SightRecord): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sights"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("sights").document()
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
            val payload = mapOf(
                "userId" to uid,
                "fixId" to sanitizedFixId,
                "bodyId" to sanitizedBodyId,
                "bodyName" to sanitizedBodyName,
                "limb" to sanitizedLimb,
                "almanacStandard" to sanitizedAlmanac,
                "observedAtEpochMs" to epochMs,
                "sextantAltDeg" to sight.sextantAltDeg.coerceIn(-10.0, 95.0),
                "observedAltDeg" to sight.observedAltDeg.coerceIn(-10.0, 95.0),
                "azimuthDeg" to ((sight.azimuthDeg % 360.0) + 360.0) % 360.0,
                "phoneLat" to sight.phoneLat.coerceIn(-90.0, 90.0),
                "phoneLon" to sight.phoneLon.coerceIn(-180.0, 180.0),
                "phoneLocationAvailable" to sight.phoneLocationAvailable,
                "ghaDeg" to ((sight.ghaDeg % 360.0) + 360.0) % 360.0,
                "decDeg" to sight.decDeg.coerceIn(-90.0, 90.0),
                "dampingTauSec" to sight.dampingTauSec.coerceIn(0.05, 10.0),
                "jitterArcMin" to sight.jitterArcMin.coerceIn(0.0, 1000.0),
                "includedInFix" to sight.includedInFix,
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

    suspend fun toggleIncludedInFix(sightId: String, includedInFix: Boolean): Result<Unit> {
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

    suspend fun assignSightToFix(sightId: String, fixId: String): Result<Unit> {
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

    suspend fun updateSightNotes(sightId: String, notes: String): Result<Unit> {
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

    suspend fun reassignSightBody(
        sightId: String,
        bodyId: String,
        bodyName: String,
        limb: String,
        observedAltDeg: Double,
        ghaDeg: Double,
        decDeg: Double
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
            docRef.update(
                mapOf(
                    "bodyId" to bodyId.trim().take(40).ifBlank { "SUN" },
                    "bodyName" to bodyName.trim().take(60).ifBlank { "Sun" },
                    "limb" to sanitizedLimb,
                    "observedAltDeg" to observedAltDeg.coerceIn(-10.0, 95.0),
                    "ghaDeg" to ((ghaDeg % 360.0) + 360.0) % 360.0,
                    "decDeg" to decDeg.coerceIn(-90.0, 90.0),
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

    suspend fun deleteSight(sightId: String): Result<Unit> {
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
    }
}
