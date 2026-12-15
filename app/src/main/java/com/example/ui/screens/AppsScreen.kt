package com.example.ui.screens

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.InstalledAppInfo
import com.example.ui.components.InstalledAppIcon
import com.example.ui.components.NothingDotTab
import com.example.ui.components.NothingHairlineDivider
import com.example.ui.components.NothingSwitch
import com.example.ui.theme.NothingRed
import com.example.viewmodel.AppListFilter
import com.example.viewmodel.MainUiState

@Composable
fun AppsScreen(
    uiState: MainUiState,
    iconLoader: (String) -> Drawable?,
    onSearchChange: (String) -> Unit,
    onFilterChange: (AppListFilter) -> Unit,
    onToggleApp: (String) -> Unit,
    onSelectAllVisible: () -> Unit,
    onSelectSocialOnly: () -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedPackages = uiState.persisted.selectedPackages
    val socialCount = remember(uiState.installedApps) {
        uiState.installedApps.count { it.isSocialMedia }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            Spacer(modifier = Modifier.height(20.dp))

            // Minimal Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = "APPS",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = String.format("%02d SELECTED", selectedPackages.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.persisted.isSilenced) NothingRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Seamless Borderless Matte Search Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search apps",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (uiState.searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.apps_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BasicTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(NothingRed),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("apps_search_input")
                    )
                }
                if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchChange("") },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Clean Dot Tabs + Quiet Batch Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    NothingDotTab(
                        label = "ALL",
                        selected = uiState.appFilter == AppListFilter.ALL,
                        onClick = { onFilterChange(AppListFilter.ALL) },
                        modifier = Modifier.testTag("filter_all")
                    )
                    NothingDotTab(
                        label = "SOCIAL ($socialCount)",
                        selected = uiState.appFilter == AppListFilter.SOCIAL,
                        onClick = { onFilterChange(AppListFilter.SOCIAL) },
                        modifier = Modifier.testTag("filter_social")
                    )
                    NothingDotTab(
                        label = "SELECTED",
                        selected = uiState.appFilter == AppListFilter.SELECTED,
                        useRedDot = uiState.persisted.isSilenced,
                        onClick = { onFilterChange(AppListFilter.SELECTED) },
                        modifier = Modifier.testTag("filter_selected")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = "SELECT ALL",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onSelectAllVisible)
                            .padding(vertical = 6.dp)
                            .testTag("batch_select_all")
                    )
                    Text(
                        text = "SOCIAL ONLY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onSelectSocialOnly)
                            .padding(vertical = 6.dp)
                            .testTag("batch_select_social")
                    )
                }

                Text(
                    text = "CLEAR",
                    style = MaterialTheme.typography.labelSmall,
                    color = NothingRed,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClearSelection)
                        .padding(vertical = 6.dp)
                        .testTag("batch_clear_all")
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Frameless Airy Nothing OS App List
            if (uiState.isLoadingApps) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onBackground,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else if (uiState.filteredApps.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.apps_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surface),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    itemsIndexed(
                        items = uiState.filteredApps,
                        key = { _, app -> app.packageName }
                    ) { index, app ->
                        val isSelected = app.packageName in selectedPackages
                        AppSelectionRow(
                            app = app,
                            isSelected = isSelected,
                            isSilencedActive = uiState.persisted.isSilenced,
                            iconDrawable = remember(app.packageName) { iconLoader(app.packageName) },
                            onToggle = { onToggleApp(app.packageName) }
                        )
                        if (index < uiState.filteredApps.lastIndex) {
                            NothingHairlineDivider(
                                modifier = Modifier.padding(start = 70.dp, end = 18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AppSelectionRow(
    app: InstalledAppInfo,
    isSelected: Boolean,
    isSilencedActive: Boolean,
    iconDrawable: Drawable?,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 13.dp)
            .testTag("app_row_${app.packageName}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        InstalledAppIcon(
            drawable = iconDrawable,
            label = app.label,
            size = 40.dp
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (app.isSocialMedia) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
            }
            if (app.isSocialMedia) {
                Text(
                    text = "Social media",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        NothingSwitch(
            checked = isSelected,
            onCheckedChange = { onToggle() },
            useRedWhenChecked = isSilencedActive,
            modifier = Modifier.testTag("app_switch_${app.packageName}")
        )
    }
}
