package com.example.navigation

/**
 * Display-only limb labels. Camera Sun/Moon sights show LL or UL.
 * Hand-logged sights show LL, UL, or CTR. Stars and planets show nothing.
 * Missing or unknown limb data shows a dash and never throws.
 */
object LimbDisplay {
    fun shortLabel(limbCode: String?): String? {
        return when (limbCode?.trim()?.uppercase()) {
            "LOWER", "LL" -> "LL"
            "UPPER", "UL" -> "UL"
            "CENTER", "CTR" -> "CTR"
            else -> null
        }
    }

    fun liveSightLabel(
        hasDiskLimb: Boolean,
        chosenLimbCode: String?,
        lockedLimbCode: String? = null,
        abaInProgress: Boolean = false
    ): String? {
        if (!hasDiskLimb) return null
        val locked = shortLabel(lockedLimbCode)
        if (abaInProgress && (locked == "LL" || locked == "UL")) return locked
        val chosen = shortLabel(chosenLimbCode)
        return if (chosen == "LL" || chosen == "UL") chosen else null
    }

    fun abaPromptSuffix(limbLabel: String?): String {
        return if (limbLabel == "LL" || limbLabel == "UL") " • $limbLabel" else ""
    }

    fun savedSightLabel(
        bodyId: String?,
        limbCode: String?,
        captureMode: String? = null
    ): String? {
        val disk = bodyId.equals("SUN", ignoreCase = true) || bodyId.equals("MOON", ignoreCase = true)
        if (!disk) return null
        val label = shortLabel(limbCode)
        if (label != null) return label
        return "—"
    }

    fun bodyTitle(bodyName: String, bodyId: String?, limbCode: String?, captureMode: String? = null): String {
        val limb = savedSightLabel(bodyId, limbCode, captureMode)
        return if (limb == null) bodyName else "$bodyName $limb"
    }
}
