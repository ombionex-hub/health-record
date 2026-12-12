package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.HealthRecord
import com.example.model.RecordCategory
import com.example.model.RecordSource
import com.example.model.TimelineRangeFilter
import com.example.model.TimelineSortOption
import com.example.ui.theme.AlertRed
import com.example.ui.theme.CategoryDiagnosticAccent
import com.example.ui.theme.CategoryDiagnosticTintDark
import com.example.ui.theme.CategoryDiagnosticTintLight
import com.example.ui.theme.CategoryImagingAccent
import com.example.ui.theme.CategoryImagingTintDark
import com.example.ui.theme.CategoryImagingTintLight
import com.example.ui.theme.CategoryLabAccent
import com.example.ui.theme.CategoryLabTintDark
import com.example.ui.theme.CategoryLabTintLight
import com.example.ui.theme.CategoryPrescriptionAccent
import com.example.ui.theme.CategoryPrescriptionTintDark
import com.example.ui.theme.CategoryPrescriptionTintLight
import com.example.ui.theme.CategoryVaccineAccent
import com.example.ui.theme.CategoryVaccineTintDark
import com.example.ui.theme.CategoryVaccineTintLight
import com.example.viewmodel.VaultFilterState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CategoryVisualStyle(
    val icon: ImageVector,
    val accent: Color,
    val container: Color
)

@Composable
fun categoryStyle(category: RecordCategory, darkTheme: Boolean = isSystemInDarkTheme()): CategoryVisualStyle {
    return when (category) {
        RecordCategory.LAB_TEST -> CategoryVisualStyle(
            icon = Icons.Outlined.Biotech,
            accent = CategoryLabAccent,
            container = if (darkTheme) CategoryLabTintDark else CategoryLabTintLight
        )
        RecordCategory.PRESCRIPTION -> CategoryVisualStyle(
            icon = Icons.Outlined.Medication,
            accent = CategoryPrescriptionAccent,
            container = if (darkTheme) CategoryPrescriptionTintDark else CategoryPrescriptionTintLight
        )
        RecordCategory.DIAGNOSTIC_REPORT -> CategoryVisualStyle(
            icon = Icons.Outlined.MonitorHeart,
            accent = CategoryDiagnosticAccent,
            container = if (darkTheme) CategoryDiagnosticTintDark else CategoryDiagnosticTintLight
        )
        RecordCategory.IMAGING -> CategoryVisualStyle(
            icon = Icons.Outlined.Image,
            accent = CategoryImagingAccent,
            container = if (darkTheme) CategoryImagingTintDark else CategoryImagingTintLight
        )
        RecordCategory.VACCINATION -> CategoryVisualStyle(
            icon = Icons.Outlined.Vaccines,
            accent = CategoryVaccineAccent,
            container = if (darkTheme) CategoryVaccineTintDark else CategoryVaccineTintLight
        )
        RecordCategory.OTHER -> CategoryVisualStyle(
            icon = Icons.Outlined.MedicalInformation,
            accent = MaterialTheme.colorScheme.onSurfaceVariant,
            container = MaterialTheme.colorScheme.surfaceContainer
        )
    }
}

