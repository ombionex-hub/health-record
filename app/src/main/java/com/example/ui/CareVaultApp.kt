package com.example.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.EnhancedEncryption
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.authStateFlow
import com.example.auth.signOutCareVault
import com.example.data.CareVaultRepository
import com.example.data.NetworkMonitor
import com.example.data.ReportImportHelper
import com.example.model.HealthRecord
import com.example.model.ImportSourceType
import com.example.model.RecordCategory
import com.example.model.RecordSource
import com.example.model.TimelineSortOption
import com.example.security.VaultCryptoManager
import com.example.ui.theme.CareVaultTheme
import com.example.viewmodel.CareVaultViewModel
import com.example.viewmodel.VaultLockState
import com.example.viewmodel.VaultRecordsUiState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface VaultDestination {
    data object Timeline : VaultDestination
    data class Detail(val recordId: String) : VaultDestination
    data class Editor(val editingRecordId: String? = null) : VaultDestination
}

@Composable
fun CareVaultRootApp(
    incomingSharedPayload: StateFlow<Pair<List<Uri>, RecordSource>?>,
    onConsumeIncomingSharedPayload: () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    var darkOverride by remember { mutableStateOf<Boolean?>(null) }
    val darkTheme = darkOverride ?: systemDark

    val currentUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    CareVaultTheme(darkTheme = darkTheme) {
        val user = currentUser
        if (user == null) {
            AuthScreen(onAuthSuccess = {})
        } else {
            key(user.uid) {
                CareVaultAuthenticatedShell(
                    currentUserId = user.uid,
                    userDisplayName = user.displayName ?: "Patient",
                    userEmail = user.email ?: "",
                    darkTheme = darkTheme,
                    onToggleTheme = { darkOverride = !darkTheme },
                    incomingSharedPayload = incomingSharedPayload,
                    onConsumeIncomingSharedPayload = onConsumeIncomingSharedPayload
                )
            }
        }
    }
}

