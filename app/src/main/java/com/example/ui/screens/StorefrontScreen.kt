package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.R
import com.example.config.StoreConfig
import com.example.data.LocalDownloadRecord
import com.example.data.SortOption
import com.example.data.StoreApp
import com.example.data.UiState
import com.example.ui.components.StoreAppIconImage
import com.example.ui.components.StoreFooterBanner
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningContainer
import kotlinx.coroutines.delay

@Composable
fun StorefrontScreen(
    appsState: UiState<List<StoreApp>>,
    searchQuery: String,
    selectedSort: SortOption,
    favoriteAppIds: Set<String>,
    favoritesOnly: Boolean,
    downloadedVersions: Map<String, LocalDownloadRecord>,
    appsWithUpdates: List<Pair<StoreApp, LocalDownloadRecord>>,
    storeSelfUpdateApp: StoreApp?,
    activeDownloadProgressMap: Map<String, Float>,
    onSearchChange: (String) -> Unit,
    onSortSelect: (SortOption) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onToggleFavorite: (StoreApp) -> Unit,
    onAppClick: (StoreApp) -> Unit,
    onDownloadClick: (StoreApp) -> Unit,
    modifier: Modifier = Modifier
) {
    val totalAppsCount = (appsState as? UiState.Success)?.data?.size ?: 0
    val totalDownloads = (appsState as? UiState.Success)?.data?.sumOf { it.downloadsCount } ?: 0L

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val columns = when {
            maxWidth >= 900.dp -> 4
            maxWidth >= 600.dp -> 3
            else -> 2
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 1120.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Hero Banner
            item(span = { GridItemSpan(maxLineSpan) }, key = "hero_banner") {
                StoreHeroBanner(
                    appsCount = totalAppsCount,
                    totalDownloads = totalDownloads
                )
            }

            // 2. Self-Update Banner for Mr. Ali Store App itself
            if (storeSelfUpdateApp != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "self_update_banner") {
                    UpdateAvailableBanner(
                        title = "يوجد تحديث جديد لتطبيق متجر مستر علي",
                        appName = storeSelfUpdateApp.name,
                        newVersion = storeSelfUpdateApp.latestVersionName,
                        updateDate = StoreConfig.formatArabicDate(
                            storeSelfUpdateApp.lastVersionAt ?: storeSelfUpdateApp.updatedAt
                        ),
                        installedVersion = BuildConfig.VERSION_NAME,
                        onUpdateClick = { onDownloadClick(storeSelfUpdateApp) }
                    )
                }
            }

            // 4. Local Downloaded Apps Update Alerts
            if (appsWithUpdates.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "downloaded_updates_banner") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        appsWithUpdates.forEach { (app, localRec) ->
                            UpdateAvailableBanner(
                                title = "يوجد تحديث جديد",
                                appName = app.name,
                                newVersion = app.latestVersionName,
                                updateDate = StoreConfig.formatArabicDate(app.lastVersionAt ?: app.updatedAt),
                                installedVersion = localRec.versionName,
                                onUpdateClick = { onDownloadClick(app) }
                            )
                        }
                    }
                }
            }

            // 4. Fast Search Bar + Sort Controls
            item(span = { GridItemSpan(maxLineSpan) }, key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("ابحث عن تطبيق بالاسم أو الوصف...") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "بحث",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchChange("") },
                                    modifier = Modifier.testTag("clear_search_button")
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "مسح البحث")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("store_search_input")
                    )

                    // Sort row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sort,
                            contentDescription = "الفرز",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "الفرز:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "favorites_filter_chip") {
                                FilterChip(
                                    selected = favoritesOnly,
                                    onClick = onToggleFavoritesOnly,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (favoritesOnly) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                            contentDescription = null,
                                            tint = if (favoritesOnly) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            if (favoriteAppIds.isNotEmpty()) "المفضلة (${favoriteAppIds.size})" else "المفضلة"
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFFFEE2E2),
                                        selectedLabelColor = Color(0xFF991B1B),
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ),
                                    modifier = Modifier.testTag("filter_favorites_chip")
                                )
                            }
                            items(SortOption.entries, key = { it.name }) { opt ->
                                val active = opt == selectedSort
                                FilterChip(
                                    selected = active,
                                    onClick = { onSortSelect(opt) },
                                    label = { Text(opt.labelAr) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ),
                                    modifier = Modifier.testTag("sort_chip_${opt.name}")
                                )
                            }
                        }
                    }
                }
            }

            // 6. Storefront Content Grid / Loading / Empty / Error
            when (appsState) {
                is UiState.Loading -> {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "loading_state") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "جاري تحميل تطبيقات متجر مستر علي...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                is UiState.Error -> {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "error_state") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = appsState.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }

                is UiState.Success -> {
                    val list = appsState.data
                    if (list.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "empty_state") {
                            StoreEmptyStateCard(
                                hasActiveFilter = searchQuery.isNotBlank() || favoritesOnly,
                                onResetFilters = {
                                    onSearchChange("")
                                    if (favoritesOnly) onToggleFavoritesOnly()
                                }
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = list,
                            key = { _, app -> app.id }
                        ) { index, app ->
                            val localRec = downloadedVersions[app.id]
                            val hasUserUpdate = localRec != null && (
                                app.latestVersionCode > localRec.versionCode ||
                                    StoreConfig.compareSemanticVersions(app.latestVersionName, localRec.versionName) > 0
                                )
                            val hasRecentReleaseBadge = hasUserUpdate || app.versionsCount > 1L
                            val cardDownloadFraction = activeDownloadProgressMap[app.latestVersionId.ifBlank { "latest" }]
                            val isFavorite = app.id in favoriteAppIds

                            StaggeredAppGridCard(
                                index = index,
                                app = app,
                                isFavorite = isFavorite,
                                hasUserUpdate = hasUserUpdate,
                                hasRecentReleaseBadge = hasRecentReleaseBadge,
                                downloadFraction = cardDownloadFraction,
                                onCardClick = { onAppClick(app) },
                                onDownloadClick = { onDownloadClick(app) },
                                onFavoriteClick = { onToggleFavorite(app) }
                            )
                        }
                    }
                }
            }

            // 7. Footer Signature (✪Mister Ali)
            item(span = { GridItemSpan(maxLineSpan) }, key = "footer_banner") {
                StoreFooterBanner()
            }
        }
    }
}

