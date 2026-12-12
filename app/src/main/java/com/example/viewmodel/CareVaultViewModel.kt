package com.example.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CareVaultRepository
import com.example.data.NetworkMonitor
import com.example.model.BiomarkerEntry
import com.example.model.DecryptedHealthPayload
import com.example.model.EncryptedHealthRecordDoc
import com.example.model.HealthRecord
import com.example.model.ImportSourceDoc
import com.example.model.ImportSourceType
import com.example.model.PendingImportItem
import com.example.model.RecordCategory
import com.example.model.RecordSource
import com.example.model.TimelineRangeFilter
import com.example.model.TimelineSortOption
import com.example.model.VaultConfigDoc
import com.example.security.VaultCryptoManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

sealed interface VaultRecordsUiState {
    data object Loading : VaultRecordsUiState
    data class Success(val records: List<HealthRecord>) : VaultRecordsUiState
    data class Error(val message: String) : VaultRecordsUiState
}

enum class VaultLockState {
    INITIALIZING,
    UNLOCKED,
    NEEDS_PASSPHRASE
}

data class TimelineMonthGroup(
    val year: Int,
    val monthKey: String,
    val monthLabel: String,
    val records: List<HealthRecord>
)

data class VaultFilterState(
    val searchQuery: String = "",
    val selectedCategory: RecordCategory? = null,
    val pinnedOnly: Boolean = false,
    val sortOption: TimelineSortOption = TimelineSortOption.NEWEST_FIRST,
    val rangeFilter: TimelineRangeFilter = TimelineRangeFilter.ALL_TIME,
    val selectedYear: Int? = null
)

data class VaultSecuritySummary(
    val keyFingerprint: String = "",
    val passphraseProtected: Boolean = false,
    val encryptedFileCount: Int = 0,
    val encryptedStorageBytes: Long = 0L
)

