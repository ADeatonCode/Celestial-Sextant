package com.example.data

import android.content.Context
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Date
import java.util.UUID

data class OfflineSyncResult(
    val uploadedFixes: Int,
    val uploadedSights: Int,
    val failedSights: Int
)

/**
 * On-device persistent store for offline / no-login usage.
 * Saves Fix Sessions and Sights atomically to a JSON file in app-private storage
 * so the sextant, Almanac, Lunars, and sight logbook work fully without internet.
 */
class LocalOfflineSightStore(
    private val storageFile: File
) : SightLogStore {

    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, FILE_NAME)
    )

    private val mutex = Mutex()
    private val _fixes = MutableStateFlow<List<FixSessionRecord>>(emptyList())
    private val _sights = MutableStateFlow<List<SightRecord>>(emptyList())

    init {
        loadFromDiskBlocking()
    }

    val pendingCountsFlow: Flow<Pair<Int, Int>> = _fixes.asStateFlow().let { fixesFlow ->
        kotlinx.coroutines.flow.combine(fixesFlow, _sights.asStateFlow()) { fixes, sights ->
            fixes.size to sights.size
        }
    }

    override fun observeFixSessions(userId: String): Flow<List<FixSessionRecord>> =
        _fixes.asStateFlow().map { list ->
            list.sortedByDescending { it.createdAt?.seconds ?: 0L }
        }

    override suspend fun createFixSession(session: FixSessionRecord): Result<String> = mutex.withLock {
        runCatching {
            val id = "local_fix_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val now = Timestamp(Date())
            val record = session.copy(
                id = id,
                userId = OFFLINE_USER_ID,
                name = session.name.trim().take(80).ifBlank { "Celestial Fix" },
                notes = session.notes.trim().take(300),
                speedKnots = session.speedKnots.coerceIn(0.0, 60.0),
                trueCourseDeg = sanitizeFirestoreAngleDeg(session.trueCourseDeg),
                assumedLatDeg = sanitizeFirestoreDouble(session.assumedLatDeg, -90.0, 90.0),
                assumedLonDeg = sanitizeFirestoreDouble(session.assumedLonDeg, -180.0, 180.0),
                createdAt = now,
                updatedAt = now
            )
            _fixes.value = listOf(record) + _fixes.value
            persistLocked()
            id
        }
    }

    override suspend fun updateFixSession(
        fixId: String,
        name: String,
        runningFix: Boolean,
        speedKnots: Double,
        trueCourseDeg: Double,
        assumedLatDeg: Double,
        assumedLonDeg: Double,
        notes: String
    ): Result<Unit> = mutex.withLock {
        runCatching {
            val now = Timestamp(Date())
            _fixes.value = _fixes.value.map { fix ->
                if (fix.id == fixId) {
                    fix.copy(
                        name = name.trim().take(80).ifBlank { "Celestial Fix" },
                        runningFix = runningFix,
                        speedKnots = speedKnots.coerceIn(0.0, 60.0),
                        trueCourseDeg = sanitizeFirestoreAngleDeg(trueCourseDeg),
                        assumedLatDeg = sanitizeFirestoreDouble(assumedLatDeg, -90.0, 90.0),
                        assumedLonDeg = sanitizeFirestoreDouble(assumedLonDeg, -180.0, 180.0),
                        notes = notes.trim().take(300),
                        updatedAt = now
                    )
                } else {
                    fix
                }
            }
            persistLocked()
        }
    }

    override suspend fun deleteFixSession(fixId: String): Result<Unit> = mutex.withLock {
        runCatching {
            _fixes.value = _fixes.value.filterNot { it.id == fixId }
            _sights.value = _sights.value.map { sight ->
                if (sight.fixId == fixId) sight.copy(fixId = "") else sight
            }
            persistLocked()
        }
    }

    override fun observeSights(userId: String): Flow<List<SightRecord>> =
        _sights.asStateFlow().map { list ->
            list.sortedByDescending { it.observedAtEpochMs }
        }

    override suspend fun saveSight(sight: SightRecord): Result<String> =
        saveSightWithStatus(sight).map { it.id }

    override suspend fun saveSightWithStatus(sight: SightRecord): Result<SaveSightStatus> =
        writeSightInternal(sight, replaceSightId = null)

    override suspend fun replaceSightWithStatus(previousSightId: String, sight: SightRecord): Result<SaveSightStatus> =
        writeSightInternal(sight, replaceSightId = previousSightId.takeIf { it.isNotBlank() })

    private suspend fun writeSightInternal(sight: SightRecord, replaceSightId: String?): Result<SaveSightStatus> =
        mutex.withLock {
            runCatching {
                val id = "local_sight_${UUID.randomUUID().toString().replace("-", "").take(16)}"
                val now = Timestamp(Date())
                val record = sight.copy(
                    id = id,
                    userId = OFFLINE_USER_ID,
                    bodyId = sight.bodyId.trim().take(40).ifBlank { "SUN" },
                    bodyName = sight.bodyName.trim().take(60).ifBlank { "Sun" },
                    limb = when (sight.limb.uppercase()) {
                        "LOWER", "UPPER", "CENTER" -> sight.limb.uppercase()
                        else -> "LOWER"
                    },
                    almanacStandard = when (sight.almanacStandard.uppercase()) {
                        "USNO", "IMCCE" -> sight.almanacStandard.uppercase()
                        else -> "USNO"
                    },
                    observedAtEpochMs = if (sight.observedAtEpochMs > 0L) sight.observedAtEpochMs else System.currentTimeMillis(),
                    sextantAltDeg = sanitizeFirestoreDouble(sight.sextantAltDeg, -10.0, 95.0),
                    observedAltDeg = sanitizeFirestoreDouble(sight.observedAltDeg, -10.0, 95.0),
                    azimuthDeg = sanitizeFirestoreAngleDeg(sight.azimuthDeg),
                    phoneLat = sanitizeFirestoreDouble(sight.phoneLat, -90.0, 90.0),
                    phoneLon = sanitizeFirestoreDouble(sight.phoneLon, -180.0, 180.0),
                    ghaDeg = sanitizeFirestoreAngleDeg(sight.ghaDeg),
                    decDeg = sanitizeFirestoreDouble(sight.decDeg, -90.0, 90.0),
                    dampingTauSec = sanitizeFirestoreDouble(sight.dampingTauSec, 0.05, 10.0, 1.2),
                    jitterArcMin = sanitizeFirestoreDouble(sight.jitterArcMin, 0.0, 1000.0),
                    notes = sight.notes.trim().take(200),
                    createdAt = now,
                    updatedAt = now
                )
                val base = if (replaceSightId != null) {
                    _sights.value.filterNot { it.id == replaceSightId }
                } else {
                    _sights.value
                }
                _sights.value = (listOf(record) + base).sortedByDescending { it.observedAtEpochMs }
                persistLocked()
                SaveSightStatus(id = id, syncedToServer = false)
            }
        }

    override suspend fun toggleIncludedInFix(sightId: String, includedInFix: Boolean): Result<Unit> =
        updateSight(sightId) { it.copy(includedInFix = includedInFix) }

    override suspend fun assignSightToFix(sightId: String, fixId: String): Result<Unit> =
        updateSight(sightId) { it.copy(fixId = fixId) }

    override suspend fun updateSightNotes(sightId: String, notes: String): Result<Unit> =
        updateSight(sightId) { it.copy(notes = notes.trim().take(200)) }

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
    ): Result<Unit> = updateSight(sightId) { s ->
        s.copy(
            bodyId = bodyId.trim().take(40).ifBlank { "SUN" },
            bodyName = bodyName.trim().take(60).ifBlank { "Sun" },
            limb = when (limb.uppercase()) {
                "LOWER", "UPPER", "CENTER" -> limb.uppercase()
                else -> "CENTER"
            },
            observedAltDeg = observedAltDeg.coerceIn(-10.0, 95.0),
            ghaDeg = sanitizeFirestoreAngleDeg(ghaDeg),
            decDeg = decDeg.coerceIn(-90.0, 90.0),
            azimuthDeg = azimuthDeg?.let { sanitizeFirestoreAngleDeg(it) } ?: s.azimuthDeg,
            includedInFix = includedInFix ?: s.includedInFix,
            notes = notes?.trim()?.take(200) ?: s.notes
        )
    }

    override suspend fun updateSightManualAlmanac(
        sightId: String,
        bodyId: String,
        bodyName: String,
        limb: String,
        ghaDeg: Double,
        decDeg: Double,
        manualAlmanac: String,
        azimuthDeg: Double?
    ): Result<Unit> = updateSight(sightId) { s ->
        s.copy(
            bodyId = bodyId.trim().take(40).ifBlank { "SUN" },
            bodyName = bodyName.trim().take(60).ifBlank { "Sun" },
            limb = when (limb.uppercase()) {
                "LOWER", "UPPER", "CENTER" -> limb.uppercase()
                else -> "CENTER"
            },
            ghaDeg = sanitizeFirestoreAngleDeg(ghaDeg),
            decDeg = decDeg.coerceIn(-90.0, 90.0),
            manualAlmanac = manualAlmanac.trim().take(600),
            azimuthDeg = azimuthDeg?.let { sanitizeFirestoreAngleDeg(it) } ?: s.azimuthDeg
        )
    }

    override suspend fun deleteSight(sightId: String): Result<Unit> = mutex.withLock {
        runCatching {
            _sights.value = _sights.value.filterNot { it.id == sightId }
            persistLocked()
        }
    }

    private suspend fun updateSight(sightId: String, transform: (SightRecord) -> SightRecord): Result<Unit> =
        mutex.withLock {
            runCatching {
                val now = Timestamp(Date())
                _sights.value = _sights.value.map { s ->
                    if (s.id == sightId) transform(s).copy(updatedAt = now) else s
                }
                persistLocked()
            }
        }

    /**
     * Uploads any locally stored offline Fix Sessions and Sights into the signed-in user's
     * Cloud Firestore account, remapping local fix IDs to new cloud IDs. Removes only the
     * records that upload successfully so nothing is ever lost or duplicated.
     */
    suspend fun syncToCloud(cloudRepo: SightRepository): OfflineSyncResult {
        val (localFixes, localSights) = mutex.withLock {
            _fixes.value.toList() to _sights.value.toList()
        }
        val fixIdMap = mutableMapOf<String, String>()
        val syncedFixIds = mutableSetOf<String>()
        var uploadedFixes = 0
        for (fix in localFixes) {
            val res = cloudRepo.createFixSession(fix)
            val newId = res.getOrNull()
            if (newId != null) {
                fixIdMap[fix.id] = newId
                syncedFixIds += fix.id
                uploadedFixes++
            }
        }

        val syncedSightIds = mutableSetOf<String>()
        var uploadedSights = 0
        var failedSights = 0
        for (sight in localSights) {
            val remappedFixId = when {
                sight.fixId.isBlank() -> ""
                sight.fixId in fixIdMap -> fixIdMap.getValue(sight.fixId)
                else -> {
                    failedSights++
                    continue
                }
            }
            val status = cloudRepo.saveSightWithStatus(sight.copy(fixId = remappedFixId)).getOrNull()
            if (status != null) {
                syncedSightIds += sight.id
                uploadedSights++
            } else {
                failedSights++
            }
        }

        if (syncedFixIds.isNotEmpty() || syncedSightIds.isNotEmpty()) {
            mutex.withLock {
                // Only drop a local fix once all sights referencing it have synced.
                val remainingSights = _sights.value.filterNot { it.id in syncedSightIds }
                val referencedFixIds = remainingSights.map { it.fixId }.toSet()
                _sights.value = remainingSights
                _fixes.value = _fixes.value.filterNot { it.id in syncedFixIds && it.id !in referencedFixIds }
                persistLocked()
            }
        }
        return OfflineSyncResult(
            uploadedFixes = uploadedFixes,
            uploadedSights = uploadedSights,
            failedSights = failedSights
        )
    }

    private fun loadFromDiskBlocking() {
        runCatching {
            if (!storageFile.exists()) return
            val raw = storageFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return
            val root = JSONObject(raw)
            val fixesArr = root.optJSONArray("fixes") ?: JSONArray()
            val sightsArr = root.optJSONArray("sights") ?: JSONArray()
            val loadedFixes = buildList {
                for (i in 0 until fixesArr.length()) {
                    add(jsonToFix(fixesArr.getJSONObject(i)))
                }
            }
            val loadedSights = buildList {
                for (i in 0 until sightsArr.length()) {
                    add(jsonToSight(sightsArr.getJSONObject(i)))
                }
            }
            _fixes.value = loadedFixes
            _sights.value = loadedSights
        }
    }

    private suspend fun persistLocked() = withContext(Dispatchers.IO) {
        val root = JSONObject().apply {
            put("version", 1)
            put("fixes", JSONArray().apply { _fixes.value.forEach { put(fixToJson(it)) } })
            put("sights", JSONArray().apply { _sights.value.forEach { put(sightToJson(it)) } })
        }
        storageFile.parentFile?.mkdirs()
        val tmpFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
        tmpFile.writeText(root.toString(), Charsets.UTF_8)
        if (!tmpFile.renameTo(storageFile)) {
            storageFile.writeText(root.toString(), Charsets.UTF_8)
            tmpFile.delete()
        }
    }

    private fun fixToJson(f: FixSessionRecord): JSONObject = JSONObject().apply {
        put("id", f.id)
        put("userId", f.userId)
        put("name", f.name)
        put("runningFix", f.runningFix)
        put("speedKnots", f.speedKnots)
        put("trueCourseDeg", f.trueCourseDeg)
        put("assumedLatDeg", f.assumedLatDeg)
        put("assumedLonDeg", f.assumedLonDeg)
        put("notes", f.notes)
        put("createdAtSec", f.createdAt?.seconds ?: 0L)
        put("updatedAtSec", f.updatedAt?.seconds ?: 0L)
    }

    private fun jsonToFix(o: JSONObject): FixSessionRecord = FixSessionRecord(
        id = o.optString("id", ""),
        userId = o.optString("userId", OFFLINE_USER_ID),
        name = o.optString("name", "Celestial Fix"),
        runningFix = o.optBoolean("runningFix", false),
        speedKnots = o.optDouble("speedKnots", 0.0),
        trueCourseDeg = o.optDouble("trueCourseDeg", 0.0),
        assumedLatDeg = o.optDouble("assumedLatDeg", 37.7749),
        assumedLonDeg = o.optDouble("assumedLonDeg", -122.4194),
        notes = o.optString("notes", ""),
        createdAt = o.optLong("createdAtSec", 0L).takeIf { it > 0L }?.let { Timestamp(it, 0) },
        updatedAt = o.optLong("updatedAtSec", 0L).takeIf { it > 0L }?.let { Timestamp(it, 0) }
    )

    private fun sightToJson(s: SightRecord): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("userId", s.userId)
        put("fixId", s.fixId)
        put("bodyId", s.bodyId)
        put("bodyName", s.bodyName)
        put("limb", s.limb)
        put("almanacStandard", s.almanacStandard)
        put("observedAtEpochMs", s.observedAtEpochMs)
        put("sextantAltDeg", s.sextantAltDeg)
        put("observedAltDeg", s.observedAltDeg)
        put("azimuthDeg", s.azimuthDeg)
        put("phoneLat", s.phoneLat)
        put("phoneLon", s.phoneLon)
        put("phoneLocationAvailable", s.phoneLocationAvailable)
        put("ghaDeg", s.ghaDeg)
        put("decDeg", s.decDeg)
        put("dampingTauSec", s.dampingTauSec)
        put("jitterArcMin", s.jitterArcMin)
        put("includedInFix", s.includedInFix)
        put("notes", s.notes)
        put("manualAlmanac", s.manualAlmanac)
        put("captureMode", s.captureMode)
        put("confidenceTier", s.confidenceTier)
        s.thetaADeg?.let { put("thetaADeg", it) }
        s.thetaBDeg?.let { put("thetaBDeg", it) }
        s.thetaAPrimeDeg?.let { put("thetaAPrimeDeg", it) }
        s.deltaFlipArcMin?.let { put("deltaFlipArcMin", it) }
        s.driftAAArcMin?.let { put("driftAAArcMin", it) }
        s.sigmaArcMin?.let { put("sigmaArcMin", it) }
        s.quietSamples?.let { put("quietSamples", it) }
        s.tMidEpochMs?.let { put("tMidEpochMs", it) }
        put("createdAtSec", s.createdAt?.seconds ?: 0L)
        put("updatedAtSec", s.updatedAt?.seconds ?: 0L)
    }

    private fun jsonToSight(o: JSONObject): SightRecord = SightRecord(
        id = o.optString("id", ""),
        userId = o.optString("userId", OFFLINE_USER_ID),
        fixId = o.optString("fixId", ""),
        bodyId = o.optString("bodyId", "SUN"),
        bodyName = o.optString("bodyName", "Sun"),
        limb = o.optString("limb", "LOWER"),
        almanacStandard = o.optString("almanacStandard", "USNO"),
        observedAtEpochMs = o.optLong("observedAtEpochMs", 0L),
        sextantAltDeg = o.optDouble("sextantAltDeg", 0.0),
        observedAltDeg = o.optDouble("observedAltDeg", 0.0),
        azimuthDeg = o.optDouble("azimuthDeg", 0.0),
        phoneLat = o.optDouble("phoneLat", 0.0),
        phoneLon = o.optDouble("phoneLon", 0.0),
        phoneLocationAvailable = o.optBoolean("phoneLocationAvailable", false),
        ghaDeg = o.optDouble("ghaDeg", 0.0),
        decDeg = o.optDouble("decDeg", 0.0),
        dampingTauSec = o.optDouble("dampingTauSec", 1.2),
        jitterArcMin = o.optDouble("jitterArcMin", 0.0),
        includedInFix = o.optBoolean("includedInFix", true),
        notes = o.optString("notes", ""),
        manualAlmanac = o.optString("manualAlmanac", ""),
        captureMode = o.optString("captureMode", ""),
        confidenceTier = o.optString("confidenceTier", ""),
        thetaADeg = o.optNullableDouble("thetaADeg"),
        thetaBDeg = o.optNullableDouble("thetaBDeg"),
        thetaAPrimeDeg = o.optNullableDouble("thetaAPrimeDeg"),
        deltaFlipArcMin = o.optNullableDouble("deltaFlipArcMin"),
        driftAAArcMin = o.optNullableDouble("driftAAArcMin"),
        sigmaArcMin = o.optNullableDouble("sigmaArcMin"),
        quietSamples = if (o.has("quietSamples") && !o.isNull("quietSamples")) o.optInt("quietSamples") else null,
        tMidEpochMs = if (o.has("tMidEpochMs") && !o.isNull("tMidEpochMs")) o.optLong("tMidEpochMs") else null,
        createdAt = o.optLong("createdAtSec", 0L).takeIf { it > 0L }?.let { Timestamp(it, 0) },
        updatedAt = o.optLong("updatedAtSec", 0L).takeIf { it > 0L }?.let { Timestamp(it, 0) }
    )

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key).takeIf { it.isFinite() } else null

    companion object {
        const val OFFLINE_USER_ID = "offline_local"
        private const val FILE_NAME = "offline_sight_log.json"
    }
}