@Composable
private fun StoreHeroBanner(
    appsCount: Int,
    totalDownloads: Long
) {
    val context = LocalContext.current
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_store_hero_1798636461664)
    } else null

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(R.drawable.img_store_hero_1798636461664)
                    .crossfade(250)
                    .build(),
                contentDescription = "بانر متجر مستر علي",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Soft legible scrim from right (RTL start)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xF0FFFFFF),
                                Color(0xDCF0F9FF),
                                Color(0x66E0F2FE)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF0480BE),
                        shadowElevation = 3.dp,
                        modifier = Modifier.size(52.dp)
                    ) {
                        AsyncImage(
                            model = R.drawable.ic_store_icon_clean,
                            contentDescription = "شعار متجر مستر علي",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Column {
                        Text(
                            text = StoreConfig.STORE_NAME_AR,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "تطبيقاتي الخاصة بإصداراتها الرسمية وتحديثاتها الفورية",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeroMetricPill(
                        icon = Icons.Filled.Apps,
                        label = "$appsCount تطبيق"
                    )
                    HeroMetricPill(
                        icon = Icons.Filled.CloudDownload,
                        label = "${StoreConfig.formatDownloadCount(totalDownloads)} تحميل"
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroMetricPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun StaggeredAppGridCard(
    index: Int,
    app: StoreApp,
    isFavorite: Boolean,
    hasUserUpdate: Boolean,
    hasRecentReleaseBadge: Boolean,
    downloadFraction: Float?,
    onCardClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onFavoriteClick: () -> Unit
) {
    // Progressive staggered appearance so cards glide in smoothly one after another
    var visible by remember(app.id) { mutableStateOf(false) }
    LaunchedEffect(app.id) {
        delay((index.coerceAtMost(8) * 45L))
        visible = true
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)) +
            slideInVertically(animationSpec = tween(240), initialOffsetY = { it / 8 })
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onCardClick)
                .testTag("app_grid_card_${app.id}"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = if (hasUserUpdate) 1.5.dp else 1.dp,
                color = if (hasUserUpdate) WarningAmber else MaterialTheme.colorScheme.outlineVariant
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Header: Icon + Update Badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    StoreAppIconImage(
                        iconUrl = app.iconUrl,
                        appName = app.name,
                        size = 56.dp,
                        cornerRadius = 15.dp
                    )
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "v${app.latestVersionName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        if (hasUserUpdate) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = WarningContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SystemUpdate,
                                        contentDescription = "يوجد تحديث جديد",
                                        tint = WarningAmber,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "تحديث جديد",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF92400E),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else if (hasRecentReleaseBadge) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.NewReleases,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "محدّث",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                        }
                    }
                }

                // Name + Category
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = app.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Metadata rows: File Size, Update Date, Downloads
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    MetaMiniRow(
                        icon = Icons.Filled.Storage,
                        text = StoreConfig.formatFileSize(app.latestApkSizeBytes)
                    )
                    MetaMiniRow(
                        icon = Icons.Filled.Schedule,
                        text = StoreConfig.formatArabicDate(app.lastVersionAt ?: app.updatedAt)
                    )
                    MetaMiniRow(
                        icon = Icons.Filled.CloudDownload,
                        text = "${StoreConfig.formatDownloadCount(app.downloadsCount)} تحميل"
                    )
                }

                if (downloadFraction != null) {
                    LinearProgressIndicator(
                        progress = { downloadFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                }

                // Download / Update Button + Favorite Button side by side
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onDownloadClick,
                        enabled = downloadFraction == null,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasUserUpdate) WarningAmber else MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("download_app_card_button_${app.id}")
                    ) {
                        Icon(
                            imageVector = if (hasUserUpdate) Icons.Filled.SystemUpdate else Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when {
                                downloadFraction != null -> "${(downloadFraction * 100).toInt()}%"
                                hasUserUpdate -> "تحديث"
                                else -> "تحميل"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onFavoriteClick,
                        modifier = Modifier.testTag("favorite_app_card_button_${app.id}")
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isFavorite) Color(0xFFFEE2E2) else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (isFavorite) Color(0xFFFCA5A5) else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = if (isFavorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                                    tint = if (isFavorite) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaMiniRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StoreEmptyStateCard(
    hasActiveFilter: Boolean,
    onResetFilters: () -> Unit
) {
    val context = LocalContext.current
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_store_1798636459225)
    } else null

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(R.drawable.img_empty_store_1798636459225)
                    .crossfade(220)
                    .build(),
                contentDescription = "لا توجد تطبيقات حالياً",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(16.dp))
            )

            Text(
                text = if (hasActiveFilter) {
                    "لا توجد نتائج مطابقة للبحث"
                } else {
                    "لا توجد تطبيقات منشورة بعد في متجر مستر علي"
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = if (hasActiveFilter) {
                    "جرّب مسح نص البحث لاستعراض كافة التطبيقات."
                } else {
                    "سيتم إضافة التطبيقات قريباً، تفقّد المتجر لاحقاً."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (hasActiveFilter) {
                Button(onClick = onResetFilters, modifier = Modifier.testTag("reset_filters_button")) {
                    Text("عرض جميع التطبيقات")
                }
            }
        }
    }
}
