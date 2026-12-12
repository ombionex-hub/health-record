package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.EnhancedEncryption
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ImportSourceDoc
import com.example.model.ImportSourceType
import com.example.model.PendingImportItem
import com.example.model.RecordCategory
import com.example.viewmodel.VaultSecuritySummary

/**
 * Bottom sheet for fetching healthcare reports from WhatsApp, Gmail, Device Folders,
 * Photos, or manual entry — always explaining and requesting user permission first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FetchReportsHubSheet(
    importSources: List<ImportSourceDoc>,
    onDismiss: () -> Unit,
    onRequestWhatsAppFolderScan: () -> Unit,
    onRequestGmailDocumentPick: () -> Unit,
    onRequestMultiYearFolderScan: () -> Unit,
    onRequestPhotoPick: () -> Unit,
    onAddManualRecord: () -> Unit
) {
    var pendingPermissionPrompt by remember { mutableStateOf<ImportSourceType?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Fetch or Add Reports",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "CareVault only reads files you explicitly grant permission to access, extracts clinical dates across your timeline, and encrypts everything on-device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            val whatsappCount = importSources.firstOrNull { it.sourceType == ImportSourceType.WHATSAPP.name }?.recordsImportedCount ?: 0L
            val gmailCount = importSources.firstOrNull { it.sourceType == ImportSourceType.GMAIL.name }?.recordsImportedCount ?: 0L
            val filesCount = importSources.firstOrNull { it.sourceType == ImportSourceType.FILES.name }?.recordsImportedCount ?: 0L

            ImportConnectorCard(
                icon = Icons.Outlined.Forum,
                title = "Fetch from WhatsApp",
                subtitle = "Grant permission to scan WhatsApp Documents folder across months & years for lab PDFs and prescriptions.",
                badgeText = if (whatsappCount > 0) "$whatsappCount imported" else "Permission required",
                onClick = { pendingPermissionPrompt = ImportSourceType.WHATSAPP },
                testTag = "hub_fetch_whatsapp"
            )

            ImportConnectorCard(
                icon = Icons.Outlined.Email,
                title = "Fetch from Gmail & Attachments",
                subtitle = "Select diagnostic reports from Gmail, Google Drive, or Downloads via Android's secure document picker.",
                badgeText = if (gmailCount > 0) "$gmailCount imported" else "Multi-select PDFs",
                onClick = { pendingPermissionPrompt = ImportSourceType.GMAIL },
                testTag = "hub_fetch_gmail"
            )

            ImportConnectorCard(
                icon = Icons.Outlined.FolderOpen,
                title = "Scan Multi-Year Timeline Folder",
                subtitle = "Choose any folder of archived medical PDFs/images to auto-date and sort chronologically.",
                badgeText = if (filesCount > 0) "$filesCount imported" else "Longer timeline",
                onClick = { pendingPermissionPrompt = ImportSourceType.FILES },
                testTag = "hub_scan_folder"
            )

            ImportConnectorCard(
                icon = Icons.Outlined.PhotoLibrary,
                title = "Import Prescription & Lab Photos",
                subtitle = "Select photos with Android's zero-permission Photo Picker.",
                badgeText = "Zero-permission",
                onClick = {
                    onDismiss()
                    onRequestPhotoPick()
                },
                testTag = "hub_pick_photos"
            )

            ImportConnectorCard(
                icon = Icons.Outlined.Description,
                title = "Create Manual Record",
                subtitle = "Enter lab biomarkers, doctor prescriptions, or clinic notes directly.",
                badgeText = "Manual",
                onClick = {
                    onDismiss()
                    onAddManualRecord()
                },
                testTag = "hub_manual_record"
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Tip: Inside WhatsApp, Gmail, or any lab portal app, tap Share -> CareVault to pull reports directly into your encrypted timeline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }

    // Explicit User Permission Rationale Dialog before launching Android SAF folder/document access
    val requestedType = pendingPermissionPrompt
    if (requestedType != null) {
        val (dialogTitle, dialogBody, ctaLabel) = when (requestedType) {
            ImportSourceType.WHATSAPP -> Triple(
                "Allow WhatsApp Report Access?",
                "CareVault will open Android's secure folder picker so you can select your WhatsApp Documents or Media folder. CareVault only reads PDF and image reports inside the folder you choose, sorts them by date across your timeline, and encrypts them locally.",
                "Grant & Select Folder"
            )
            ImportSourceType.GMAIL -> Triple(
                "Import Reports from Gmail / Drive?",
                "CareVault will open Android's secure file picker so you can choose medical PDFs or images from Gmail attachments, Google Drive, or Downloads. You can review every file before it is encrypted into CareVault.",
                "Allow & Pick Reports"
            )
            else -> Triple(
                "Allow Multi-Year Folder Scan?",
                "CareVault will request read access to the specific folder you choose in Android's Storage Access Framework so it can discover historical lab reports and sort them chronologically across years.",
                "Grant Folder Access"
            )
        }

        AlertDialog(
            onDismissRequest = { pendingPermissionPrompt = null },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.EnhancedEncryption,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(dialogTitle) },
            text = { Text(dialogBody, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPermissionPrompt = null
                        onDismiss()
                        when (requestedType) {
                            ImportSourceType.WHATSAPP -> onRequestWhatsAppFolderScan()
                            ImportSourceType.GMAIL -> onRequestGmailDocumentPick()
                            else -> onRequestMultiYearFolderScan()
                        }
                    },
                    modifier = Modifier.testTag("confirm_source_permission_button")
                ) {
                    Text(ctaLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPermissionPrompt = null }) {
                    Text("Not Now")
                }
            }
        )
    }
}

@Composable
private fun ImportConnectorCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Interactive batch permission & timeline review sheet shown whenever reports are fetched
 * from WhatsApp, Gmail, Device Folders, Photos, or Android Share -> CareVault.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingImportReviewSheet(
    items: List<PendingImportItem>,
    isImporting: Boolean,
    onToggleSelect: (String) -> Unit,
    onChangeCategory: (String, RecordCategory) -> Unit,
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val selectedCount = items.count { it.selected }
    val earliestDate = items.minOfOrNull { it.detectedDateMillis }
    val latestDate = items.maxOfOrNull { it.detectedDateMillis }

    ModalBottomSheet(
        onDismissRequest = { if (!isImporting) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.EnhancedEncryption,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Confirm Permission & Import (${items.size})",
                    style = MaterialTheme.typography.titleLarge
                )
            }

            if (earliestDate != null && latestDate != null) {
                val rangeText = if (formatClinicalDate(earliestDate) == formatClinicalDate(latestDate)) {
                    "Detected date: ${formatClinicalDate(latestDate)}"
                } else {
                    "Timeline span sorted: ${formatClinicalDate(earliestDate)} — ${formatClinicalDate(latestDate)}"
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = rangeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
            ) {
                items(items, key = { it.uriString }) { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = item.selected,
                                    onCheckedChange = { onToggleSelect(item.uriString) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.suggestedTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${formatClinicalDate(item.detectedDateMillis)} • ${item.suggestedSource.displayName} • ${formatFileSize(item.sizeBytes).ifBlank { item.fileName }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = 12.dp)
                            ) {
                                RecordCategory.entries.take(5).forEach { cat ->
                                    FilterPillChip(
                                        label = cat.shortLabel,
                                        selected = item.suggestedCategory == cat,
                                        onClick = { onChangeCategory(item.uriString, cat) },
                                        testTag = "pending_cat_${cat.name.lowercase()}"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isImporting,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onConfirmImport,
                    enabled = selectedCount > 0 && !isImporting,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onBackground,
                        contentColor = MaterialTheme.colorScheme.background
                    ),
                    modifier = Modifier
                        .weight(1.6f)
                        .testTag("confirm_import_button")
                ) {
                    if (isImporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.background,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Encrypting…")
                    } else {
                        Text("Encrypt & Import ($selectedCount)")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/**
 * End-to-End Encryption, Offline Access & Recovery Passphrase management sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultSecuritySheet(
    securitySummary: VaultSecuritySummary,
    isOnline: Boolean,
    totalRecordsCount: Int,
    isMutating: Boolean,
    onEnablePassphrase: (String, (Boolean, String) -> Unit) -> Unit,
    onShareAllTimelinePacket: () -> Unit,
    onDismiss: () -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Encryption & Offline Vault",
                style = MaterialTheme.typography.titleLarge
            )

            // Status summary card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isOnline) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = if (isOnline) "Online • Encrypted Sync Active" else "Offline Mode • Local Cache Active",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "$totalRecordsCount records cached offline • ${securitySummary.encryptedFileCount} encrypted files (${formatFileSize(securitySummary.encryptedStorageBytes).ifBlank { "0 KB" }})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "AES-256-GCM Vault Key",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Fingerprint: ${securitySummary.keyFingerprint.ifBlank { "Initializing…" }} • ${if (securitySummary.passphraseProtected) "Passphrase Protected" else "Hardware Keystore Wrapped"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Recovery Passphrase setup / rotation
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (securitySummary.passphraseProtected) "Update Recovery Passphrase" else "Set Cross-Device Recovery Passphrase",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Derives your 256-bit key via PBKDF2-SHA256 (120,000 iterations) and re-encrypts records so you can unlock them on any device. Never stored on servers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Recovery Passphrase (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_passphrase_input")
                )
                OutlinedTextField(
                    value = confirmPassphrase,
                    onValueChange = { confirmPassphrase = it },
                    label = { Text("Confirm Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (feedbackMessage != null) {
                    Text(
                        text = feedbackMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (feedbackError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }

                Button(
                    onClick = {
                        if (passphrase.length < 6) {
                            feedbackError = true
                            feedbackMessage = "Use at least 6 characters."
                            return@Button
                        }
                        if (passphrase != confirmPassphrase) {
                            feedbackError = true
                            feedbackMessage = "Passphrases do not match."
                            return@Button
                        }
                        feedbackMessage = null
                        onEnablePassphrase(passphrase) { ok, msg ->
                            feedbackError = !ok
                            feedbackMessage = msg
                            if (ok) {
                                passphrase = ""
                                confirmPassphrase = ""
                            }
                        }
                    },
                    enabled = !isMutating && passphrase.isNotEmpty(),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_passphrase_button")
                ) {
                    if (isMutating) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply & Re-Encrypt Vault")
                    }
                }
            }

            if (totalRecordsCount > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onShareAllTimelinePacket()
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("share_timeline_packet_button")
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share Full Timeline Summary Packet")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

/**
 * Unlock gate shown when signing in on a new device whose CareVault is protected by a recovery passphrase.
 */
@Composable
fun VaultPassphraseUnlockCard(
    isMutating: Boolean,
    onUnlock: (String, (Boolean, String?) -> Unit) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(22.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = "Unlock Your Encrypted Vault",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Enter your CareVault recovery passphrase to decrypt your synced healthcare records on this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Recovery Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlock_passphrase_input")
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Button(
                    onClick = {
                        errorMsg = null
                        onUnlock(passphrase) { ok, msg ->
                            if (!ok) errorMsg = msg
                        }
                    },
                    enabled = !isMutating && passphrase.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("unlock_vault_button")
                ) {
                    if (isMutating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Unlock Vault")
                    }
                }
            }
        }
    }
}