class CareVaultViewModel(
    private val repository: CareVaultRepository,
    private val cryptoManager: VaultCryptoManager,
    private val networkMonitor: NetworkMonitor,
    val currentUserId: String
) : ViewModel() {

    private val _vaultLockState = MutableStateFlow(VaultLockState.INITIALIZING)
    val vaultLockState: StateFlow<VaultLockState> = _vaultLockState.asStateFlow()

    private val _keyRevision = MutableStateFlow(0)

    private val _filterState = MutableStateFlow(VaultFilterState())
    val filterState: StateFlow<VaultFilterState> = _filterState.asStateFlow()

    private val _pendingImports = MutableStateFlow<List<PendingImportItem>>(emptyList())
    val pendingImports: StateFlow<List<PendingImportItem>> = _pendingImports.asStateFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _localVaultStats = MutableStateFlow(0 to 0L)

    private val _remoteVaultConfig = MutableStateFlow<VaultConfigDoc?>(null)

    val isOnline: StateFlow<Boolean> = networkMonitor.observeOnlineState()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = true
        )

    private val rawDocsFlow: StateFlow<VaultRecordsRawState> = repository.observeRecords(currentUserId)
        .map<List<EncryptedHealthRecordDoc>, VaultRecordsRawState> { VaultRecordsRawState.Loaded(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing health records", rootError)
            emit(VaultRecordsRawState.Error(rootError.localizedMessage ?: "Failed to load health records"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = VaultRecordsRawState.Loading
        )

    val importSources: StateFlow<List<ImportSourceDoc>> = repository.observeImportSources(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing import sources", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val recordsUiState: StateFlow<VaultRecordsUiState> = combine(
        rawDocsFlow,
        _vaultLockState,
        _keyRevision
    ) { rawState, lockState, _ ->
        when {
            lockState == VaultLockState.INITIALIZING -> VaultRecordsUiState.Loading
            rawState is VaultRecordsRawState.Loading -> VaultRecordsUiState.Loading
            rawState is VaultRecordsRawState.Error -> VaultRecordsUiState.Error(rawState.message)
            rawState is VaultRecordsRawState.Loaded -> {
                val decrypted = rawState.docs.map { doc -> decryptDoc(doc) }
                VaultRecordsUiState.Success(decrypted)
            }
            else -> VaultRecordsUiState.Loading
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = VaultRecordsUiState.Loading
    )

    val availableYears: StateFlow<List<Int>> = recordsUiState
        .map { state ->
            if (state is VaultRecordsUiState.Success) {
                state.records.map { yearOf(it.recordDateMillis) }.distinct().sortedDescending()
            } else emptyList()
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val filteredTimelineGroups: StateFlow<List<TimelineMonthGroup>> = combine(
        recordsUiState,
        _filterState
    ) { state, filter ->
        if (state !is VaultRecordsUiState.Success) return@combine emptyList()
        val filtered = applyFiltersAndSort(state.records, filter)
        groupByMonth(filtered, filter.sortOption)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    val filteredRecordsFlat: StateFlow<List<HealthRecord>> = combine(
        recordsUiState,
        _filterState
    ) { state, filter ->
        if (state !is VaultRecordsUiState.Success) emptyList()
        else applyFiltersAndSort(state.records, filter)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    val securitySummary: StateFlow<VaultSecuritySummary> = combine(
        _remoteVaultConfig,
        _localVaultStats,
        _keyRevision
    ) { config, stats, _ ->
        VaultSecuritySummary(
            keyFingerprint = cryptoManager.getActiveKeyFingerprint() ?: config?.keyFingerprint.orEmpty(),
            passphraseProtected = config?.passphraseProtected == true,
            encryptedFileCount = stats.first,
            encryptedStorageBytes = stats.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = VaultSecuritySummary()
    )

    init {
        cryptoManager.clearTemporaryShareCache()
        bootstrapVaultKey()
        observeVaultConfigInternal()
        refreshLocalVaultStats()
    }

    private fun observeVaultConfigInternal() {
        viewModelScope.launch {
            repository.observeVaultConfig(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing vault config", firestoreError ?: error)
                }
                .collect { config ->
                    _remoteVaultConfig.value = config
                }
        }
    }

    private fun bootstrapVaultKey() {
        viewModelScope.launch {
            _vaultLockState.value = VaultLockState.INITIALIZING
            try {
                val localMaterial = cryptoManager.ensureLocalDeviceKey(currentUserId)
                val remoteResult = repository.getVaultConfigOnce(currentUserId)
                val remoteConfig = remoteResult.getOrNull()

                if (remoteConfig == null) {
                    // First launch on account: save zero-knowledge metadata to Firestore
                    repository.saveVaultConfig(currentUserId, localMaterial, isUpdate = false)
                    _vaultLockState.value = VaultLockState.UNLOCKED
                } else {
                    _remoteVaultConfig.value = remoteConfig
                    val matchesLocal = cryptoManager.verifyActiveKeyAgainst(
                        remoteConfig.verifierCiphertext,
                        remoteConfig.verifierIv
                    )
                    if (matchesLocal) {
                        _vaultLockState.value = VaultLockState.UNLOCKED
                    } else if (remoteConfig.passphraseProtected) {
                        _vaultLockState.value = VaultLockState.NEEDS_PASSPHRASE
                    } else {
                        // Device-only key changed (e.g. fresh install without passphrase): keep vault usable
                        repository.saveVaultConfig(currentUserId, localMaterial, isUpdate = true)
                        _vaultLockState.value = VaultLockState.UNLOCKED
                    }
                }
                _keyRevision.value++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Offline or initial vault bootstrap fallback", e)
                // Local Android Keystore DEK still works 100% offline
                try {
                    cryptoManager.ensureLocalDeviceKey(currentUserId)
                    _vaultLockState.value = VaultLockState.UNLOCKED
                    _keyRevision.value++
                } catch (_: Exception) {
                    _vaultLockState.value = VaultLockState.UNLOCKED
                }
            }
        }
    }

    fun unlockVaultWithPassphrase(passphrase: String, onResult: (Boolean, String?) -> Unit) {
        val config = _remoteVaultConfig.value
        if (config == null) {
            onResult(false, "Vault metadata not available yet.")
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            val ok = cryptoManager.unlockWithPassphrase(
                userId = currentUserId,
                passphrase = passphrase,
                saltBase64 = config.saltBase64,
                verifierCiphertext = config.verifierCiphertext,
                verifierIv = config.verifierIv
            )
            _isMutating.value = false
            if (ok) {
                _vaultLockState.value = VaultLockState.UNLOCKED
                _keyRevision.value++
                _statusBanner.value = "Vault unlocked with your E2EE passphrase"
                onResult(true, null)
            } else {
                onResult(false, "Incorrect recovery passphrase. Please try again.")
            }
        }
    }

    /**
     * Enables or rotates a PBKDF2-derived recovery passphrase and transparently re-encrypts
     * all unlocked Firestore records so every device with the passphrase can decrypt them.
     */
    fun enablePassphraseProtection(passphrase: String, onComplete: (Boolean, String) -> Unit) {
        if (passphrase.length < 6) {
            onComplete(false, "Use at least 6 characters for your recovery passphrase.")
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            try {
                // Snapshot decrypted records BEFORE rotating key
                val existingUnlocked = (recordsUiState.value as? VaultRecordsUiState.Success)
                    ?.records
                    ?.filter { !it.locked }
                    ?: emptyList()

                val newMaterial = cryptoManager.setupPassphraseKey(currentUserId, passphrase)
                val hasExistingConfig = _remoteVaultConfig.value != null
                val configResult = repository.saveVaultConfig(
                    userId = currentUserId,
                    material = newMaterial,
                    isUpdate = hasExistingConfig
                )
                if (configResult.isFailure) {
                    onComplete(false, "Could not update vault metadata.")
                    return@launch
                }

                // Re-encrypt every unlocked record with the new passphrase-derived AES-256-GCM key
                existingUnlocked.forEach { record ->
                    val bundle = cryptoManager.encryptText(record.payload.toJsonString())
                    repository.updateEncryptedRecord(
                        userId = currentUserId,
                        recordId = record.id,
                        category = record.category,
                        source = record.source,
                        recordDateMillis = record.recordDateMillis,
                        encryptedPayload = bundle.ciphertextBase64,
                        iv = bundle.ivBase64,
                        keyVersion = (record.keyVersion + 1).coerceAtMost(100),
                        hasAttachment = record.hasAttachment,
                        pinned = record.pinned,
                        attachmentSha256 = record.attachmentSha256
                    )
                }

                _keyRevision.value++
                _statusBanner.value = "Recovery passphrase enabled & ${existingUnlocked.size} records re-encrypted"
                onComplete(true, "Passphrase protection active.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Failed to update encryption key.")
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _filterState.value = _filterState.value.copy(searchQuery = query)
    }

    fun selectCategoryFilter(category: RecordCategory?) {
        _filterState.value = _filterState.value.copy(selectedCategory = category, pinnedOnly = false)
    }

    fun selectPinnedFilter(pinnedOnly: Boolean) {
        _filterState.value = _filterState.value.copy(pinnedOnly = pinnedOnly, selectedCategory = null)
    }

    fun updateSortOption(option: TimelineSortOption) {
        _filterState.value = _filterState.value.copy(sortOption = option)
    }

    fun updateRangeFilter(range: TimelineRangeFilter) {
        _filterState.value = _filterState.value.copy(rangeFilter = range, selectedYear = null)
    }

    fun selectYearFilter(year: Int?) {
        _filterState.value = _filterState.value.copy(
            selectedYear = year,
            rangeFilter = if (year != null) TimelineRangeFilter.ALL_TIME else _filterState.value.rangeFilter
        )
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun stagePendingImports(items: List<PendingImportItem>) {
        if (items.isEmpty()) {
            _statusBanner.value = "No PDF or image medical reports found in the selected source."
            return
        }
        _pendingImports.value = items
    }

    fun dismissPendingImports() {
        _pendingImports.value = emptyList()
    }

    fun togglePendingImportSelection(uriString: String) {
        _pendingImports.value = _pendingImports.value.map { item ->
            if (item.uriString == uriString) item.copy(selected = !item.selected) else item
        }
    }

    fun updatePendingImportCategory(uriString: String, category: RecordCategory) {
        _pendingImports.value = _pendingImports.value.map { item ->
            if (item.uriString == uriString) item.copy(suggestedCategory = category) else item
        }
    }

    fun updatePendingImportTitle(uriString: String, title: String) {
        _pendingImports.value = _pendingImports.value.map { item ->
            if (item.uriString == uriString) item.copy(suggestedTitle = title) else item
        }
    }

    fun commitPendingImports(
        sourceType: ImportSourceType,
        sourceLabel: String,
        onComplete: (Int) -> Unit
    ) {
        val selectedItems = _pendingImports.value.filter { it.selected }
        if (selectedItems.isEmpty()) {
            _pendingImports.value = emptyList()
            onComplete(0)
            return
        }

        viewModelScope.launch {
            _isMutating.value = true
            var imported = 0
            try {
                for (item in selectedItems) {
                    val uri = Uri.parse(item.uriString)
                    val encryptedFile = try {
                        cryptoManager.encryptUriToVault(currentUserId, uri)
                    } catch (e: Exception) {
                        Log.w(TAG, "Skipping unreadable import ${item.fileName}: ${e.message}")
                        null
                    }

                    val payload = DecryptedHealthPayload(
                        title = item.suggestedTitle.trim().ifBlank { item.fileName }.take(100),
                        summary = "Imported from ${item.suggestedSource.displayName} (${item.fileName})",
                        attachmentName = item.fileName,
                        attachmentMimeType = item.mimeType,
                        attachmentSizeBytes = encryptedFile?.sizeBytes ?: item.sizeBytes,
                        localVaultFileId = encryptedFile?.localVaultFileId,
                        sourceAppHint = item.suggestedSource.displayName
                    )
                    val bundle = cryptoManager.encryptText(payload.toJsonString())
                    val result = repository.createEncryptedRecord(
                        userId = currentUserId,
                        category = item.suggestedCategory,
                        source = item.suggestedSource,
                        recordDateMillis = item.detectedDateMillis,
                        encryptedPayload = bundle.ciphertextBase64,
                        iv = bundle.ivBase64,
                        keyVersion = 1,
                        hasAttachment = encryptedFile != null,
                        pinned = false,
                        attachmentSha256 = encryptedFile?.sha256Hex
                    )
                    if (result.isSuccess) imported++
                }

                if (imported > 0) {
                    val existingDoc = importSources.value.firstOrNull {
                        it.sourceType.equals(sourceType.name, ignoreCase = true)
                    }
                    repository.recordImportSourceSync(
                        userId = currentUserId,
                        sourceType = sourceType,
                        label = sourceLabel,
                        addedCount = imported,
                        existingCount = existingDoc?.recordsImportedCount ?: 0L,
                        existsAlready = existingDoc != null
                    )
                    refreshLocalVaultStats()
                    _statusBanner.value = "Encrypted & imported $imported report${if (imported == 1) "" else "s"} into your timeline"
                } else {
                    _statusBanner.value = "Could not import selected files."
                }
                _pendingImports.value = emptyList()
                onComplete(imported)
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun saveRecord(
        editingRecord: HealthRecord?,
        title: String,
        category: RecordCategory,
        source: RecordSource,
        recordDateMillis: Long,
        providerName: String,
        facilityName: String,
        summary: String,
        notes: String,
        biomarkers: List<BiomarkerEntry>,
        tags: List<String>,
        flaggedAbnormal: Boolean,
        newAttachmentUri: Uri?,
        newAttachmentName: String?,
        newAttachmentMime: String?,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            onComplete(false, "Please enter a title for this record.")
            return
        }

        viewModelScope.launch {
            _isMutating.value = true
            try {
                var vaultFileId = editingRecord?.payload?.localVaultFileId
                var attachName = editingRecord?.payload?.attachmentName
                var attachMime = editingRecord?.payload?.attachmentMimeType
                var attachSize = editingRecord?.payload?.attachmentSizeBytes ?: 0L
                var sha256 = editingRecord?.attachmentSha256

                if (newAttachmentUri != null) {
                    val encryptedFile = cryptoManager.encryptUriToVault(currentUserId, newAttachmentUri)
                    vaultFileId = encryptedFile.localVaultFileId
                    attachName = newAttachmentName ?: "Medical_Attachment.pdf"
                    attachMime = newAttachmentMime ?: "application/pdf"
                    attachSize = encryptedFile.sizeBytes
                    sha256 = encryptedFile.sha256Hex
                }

                val payload = DecryptedHealthPayload(
                    title = trimmedTitle.take(120),
                    providerName = providerName.trim().take(80),
                    facilityName = facilityName.trim().take(100),
                    summary = summary.trim().take(1500),
                    notes = notes.trim().take(2000),
                    biomarkers = biomarkers.filter { it.name.isNotBlank() && it.value.isNotBlank() },
                    tags = tags.map { it.trim() }.filter { it.isNotBlank() }.take(12),
                    attachmentName = attachName,
                    attachmentMimeType = attachMime,
                    attachmentSizeBytes = attachSize,
                    localVaultFileId = vaultFileId,
                    sourceAppHint = editingRecord?.payload?.sourceAppHint ?: source.displayName,
                    flaggedAbnormal = flaggedAbnormal || biomarkers.any { it.abnormal }
                )

                val bundle = cryptoManager.encryptText(payload.toJsonString())
                val hasAttachment = !vaultFileId.isNullOrBlank()

                val opResult = if (editingRecord == null) {
                    repository.createEncryptedRecord(
                        userId = currentUserId,
                        category = category,
                        source = source,
                        recordDateMillis = recordDateMillis,
                        encryptedPayload = bundle.ciphertextBase64,
                        iv = bundle.ivBase64,
                        keyVersion = 1,
                        hasAttachment = hasAttachment,
                        pinned = false,
                        attachmentSha256 = sha256
                    ).map { Unit }
                } else {
                    repository.updateEncryptedRecord(
                        userId = currentUserId,
                        recordId = editingRecord.id,
                        category = category,
                        source = source,
                        recordDateMillis = recordDateMillis,
                        encryptedPayload = bundle.ciphertextBase64,
                        iv = bundle.ivBase64,
                        keyVersion = editingRecord.keyVersion,
                        hasAttachment = hasAttachment,
                        pinned = editingRecord.pinned,
                        attachmentSha256 = sha256
                    )
                }

                if (opResult.isSuccess) {
                    refreshLocalVaultStats()
                    _statusBanner.value = if (editingRecord == null) {
                        "Record encrypted & saved offline"
                    } else {
                        "Record updated & encrypted"
                    }
                    onComplete(true, null)
                } else {
                    onComplete(false, opResult.exceptionOrNull()?.localizedMessage ?: "Failed to save record")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(false, e.localizedMessage ?: "Encryption or storage error")
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun togglePin(record: HealthRecord) {
        viewModelScope.launch {
            val res = repository.togglePinRecord(currentUserId, record.id, !record.pinned)
            if (res.isFailure) {
                _statusBanner.value = "Could not update pin state"
            }
        }
    }

    fun deleteRecord(record: HealthRecord, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            _isMutating.value = true
            try {
                val res = repository.deleteRecord(currentUserId, record.id)
                if (res.isSuccess) {
                    record.payload.localVaultFileId?.let { fileId ->
                        cryptoManager.deleteVaultFile(currentUserId, fileId)
                    }
                    refreshLocalVaultStats()
                    _statusBanner.value = "Record permanently deleted"
                    onDeleted()
                } else {
                    _statusBanner.value = "Could not delete record"
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    suspend fun loadDecryptedAttachmentBytes(record: HealthRecord): ByteArray? {
        val fileId = record.payload.localVaultFileId ?: return null
        return cryptoManager.decryptVaultFileToBytes(currentUserId, fileId)
    }

    suspend fun prepareShareDecryptedFile(record: HealthRecord): File? {
        val fileId = record.payload.localVaultFileId ?: return null
        val fileName = record.payload.attachmentName ?: "${record.payload.title}.pdf"
        return cryptoManager.decryptVaultFileToShareCache(currentUserId, fileId, fileName)
    }

    suspend fun prepareShareEncryptedBackup(record: HealthRecord): File? {
        val fileId = record.payload.localVaultFileId ?: return null
        val fileName = record.payload.attachmentName ?: record.payload.title
        return cryptoManager.copyEncryptedVaultFileToShareCache(currentUserId, fileId, fileName)
    }

    fun clearSessionSecurity() {
        cryptoManager.clearTemporaryShareCache()
        cryptoManager.clearSessionKey()
    }

    private fun refreshLocalVaultStats() {
        viewModelScope.launch {
            _localVaultStats.value = cryptoManager.getLocalVaultStats(currentUserId)
        }
    }

    private fun decryptDoc(doc: EncryptedHealthRecordDoc): HealthRecord {
        val category = RecordCategory.fromRaw(doc.category)
        val source = RecordSource.fromRaw(doc.source)
        return try {
            val plainJson = cryptoManager.decryptText(doc.encryptedPayload, doc.iv)
            val payload = DecryptedHealthPayload.fromJsonString(plainJson)
            HealthRecord(
                id = doc.id,
                category = category,
                source = source,
                recordDateMillis = doc.recordDateMillis,
                hasAttachment = doc.hasAttachment,
                pinned = doc.pinned,
                attachmentSha256 = doc.attachmentSha256,
                keyVersion = doc.keyVersion.toInt(),
                createdAt = doc.createdAt,
                updatedAt = doc.updatedAt,
                payload = payload,
                locked = false
            )
        } catch (_: Exception) {
            HealthRecord(
                id = doc.id,
                category = category,
                source = source,
                recordDateMillis = doc.recordDateMillis,
                hasAttachment = doc.hasAttachment,
                pinned = doc.pinned,
                attachmentSha256 = doc.attachmentSha256,
                keyVersion = doc.keyVersion.toInt(),
                createdAt = doc.createdAt,
                updatedAt = doc.updatedAt,
                payload = DecryptedHealthPayload(
                    title = "Encrypted ${category.displayName}",
                    summary = "Unlock with your recovery passphrase to view encrypted contents."
                ),
                locked = true
            )
        }
    }

    private fun applyFiltersAndSort(
        records: List<HealthRecord>,
        filter: VaultFilterState
    ): List<HealthRecord> {
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        val q = filter.searchQuery.trim().lowercase(Locale.US)

        val filtered = records.filter { rec ->
            if (filter.pinnedOnly && !rec.pinned) return@filter false
            if (filter.selectedCategory != null && rec.category != filter.selectedCategory) return@filter false
            if (filter.selectedYear != null && yearOf(rec.recordDateMillis) != filter.selectedYear) return@filter false

            val inRange = when (filter.rangeFilter) {
                TimelineRangeFilter.ALL_TIME -> true
                TimelineRangeFilter.LAST_30_DAYS -> rec.recordDateMillis >= now - 30L * dayMs
                TimelineRangeFilter.LAST_6_MONTHS -> rec.recordDateMillis >= now - 183L * dayMs
                TimelineRangeFilter.LAST_YEAR -> rec.recordDateMillis >= now - 365L * dayMs
                TimelineRangeFilter.MULTI_YEAR_ARCHIVE -> rec.recordDateMillis < now - 365L * dayMs
            }
            if (!inRange) return@filter false

            if (q.isEmpty()) return@filter true
            rec.payload.title.lowercase(Locale.US).contains(q) ||
                rec.payload.providerName.lowercase(Locale.US).contains(q) ||
                rec.payload.facilityName.lowercase(Locale.US).contains(q) ||
                rec.payload.summary.lowercase(Locale.US).contains(q) ||
                rec.payload.notes.lowercase(Locale.US).contains(q) ||
                rec.category.displayName.lowercase(Locale.US).contains(q) ||
                rec.source.displayName.lowercase(Locale.US).contains(q) ||
                rec.payload.biomarkers.any { it.name.lowercase(Locale.US).contains(q) || it.value.lowercase(Locale.US).contains(q) } ||
                rec.payload.tags.any { it.lowercase(Locale.US).contains(q) }
        }

        return when (filter.sortOption) {
            TimelineSortOption.NEWEST_FIRST -> filtered.sortedByDescending { it.recordDateMillis }
            TimelineSortOption.OLDEST_FIRST -> filtered.sortedBy { it.recordDateMillis }
            TimelineSortOption.CATEGORY -> filtered.sortedWith(
                compareBy<HealthRecord> { it.category.ordinal }.thenByDescending { it.recordDateMillis }
            )
            TimelineSortOption.PINNED_FIRST -> filtered.sortedWith(
                compareByDescending<HealthRecord> { it.pinned }.thenByDescending { it.recordDateMillis }
            )
        }
    }

    private fun groupByMonth(
        records: List<HealthRecord>,
        sortOption: TimelineSortOption
    ): List<TimelineMonthGroup> {
        if (records.isEmpty()) return emptyList()
        if (sortOption == TimelineSortOption.CATEGORY) {
            return records.groupBy { it.category }.map { (cat, list) ->
                TimelineMonthGroup(
                    year = 0,
                    monthKey = cat.name,
                    monthLabel = "${cat.displayName} (${list.size})",
                    records = list
                )
            }
        }
        val monthFmt = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
        val keyFmt = SimpleDateFormat("yyyy-MM", Locale.US)
        val grouped = LinkedHashMap<String, MutableList<HealthRecord>>()
        records.forEach { rec ->
            val key = keyFmt.format(Date(rec.recordDateMillis))
            grouped.getOrPut(key) { mutableListOf() }.add(rec)
        }
        return grouped.entries.map { (key, list) ->
            val sampleDate = list.first().recordDateMillis
            TimelineMonthGroup(
                year = yearOf(sampleDate),
                monthKey = key,
                monthLabel = monthFmt.format(Date(sampleDate)),
                records = list
            )
        }
    }

    private fun yearOf(epochMillis: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return cal.get(Calendar.YEAR)
    }

    private sealed interface VaultRecordsRawState {
        data object Loading : VaultRecordsRawState
        data class Loaded(val docs: List<EncryptedHealthRecordDoc>) : VaultRecordsRawState
        data class Error(val message: String) : VaultRecordsRawState
    }

    private companion object {
        const val TAG = "CareVaultVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