@Composable
private fun CareVaultAuthenticatedShell(
    currentUserId: String,
    userDisplayName: String,
    userEmail: String,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    incomingSharedPayload: StateFlow<Pair<List<Uri>, RecordSource>?>,
    onConsumeIncomingSharedPayload: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: CareVaultViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                CareVaultViewModel(
                    repository = CareVaultRepository(app),
                    cryptoManager = VaultCryptoManager(app),
                    networkMonitor = NetworkMonitor(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val recordsUiState by viewModel.recordsUiState.collectAsStateWithLifecycle()
    val timelineGroups by viewModel.filteredTimelineGroups.collectAsStateWithLifecycle()
    val flatFilteredRecords by viewModel.filteredRecordsFlat.collectAsStateWithLifecycle()
    val availableYears by viewModel.availableYears.collectAsStateWithLifecycle()
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val lockState by viewModel.vaultLockState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val importSources by viewModel.importSources.collectAsStateWithLifecycle()
    val pendingImports by viewModel.pendingImports.collectAsStateWithLifecycle()
    val securitySummary by viewModel.securitySummary.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val sharedPayload by incomingSharedPayload.collectAsStateWithLifecycle()

    var destination by remember { mutableStateOf<VaultDestination>(VaultDestination.Timeline) }
    var showFetchHub by remember { mutableStateOf(false) }
    var showSecuritySheet by remember { mutableStateOf(false) }
    var showSortDropdown by remember { mutableStateOf(false) }
    var activeImportSourceType by remember { mutableStateOf(ImportSourceType.FILES) }
    var activeImportLabel by remember { mutableStateOf("Device Reports") }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    // Consume incoming Android Share -> CareVault files from WhatsApp, Gmail, or other apps
    LaunchedEffect(sharedPayload, lockState) {
        val incoming = sharedPayload ?: return@LaunchedEffect
        if (lockState == VaultLockState.UNLOCKED && incoming.first.isNotEmpty()) {
            val (uris, src) = incoming
            activeImportSourceType = when (src) {
                RecordSource.WHATSAPP -> ImportSourceType.WHATSAPP
                RecordSource.GMAIL -> ImportSourceType.GMAIL
                else -> ImportSourceType.OTHER_APP
            }
            activeImportLabel = "Shared via ${src.displayName}"
            val items = ReportImportHelper.inspectSelectedUris(context, uris, src)
            viewModel.stagePendingImports(items)
            onConsumeIncomingSharedPayload()
        }
    }

    // SAF Folder Tree launcher (WhatsApp Documents / Multi-Year Archive scan with persisted read permission)
    val folderTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Non-persistable URI still readable for this session
            }
            val hint = if (activeImportSourceType == ImportSourceType.WHATSAPP) {
                RecordSource.WHATSAPP
            } else {
                RecordSource.FILES
            }
            scope.launch {
                val scanned = ReportImportHelper.scanAuthorizedFolderTree(context, treeUri, hint)
                viewModel.stagePendingImports(scanned)
            }
        }
    }

    // SAF Multi-Document Picker (Gmail attachments / Google Drive / Downloads PDFs & images)
    val multiDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val hint = if (activeImportSourceType == ImportSourceType.GMAIL) {
                RecordSource.GMAIL
            } else {
                RecordSource.FILES
            }
            scope.launch {
                val inspected = ReportImportHelper.inspectSelectedUris(context, uris, hint)
                viewModel.stagePendingImports(inspected)
            }
        }
    }

    // Zero-permission Android Photo Picker for prescription & lab photos
    val multiPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15)
    ) { uris ->
        if (uris.isNotEmpty()) {
            activeImportSourceType = ImportSourceType.FILES
            activeImportLabel = "Prescription Photos"
            scope.launch {
                val inspected = ReportImportHelper.inspectSelectedUris(context, uris, RecordSource.GALLERY)
                viewModel.stagePendingImports(inspected)
            }
        }
    }

    val allLoadedRecords = (recordsUiState as? VaultRecordsUiState.Success)?.records ?: emptyList()

    when (val currentDest = destination) {
        is VaultDestination.Detail -> {
            val selectedRecord = allLoadedRecords.firstOrNull { it.id == currentDest.recordId }
            if (selectedRecord == null) {
                destination = VaultDestination.Timeline
            } else {
                RecordDetailScreen(
                    record = selectedRecord,
                    darkTheme = darkTheme,
                    loadAttachmentBytes = { viewModel.loadDecryptedAttachmentBytes(it) },
                    prepareShareDecryptedFile = { viewModel.prepareShareDecryptedFile(it) },
                    prepareShareEncryptedBackup = { viewModel.prepareShareEncryptedBackup(it) },
                    onBack = { destination = VaultDestination.Timeline },
                    onEdit = { destination = VaultDestination.Editor(selectedRecord.id) },
                    onTogglePin = { viewModel.togglePin(selectedRecord) },
                    onDelete = {
                        viewModel.deleteRecord(selectedRecord) {
                            destination = VaultDestination.Timeline
                        }
                    }
                )
            }
            return
        }

        is VaultDestination.Editor -> {
            val editing = currentDest.editingRecordId?.let { id ->
                allLoadedRecords.firstOrNull { it.id == id }
            }
            RecordEditorScreen(
                editingRecord = editing,
                isSaving = isMutating,
                onBack = {
                    destination = if (editing != null) {
                        VaultDestination.Detail(editing.id)
                    } else {
                        VaultDestination.Timeline
                    }
                },
                onSave = { title, cat, src, dateMillis, doctor, facility, summary, notes, bios, tags, abnormal, uri, name, mime ->
                    viewModel.saveRecord(
                        editingRecord = editing,
                        title = title,
                        category = cat,
                        source = src,
                        recordDateMillis = dateMillis,
                        providerName = doctor,
                        facilityName = facility,
                        summary = summary,
                        notes = notes,
                        biomarkers = bios,
                        tags = tags,
                        flaggedAbnormal = abnormal,
                        newAttachmentUri = uri,
                        newAttachmentName = name,
                        newAttachmentMime = mime
                    ) { ok, err ->
                        if (ok) {
                            destination = if (editing != null) {
                                VaultDestination.Detail(editing.id)
                            } else {
                                VaultDestination.Timeline
                            }
                        } else if (!err.isNullOrBlank()) {
                            scope.launch { snackbarHostState.showSnackbar(err) }
                        }
                    }
                }
            )
            return
        }

        VaultDestination.Timeline -> {
            // Main ChatGPT-style Navigation Drawer + Timeline Canvas
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.widthIn(max = 304.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                // Drawer header + New Record quick button (ChatGPT style)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Shield,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.titleLarge
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch { drawerState.close() }
                                            destination = VaultDestination.Editor(null)
                                        },
                                        modifier = Modifier.testTag("drawer_new_record_button")
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = "Add new record")
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                DrawerNavItem(
                                    icon = Icons.Outlined.Schedule,
                                    label = stringResource(R.string.nav_all_timeline),
                                    count = allLoadedRecords.size,
                                    selected = filterState.selectedCategory == null && !filterState.pinnedOnly,
                                    onClick = {
                                        viewModel.selectCategoryFilter(null)
                                        scope.launch { drawerState.close() }
                                    },
                                    testTag = "drawer_nav_all"
                                )
                                DrawerNavItem(
                                    icon = Icons.Outlined.Biotech,
                                    label = stringResource(R.string.nav_lab_tests),
                                    count = allLoadedRecords.count { it.category == RecordCategory.LAB_TEST },
                                    selected = filterState.selectedCategory == RecordCategory.LAB_TEST,
                                    onClick = {
                                        viewModel.selectCategoryFilter(RecordCategory.LAB_TEST)
                                        scope.launch { drawerState.close() }
                                    },
                                    testTag = "drawer_nav_labs"
                                )
                                DrawerNavItem(
                                    icon = Icons.Outlined.Medication,
                                    label = stringResource(R.string.nav_prescriptions),
                                    count = allLoadedRecords.count { it.category == RecordCategory.PRESCRIPTION },
                                    selected = filterState.selectedCategory == RecordCategory.PRESCRIPTION,
                                    onClick = {
                                        viewModel.selectCategoryFilter(RecordCategory.PRESCRIPTION)
                                        scope.launch { drawerState.close() }
                                    },
                                    testTag = "drawer_nav_rx"
                                )
                                DrawerNavItem(
                                    icon = Icons.Outlined.MonitorHeart,
                                    label = stringResource(R.string.nav_diagnostic_reports),
                                    count = allLoadedRecords.count { it.category == RecordCategory.DIAGNOSTIC_REPORT },
                                    selected = filterState.selectedCategory == RecordCategory.DIAGNOSTIC_REPORT,
                                    onClick = {
                                        viewModel.selectCategoryFilter(RecordCategory.DIAGNOSTIC_REPORT)
                                        scope.launch { drawerState.close() }
                                    },
                                    testTag = "drawer_nav_diagnostics"
                                )
                                DrawerNavItem(
                                    icon = Icons.Outlined.Image,
                                    label = stringResource(R.string.nav_imaging),
                                    count = allLoadedRecords.count { it.category == RecordCategory.IMAGING },
                                    selected = filterState.selectedCategory == RecordCategory.IMAGING,
                                    onClick = {
                                        viewModel.selectCategoryFilter(RecordCategory.IMAGING)
                                        scope.launch { drawerState.close() }
                                    },
                                    testTag = "drawer_nav_imaging"
                                )
                                DrawerNavItem(
                                    icon = Icons.Outlined.PushPin,
                                    label = stringResource(R.string.nav_pinned),
                                    count = allLoadedRecords.count { it.pinned },
                                    selected = filterState.pinnedOnly,
                                    onClick = {
                                        viewModel.selectPinnedFilter(true)
                                        scope.launch { drawerState.close() }
                                    },
                                    testTag = "drawer_nav_pinned"
                                )

                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )

                                DrawerNavItem(
                                    icon = Icons.Outlined.DownloadForOffline,
                                    label = "Fetch from WhatsApp / Gmail",
                                    count = importSources.sumOf { it.recordsImportedCount.toInt() }.takeIf { it > 0 },
                                    selected = false,
                                    onClick = {
                                        scope.launch { drawerState.close() }
                                        showFetchHub = true
                                    },
                                    testTag = "drawer_fetch_reports"
                                )

                                DrawerNavItem(
                                    icon = Icons.Outlined.EnhancedEncryption,
                                    label = stringResource(R.string.action_security_vault),
                                    count = null,
                                    selected = false,
                                    onClick = {
                                        scope.launch { drawerState.close() }
                                        showSecuritySheet = true
                                    },
                                    testTag = "drawer_security_vault"
                                )
                            }

                            // Bottom user profile & utility controls
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = userDisplayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (userEmail.isNotBlank()) {
                                            Text(
                                                text = userEmail,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = onToggleTheme,
                                        modifier = Modifier.testTag("drawer_toggle_theme")
                                    ) {
                                        Icon(
                                            imageVector = if (darkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                            contentDescription = "Toggle theme"
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            signOutCareVault(
                                                credentialManager = credentialManager,
                                                scope = scope,
                                                onBeforeSignOut = { viewModel.clearSessionSecurity() }
                                            )
                                        },
                                        modifier = Modifier.testTag("drawer_sign_out_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                                            contentDescription = stringResource(R.string.action_sign_out)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    topBar = {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.statusBarsPadding()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("open_drawer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Menu,
                                        contentDescription = stringResource(R.string.cd_open_drawer)
                                    )
                                }

                                // Centered calm ChatGPT-style title + E2EE/Offline status pill
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { showSecuritySheet = true }
                                        .testTag("top_vault_status_pill")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = filterState.selectedCategory?.displayName
                                                ?: if (filterState.pinnedOnly) "Pinned" else stringResource(R.string.app_name),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isOnline) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                        )
                                        Text(
                                            text = if (isOnline) "E2EE" else "Offline",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { showFetchHub = true },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("top_add_fetch_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DownloadForOffline,
                                        contentDescription = stringResource(R.string.cd_add_or_fetch)
                                    )
                                }
                            }
                        }
                    },
                    bottomBar = {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.widthIn(max = 680.dp)) {
                                ChatGptCommandBar(
                                    query = filterState.searchQuery,
                                    onQueryChange = viewModel::updateSearchQuery,
                                    onAddOrFetchClick = { showFetchHub = true },
                                    onSortFilterClick = { showSortDropdown = true }
                                )

                                DropdownMenu(
                                    expanded = showSortDropdown,
                                    onDismissRequest = { showSortDropdown = false }
                                ) {
                                    TimelineSortOption.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = option.label,
                                                    fontWeight = if (filterState.sortOption == option) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (filterState.sortOption == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            onClick = {
                                                viewModel.updateSortOption(option)
                                                showSortDropdown = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 680.dp)
                        ) {
                            if (!isOnline) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CloudOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "Offline mode — viewing local encrypted cache. Changes will sync automatically.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            when {
                                lockState == VaultLockState.NEEDS_PASSPHRASE -> {
                                    VaultPassphraseUnlockCard(
                                        isMutating = isMutating,
                                        onUnlock = { pass, cb ->
                                            viewModel.unlockVaultWithPassphrase(pass, cb)
                                        }
                                    )
                                }

                                recordsUiState is VaultRecordsUiState.Loading || lockState == VaultLockState.INITIALIZING -> {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(strokeWidth = 2.dp)
                                            Text(
                                                text = "Decrypting vault timeline…",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                recordsUiState is VaultRecordsUiState.Error -> {
                                    val msg = (recordsUiState as VaultRecordsUiState.Error).message
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(24.dp)
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = msg,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(16.dp)
                                            )
                                        }
                                    }
                                }

                                allLoadedRecords.isEmpty() -> {
                                    LazyColumn(
                                        contentPadding = PaddingValues(bottom = 24.dp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        item {
                                            EmptyVaultCanvas(
                                                onFetchWhatsApp = {
                                                    activeImportSourceType = ImportSourceType.WHATSAPP
                                                    activeImportLabel = "WhatsApp Documents"
                                                    showFetchHub = true
                                                },
                                                onImportGmailOrFiles = {
                                                    activeImportSourceType = ImportSourceType.GMAIL
                                                    activeImportLabel = "Gmail & Attachments"
                                                    showFetchHub = true
                                                },
                                                onPickPhotos = {
                                                    multiPhotoLauncher.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                },
                                                onAddManualRecord = {
                                                    destination = VaultDestination.Editor(null)
                                                }
                                            )
                                        }
                                    }
                                }

                                else -> {
                                    TimelineFilterStrip(
                                        filterState = filterState,
                                        availableYears = availableYears,
                                        onSelectRange = viewModel::updateRangeFilter,
                                        onSelectYear = viewModel::selectYearFilter,
                                        onOpenSortMenu = { showSortDropdown = true }
                                    )

                                    if (timelineGroups.isEmpty()) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(24.dp)
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "No matching records",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    text = "Try clearing your search or choosing a wider timeline range.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    } else {
                                        LazyColumn(
                                            contentPadding = PaddingValues(
                                                start = 16.dp,
                                                end = 16.dp,
                                                top = 6.dp,
                                                bottom = 28.dp
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("timeline_lazy_column")
                                        ) {
                                            timelineGroups.forEach { group ->
                                                item(key = "header_${group.monthKey}") {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(8.dp)
                                                                .clip(CircleShape)
                                                                .background(MaterialTheme.colorScheme.primary)
                                                        )
                                                        Text(
                                                            text = group.monthLabel,
                                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        HorizontalDivider(
                                                            color = MaterialTheme.colorScheme.outlineVariant,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                    }
                                                }
                                                items(group.records, key = { it.id }) { record ->
                                                    RecordTimelineCard(
                                                        record = record,
                                                        darkTheme = darkTheme,
                                                        onClick = { destination = VaultDestination.Detail(record.id) },
                                                        onShareClick = {
                                                            ReportImportHelper.launchShareSummaryIntent(context, record)
                                                        },
                                                        onPinClick = { viewModel.togglePin(record) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (showFetchHub) {
                FetchReportsHubSheet(
                    importSources = importSources,
                    onDismiss = { showFetchHub = false },
                    onRequestWhatsAppFolderScan = {
                        activeImportSourceType = ImportSourceType.WHATSAPP
                        activeImportLabel = "WhatsApp Documents"
                        folderTreeLauncher.launch(null)
                    },
                    onRequestGmailDocumentPick = {
                        activeImportSourceType = ImportSourceType.GMAIL
                        activeImportLabel = "Gmail & Attachments"
                        multiDocLauncher.launch(arrayOf("application/pdf", "image/*"))
                    },
                    onRequestMultiYearFolderScan = {
                        activeImportSourceType = ImportSourceType.FILES
                        activeImportLabel = "Archived Reports Folder"
                        folderTreeLauncher.launch(null)
                    },
                    onRequestPhotoPick = {
                        multiPhotoLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onAddManualRecord = {
                        destination = VaultDestination.Editor(null)
                    }
                )
            }

            if (pendingImports.isNotEmpty()) {
                PendingImportReviewSheet(
                    items = pendingImports,
                    isImporting = isMutating,
                    onToggleSelect = viewModel::togglePendingImportSelection,
                    onChangeCategory = viewModel::updatePendingImportCategory,
                    onConfirmImport = {
                        viewModel.commitPendingImports(
                            sourceType = activeImportSourceType,
                            sourceLabel = activeImportLabel,
                            onComplete = {}
                        )
                    },
                    onDismiss = viewModel::dismissPendingImports
                )
            }

            if (showSecuritySheet) {
                VaultSecuritySheet(
                    securitySummary = securitySummary,
                    isOnline = isOnline,
                    totalRecordsCount = allLoadedRecords.size,
                    isMutating = isMutating,
                    onEnablePassphrase = { pass, cb ->
                        viewModel.enablePassphraseProtection(pass, cb)
                    },
                    onShareAllTimelinePacket = {
                        val toShare = flatFilteredRecords.ifEmpty { allLoadedRecords }
                        if (toShare.isNotEmpty()) {
                            ReportImportHelper.launchShareTimelinePacketIntent(context, toShare)
                        }
                    },
                    onDismiss = { showSecuritySheet = false }
                )
            }
        }
    }
}

@Composable
private fun DrawerNavItem(
    icon: ImageVector,
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val bg = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else fg,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (count != null && count > 0) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