fun formatClinicalDate(epochMillis: Long): String {
    return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(epochMillis))
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    return if (kb < 1024.0) "${kb.toInt()} KB" else String.format(Locale.US, "%.1f MB", kb / 1024.0)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordTimelineCard(
    record: HealthRecord,
    darkTheme: Boolean,
    onClick: () -> Unit,
    onShareClick: () -> Unit,
    onPinClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = categoryStyle(record.category, darkTheme)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("record_card_${record.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = style.container,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = style.icon,
                                contentDescription = null,
                                tint = style.accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = record.category.shortLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = style.accent
                            )
                        }
                    }

                    Text(
                        text = formatClinicalDate(record.recordDateMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (record.source != RecordSource.MANUAL) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = record.source.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onPinClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .testTag("pin_record_${record.id}")
                    ) {
                        Icon(
                            imageVector = if (record.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                            contentDescription = stringResource(R.string.cd_pin_record),
                            tint = if (record.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onShareClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .testTag("share_record_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.cd_share_record),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (record.locked) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = record.payload.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val metaLine = listOf(record.payload.providerName, record.payload.facilityName)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            if (metaLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (record.payload.summary.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = record.payload.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (record.payload.biomarkers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    record.payload.biomarkers.take(3).forEach { bio ->
                        val chipBorder = if (bio.abnormal) AlertRed.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
                        val chipBg = if (bio.abnormal) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceContainer
                        val valueColor = if (bio.abnormal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        Surface(
                            color = chipBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, chipBorder)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = bio.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${bio.value}${if (bio.unit.isNotBlank()) " ${bio.unit}" else ""}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = valueColor
                                )
                            }
                        }
                    }
                }
            }

            if (record.hasAttachment && !record.payload.attachmentName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AttachFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = record.payload.attachmentName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val sizeStr = formatFileSize(record.payload.attachmentSizeBytes)
                        if (sizeStr.isNotBlank()) {
                            Text(
                                text = "• $sizeStr",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TimelineFilterStrip(
    filterState: VaultFilterState,
    availableYears: List<Int>,
    onSelectRange: (TimelineRangeFilter) -> Unit,
    onSelectYear: (Int?) -> Unit,
    onOpenSortMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        // Sort pill
        FilterPillChip(
            label = filterState.sortOption.label,
            selected = filterState.sortOption != TimelineSortOption.NEWEST_FIRST,
            leadingIcon = Icons.Outlined.Tune,
            onClick = onOpenSortMenu,
            testTag = "timeline_sort_chip"
        )

        // Year jump pills for longer timelines
        if (availableYears.size > 1) {
            availableYears.forEach { year ->
                FilterPillChip(
                    label = year.toString(),
                    selected = filterState.selectedYear == year,
                    onClick = {
                        onSelectYear(if (filterState.selectedYear == year) null else year)
                    },
                    testTag = "year_filter_$year"
                )
            }
        }

        // Timeline range filters
        TimelineRangeFilter.entries.forEach { range ->
            val isSelected = filterState.selectedYear == null && filterState.rangeFilter == range
            FilterPillChip(
                label = range.label,
                selected = isSelected,
                onClick = { onSelectRange(range) },
                testTag = "range_filter_${range.name.lowercase()}"
            )
        }
    }
}

@Composable
fun FilterPillChip(
    label: String,
    selected: Boolean,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit,
    testTag: String
) {
    val bg = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surfaceContainer
    val fg = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant
    val border = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outline

    Surface(
        color = bg,
        shape = CircleShape,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg
            )
        }
    }
}

/**
 * Floating ChatGPT-style bottom command & search bar with instant attach/fetch (+) and filter actions.
 */
@Composable
fun ChatGptCommandBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onAddOrFetchClick: () -> Unit,
    onSortFilterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                IconButton(
                    onClick = onAddOrFetchClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("command_bar_add_button")
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.onBackground,
                        shape = CircleShape,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = stringResource(R.string.cd_add_or_fetch),
                                tint = MaterialTheme.colorScheme.background,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("search_records_input")
                    )
                }

                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("clear_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.cd_clear_search),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = onSortFilterClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("command_bar_filter_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.cd_sort_filter),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * ChatGPT-inspired calm empty canvas with 4 clean starter prompt cards for fetching or adding reports.
 */
@Composable
fun EmptyVaultCanvas(
    onFetchWhatsApp: () -> Unit,
    onImportGmailOrFiles: () -> Unit,
    onPickPhotos: () -> Unit,
    onAddManualRecord: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_vault_hero_1797074943043),
                contentDescription = stringResource(R.string.cd_vault_hero),
                contentScale = ContentScale.Crop
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = stringResource(R.string.empty_vault_greeting),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = stringResource(R.string.empty_vault_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(22.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            StarterActionCard(
                icon = Icons.Outlined.Forum,
                title = "Fetch WhatsApp",
                subtitle = "Scan lab PDFs with permission",
                onClick = onFetchWhatsApp,
                testTag = "starter_fetch_whatsapp",
                modifier = Modifier.weight(1f)
            )
            StarterActionCard(
                icon = Icons.Outlined.Email,
                title = "Import Gmail / PDFs",
                subtitle = "Pull reports & attachments",
                onClick = onImportGmailOrFiles,
                testTag = "starter_import_gmail",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            StarterActionCard(
                icon = Icons.Outlined.PhotoLibrary,
                title = "Prescription Photos",
                subtitle = "Pick scans from gallery",
                onClick = onPickPhotos,
                testTag = "starter_pick_photos",
                modifier = Modifier.weight(1f)
            )
            StarterActionCard(
                icon = Icons.Outlined.Description,
                title = "Add Manual Record",
                subtitle = "Log lab values & notes",
                onClick = onAddManualRecord,
                testTag = "starter_add_manual",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StarterActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
