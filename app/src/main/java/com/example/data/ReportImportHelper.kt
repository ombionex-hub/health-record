package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.HealthRecord
import com.example.model.PendingImportItem
import com.example.model.RecordCategory
import com.example.model.RecordSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Handles Play-policy-compliant file ingestion (SAF document tree, multi-document picker,
 * Android Photo Picker, incoming Share Intents from WhatsApp/Gmail/lab apps) and
 * FileProvider-backed easy sharing of clinical summaries or decrypted reports.
 */
object ReportImportHelper {

    private val isoDateRegex = Regex("(20\\d{2})[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\\d|3[01])")
    private val dmyDateRegex = Regex("(0[1-9]|[12]\\d|3[01])[-_.](0[1-9]|1[0-2])[-_.](20\\d{2})")

    suspend fun inspectSelectedUris(
        context: Context,
        uris: List<Uri>,
        sourceHint: RecordSource
    ): List<PendingImportItem> = withContext(Dispatchers.IO) {
        uris.mapNotNull { uri ->
            inspectSingleUri(context, uri, sourceHint)
        }.sortedByDescending { it.detectedDateMillis }
    }

    private fun inspectSingleUri(
        context: Context,
        uri: Uri,
        sourceHint: RecordSource
    ): PendingImportItem? {
        return try {
            val resolver = context.contentResolver
            var displayName = "Medical_Report.pdf"
            var sizeBytes = 0L
            var lastModified = System.currentTimeMillis()

            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        val ts = cursor.getLong(modIdx)
                        if (ts > 0L) lastModified = ts
                    }
                }
            }

            val mimeType = resolver.getType(uri) ?: inferMimeType(displayName)
            val inferredSource = inferSourceFromUriAndName(uri.toString(), displayName, sourceHint)
            val detectedDate = extractDateFromFilename(displayName) ?: lastModified
            val suggestedCategory = inferCategoryFromName(displayName)
            val suggestedTitle = prettifyTitle(displayName, suggestedCategory)

            PendingImportItem(
                uriString = uri.toString(),
                fileName = displayName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                detectedDateMillis = detectedDate,
                suggestedTitle = suggestedTitle,
                suggestedCategory = suggestedCategory,
                suggestedSource = inferredSource,
                selected = true
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Recursively scans a user-authorized SAF directory tree (e.g., WhatsApp Documents or Downloads)
     * across multi-year timelines for PDFs and medical report images.
     */
    suspend fun scanAuthorizedFolderTree(
        context: Context,
        treeUri: Uri,
        sourceHint: RecordSource,
        maxFiles: Int = 60
    ): List<PendingImportItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<PendingImportItem>()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        while (queue.isNotEmpty() && results.size < maxFiles) {
            val (currentDocId, depth) = queue.removeFirst()
            if (depth > 3) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext() && results.size < maxFiles) {
                        val docId = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: "Report"
                        val mime = cursor.getString(2) ?: ""
                        val size = if (!cursor.isNull(3)) cursor.getLong(3) else 0L
                        val lastMod = if (!cursor.isNull(4)) cursor.getLong(4) else System.currentTimeMillis()

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(docId to (depth + 1))
                        } else if (isSupportedReportMime(mime, name)) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val detectedDate = extractDateFromFilename(name) ?: if (lastMod > 0L) lastMod else System.currentTimeMillis()
                            val inferredSource = inferSourceFromUriAndName(docUri.toString(), name, sourceHint)
                            val category = inferCategoryFromName(name)
                            results.add(
                                PendingImportItem(
                                    uriString = docUri.toString(),
                                    fileName = name,
                                    mimeType = mime.ifBlank { inferMimeType(name) },
                                    sizeBytes = size,
                                    detectedDateMillis = detectedDate,
                                    suggestedTitle = prettifyTitle(name, category),
                                    suggestedCategory = category,
                                    suggestedSource = inferredSource,
                                    selected = true
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                // Skip unreadable subfolder gracefully
            }
        }

        results.sortedByDescending { it.detectedDateMillis }
    }

    /**
     * Extracts shared report URIs from incoming Android ACTION_SEND / ACTION_SEND_MULTIPLE intents
     * (e.g., user tapped Share -> CareVault inside WhatsApp, Gmail, or a lab portal app).
     */
    fun extractSharedUrisFromIntent(intent: Intent?): Pair<List<Uri>, RecordSource> {
        if (intent == null) return emptyList<Uri>() to RecordSource.OTHER_APP
        val action = intent.action ?: return emptyList<Uri>() to RecordSource.OTHER_APP
        val uris = mutableListOf<Uri>()

        when (action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) uris.add(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val multiple = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (multiple != null) uris.addAll(multiple)
            }
        }

        val uriJoined = uris.joinToString(" ") { it.toString().lowercase(Locale.US) }
        val subjectHint = (intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "").lowercase(Locale.US)
        val source = when {
            uriJoined.contains("whatsapp") || subjectHint.contains("whatsapp") -> RecordSource.WHATSAPP
            uriJoined.contains("gmail") || uriJoined.contains("google.android.gm") || subjectHint.contains("mail") -> RecordSource.GMAIL
            else -> RecordSource.OTHER_APP
        }
        return uris to source
    }

    fun buildClinicalSummaryText(record: HealthRecord): String {
        val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
            .format(Date(record.recordDateMillis))
        return buildString {
            appendLine("${record.payload.title} (${record.category.displayName})")
            appendLine("Date: $dateStr")
            if (record.payload.providerName.isNotBlank()) {
                appendLine("Doctor: ${record.payload.providerName}")
            }
            if (record.payload.facilityName.isNotBlank()) {
                appendLine("Facility: ${record.payload.facilityName}")
            }
            if (record.payload.summary.isNotBlank()) {
                appendLine()
                appendLine("Summary:")
                appendLine(record.payload.summary)
            }
            if (record.payload.biomarkers.isNotEmpty()) {
                appendLine()
                appendLine("Key Findings & Values:")
                record.payload.biomarkers.forEach { entry ->
                    val flag = if (entry.abnormal) " [Flagged]" else ""
                    val ref = if (entry.referenceRange.isNotBlank()) " (Ref: ${entry.referenceRange})" else ""
                    val unitPart = if (entry.unit.isNotBlank()) " ${entry.unit}" else ""
                    appendLine("• ${entry.name}: ${entry.value}$unitPart$ref$flag")
                }
            }
            if (record.payload.notes.isNotBlank()) {
                appendLine()
                appendLine("Notes: ${record.payload.notes}")
            }
            appendLine()
            append("Shared via CareVault")
        }
    }

    fun launchShareSummaryIntent(context: Context, record: HealthRecord) {
        val text = buildClinicalSummaryText(record)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${record.payload.title} — CareVault Health Record")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share health summary"))
    }

    fun launchShareTimelinePacketIntent(context: Context, records: List<HealthRecord>) {
        val body = buildString {
            appendLine("CareVault Health Timeline Packet (${records.size} records)")
            appendLine("=========================================")
            records.forEachIndexed { idx, rec ->
                appendLine()
                appendLine("${idx + 1}. ${buildClinicalSummaryText(rec)}")
                appendLine("-----------------------------------------")
            }
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "CareVault Medical History (${records.size} records)")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share health timeline"))
    }

    fun launchShareFileIntent(
        context: Context,
        file: File,
        mimeType: String,
        title: String,
        summaryText: String? = null
    ) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            if (!summaryText.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TEXT, summaryText)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share medical report"))
    }

    private fun isSupportedReportMime(mime: String, name: String): Boolean {
        val lowerName = name.lowercase(Locale.US)
        return mime == "application/pdf" ||
            mime.startsWith("image/") ||
            lowerName.endsWith(".pdf") ||
            lowerName.endsWith(".jpg") ||
            lowerName.endsWith(".jpeg") ||
            lowerName.endsWith(".png") ||
            lowerName.endsWith(".webp")
    }

    private fun inferMimeType(fileName: String): String {
        val lower = fileName.lowercase(Locale.US)
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            else -> "application/pdf"
        }
    }

    private fun inferSourceFromUriAndName(
        uriStr: String,
        name: String,
        fallback: RecordSource
    ): RecordSource {
        val combined = "$uriStr $name".lowercase(Locale.US)
        return when {
            combined.contains("whatsapp") || combined.contains("-wa") -> RecordSource.WHATSAPP
            combined.contains("gmail") || combined.contains("mail") -> RecordSource.GMAIL
            else -> fallback
        }
    }

    private fun inferCategoryFromName(name: String): RecordCategory {
        val lower = name.lowercase(Locale.US)
        return when {
            listOf("cbc", "blood", "lipid", "thyroid", "hba1c", "sugar", "glucose", "panel", "urine", "lab", "serum", "vitamin", "liver", "kidney")
                .any { lower.contains(it) } -> RecordCategory.LAB_TEST
            listOf("rx", "presc", "med", "tablet", "pharmacy", "dosage", "script")
                .any { lower.contains(it) } -> RecordCategory.PRESCRIPTION
            listOf("mri", "ct", "xray", "x-ray", "scan", "ultrasound", "sonography", "radiology", "pet")
                .any { lower.contains(it) } -> RecordCategory.IMAGING
            listOf("vaccine", "immun", "covid", "flu", "booster", "shot")
                .any { lower.contains(it) } -> RecordCategory.VACCINATION
            listOf("report", "diag", "ecg", "ekg", "echo", "pathology", "biopsy", "discharge", "cardio", "consult")
                .any { lower.contains(it) } -> RecordCategory.DIAGNOSTIC_REPORT
            else -> RecordCategory.DIAGNOSTIC_REPORT
        }
    }

    private fun extractDateFromFilename(name: String): Long? {
        isoDateRegex.find(name)?.let { match ->
            val year = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val day = match.groupValues[3].toIntOrNull() ?: return null
            return buildEpochMillis(year, month, day)
        }
        dmyDateRegex.find(name)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val year = match.groupValues[3].toIntOrNull() ?: return null
            return buildEpochMillis(year, month, day)
        }
        return null
    }

    private fun buildEpochMillis(year: Int, month: Int, day: Int): Long? {
        if (year !in 1990..2035 || month !in 1..12 || day !in 1..31) return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun prettifyTitle(fileName: String, fallbackCategory: RecordCategory): String {
        val noExt = fileName.substringBeforeLast('.')
        val cleaned = noExt
            .replace(Regex("^(IMG|DOC|PDF|WA)[-_]?", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[_\\-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length >= 3) {
            cleaned.replaceFirstChar { it.uppercase() }.take(80)
        } else {
            "${fallbackCategory.displayName} Report"
        }
    }
}
