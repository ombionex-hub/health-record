package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONArray
import org.json.JSONObject

enum class RecordCategory(val displayName: String, val shortLabel: String) {
    LAB_TEST("Lab Test", "Lab"),
    PRESCRIPTION("Prescription", "Rx"),
    DIAGNOSTIC_REPORT("Diagnostic Report", "Diagnostic"),
    IMAGING("Imaging & Scan", "Imaging"),
    VACCINATION("Vaccination", "Vaccine"),
    OTHER("Medical Note", "Other");

    companion object {
        fun fromRaw(raw: String?): RecordCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OTHER
    }
}

enum class RecordSource(val displayName: String) {
    MANUAL("Manual Entry"),
    WHATSAPP("WhatsApp"),
    GMAIL("Gmail"),
    FILES("Device Files"),
    GALLERY("Photos"),
    OTHER_APP("External App");

    companion object {
        fun fromRaw(raw: String?): RecordSource =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MANUAL
    }
}

enum class ImportSourceType(val displayName: String, val description: String) {
    WHATSAPP("WhatsApp Reports", "Fetch lab PDFs & prescriptions shared in WhatsApp folders"),
    GMAIL("Gmail & Email Attachments", "Import diagnostic reports saved from Gmail or Drive"),
    FILES("Device Documents", "Scan folders over multi-year timelines for PDFs & scans"),
    OTHER_APP("Share from Any App", "Use Android Share -> CareVault from any lab portal or app");

    companion object {
        fun fromRaw(raw: String?): ImportSourceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FILES
    }
}

enum class TimelineSortOption(val label: String) {
    NEWEST_FIRST("Newest first"),
    OLDEST_FIRST("Oldest first"),
    CATEGORY("By category"),
    PINNED_FIRST("Pinned first")
}

enum class TimelineRangeFilter(val label: String) {
    ALL_TIME("All timeline"),
    LAST_30_DAYS("30 days"),
    LAST_6_MONTHS("6 months"),
    LAST_YEAR("1 year"),
    MULTI_YEAR_ARCHIVE("Older (1y+)")
}

data class BiomarkerEntry(
    val name: String,
    val value: String,
    val unit: String = "",
    val referenceRange: String = "",
    val abnormal: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("value", value)
        put("unit", unit)
        put("referenceRange", referenceRange)
        put("abnormal", abnormal)
    }

    companion object {
        fun fromJson(obj: JSONObject): BiomarkerEntry = BiomarkerEntry(
            name = obj.optString("name", ""),
            value = obj.optString("value", ""),
            unit = obj.optString("unit", ""),
            referenceRange = obj.optString("referenceRange", ""),
            abnormal = obj.optBoolean("abnormal", false)
        )
    }
}

/**
 * Sensitive PHI payload serialized to JSON and encrypted via AES-256-GCM
 * before ever touching Firestore.
 */
data class DecryptedHealthPayload(
    val title: String,
    val providerName: String = "",
    val facilityName: String = "",
    val summary: String = "",
    val notes: String = "",
    val biomarkers: List<BiomarkerEntry> = emptyList(),
    val tags: List<String> = emptyList(),
    val attachmentName: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentSizeBytes: Long = 0L,
    val localVaultFileId: String? = null,
    val sourceAppHint: String? = null,
    val flaggedAbnormal: Boolean = false
) {
    fun toJsonString(): String {
        val root = JSONObject().apply {
            put("title", title)
            put("providerName", providerName)
            put("facilityName", facilityName)
            put("summary", summary)
            put("notes", notes)
            put("biomarkers", JSONArray().apply {
                biomarkers.forEach { put(it.toJson()) }
            })
            put("tags", JSONArray().apply {
                tags.forEach { put(it) }
            })
            if (!attachmentName.isNullOrBlank()) put("attachmentName", attachmentName)
            if (!attachmentMimeType.isNullOrBlank()) put("attachmentMimeType", attachmentMimeType)
            put("attachmentSizeBytes", attachmentSizeBytes)
            if (!localVaultFileId.isNullOrBlank()) put("localVaultFileId", localVaultFileId)
            if (!sourceAppHint.isNullOrBlank()) put("sourceAppHint", sourceAppHint)
            put("flaggedAbnormal", flaggedAbnormal)
        }
        return root.toString()
    }

    companion object {
        fun fromJsonString(json: String): DecryptedHealthPayload {
            val obj = JSONObject(json)
            val bioList = mutableListOf<BiomarkerEntry>()
            val bioArr = obj.optJSONArray("biomarkers")
            if (bioArr != null) {
                for (i in 0 until bioArr.length()) {
                    val item = bioArr.optJSONObject(i)
                    if (item != null) bioList.add(BiomarkerEntry.fromJson(item))
                }
            }
            val tagList = mutableListOf<String>()
            val tagArr = obj.optJSONArray("tags")
            if (tagArr != null) {
                for (i in 0 until tagArr.length()) {
                    val t = tagArr.optString(i, "")
                    if (t.isNotBlank()) tagList.add(t)
                }
            }
            return DecryptedHealthPayload(
                title = obj.optString("title", "Untitled Record"),
                providerName = obj.optString("providerName", ""),
                facilityName = obj.optString("facilityName", ""),
                summary = obj.optString("summary", ""),
                notes = obj.optString("notes", ""),
                biomarkers = bioList,
                tags = tagList,
                attachmentName = obj.optString("attachmentName", "").ifBlank { null },
                attachmentMimeType = obj.optString("attachmentMimeType", "").ifBlank { null },
                attachmentSizeBytes = obj.optLong("attachmentSizeBytes", 0L),
                localVaultFileId = obj.optString("localVaultFileId", "").ifBlank { null },
                sourceAppHint = obj.optString("sourceAppHint", "").ifBlank { null },
                flaggedAbnormal = obj.optBoolean("flaggedAbnormal", false)
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class VaultConfigDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val keyAlgorithm: String = "AES-256-GCM",
    val kdfAlgorithm: String = "PBKDF2WithHmacSHA256",
    val saltBase64: String = "",
    val verifierCiphertext: String = "",
    val verifierIv: String = "",
    val keyFingerprint: String = "",
    val passphraseProtected: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EncryptedHealthRecordDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = RecordCategory.OTHER.name,
    val source: String = RecordSource.MANUAL.name,
    val recordDateMillis: Long = 0L,
    val encryptedPayload: String = "",
    val iv: String = "",
    val keyVersion: Long = 1L,
    val hasAttachment: Boolean = false,
    val pinned: Boolean = false,
    val attachmentSha256: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ImportSourceDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceType: String = ImportSourceType.FILES.name,
    val label: String = "",
    val permissionGranted: Boolean = false,
    val recordsImportedCount: Long = 0L,
    val lastSyncedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * UI-ready decrypted health record model.
 */
data class HealthRecord(
    val id: String,
    val category: RecordCategory,
    val source: RecordSource,
    val recordDateMillis: Long,
    val hasAttachment: Boolean,
    val pinned: Boolean,
    val attachmentSha256: String?,
    val keyVersion: Int,
    val createdAt: Timestamp?,
    val updatedAt: Timestamp?,
    val payload: DecryptedHealthPayload,
    val locked: Boolean = false
)

/**
 * Candidate file discovered from WhatsApp, Gmail, Device Folders, Photos, or Share Intent
 * awaiting explicit user confirmation before encrypting into CareVault.
 */
data class PendingImportItem(
    val uriString: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val detectedDateMillis: Long,
    val suggestedTitle: String,
    val suggestedCategory: RecordCategory,
    val suggestedSource: RecordSource,
    val selected: Boolean = true
)
