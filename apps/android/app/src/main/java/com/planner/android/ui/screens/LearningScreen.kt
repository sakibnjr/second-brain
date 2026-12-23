package com.planner.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.planner.android.data.models.LearningResourceEntity
import com.planner.android.ui.utils.LearningPlatforms
import com.planner.android.ui.theme.LocalSecondBrainColors
import com.planner.android.ui.theme.editorialOutlineFieldColors
import com.planner.android.ui.theme.editorialSearchFieldColors
import com.planner.android.ui.viewmodels.LearningViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearningScreen(
    viewModel: LearningViewModel,
    showAddDialog: Boolean = false,
    onDismissAddDialog: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    targetResourceId: String? = null,
    onTargetResourceShown: () -> Unit = {}
) {
    val resources by viewModel.resources.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val context = LocalContext.current

    var internalShowAddDialog by rememberSaveable { mutableStateOf(false) }
    val isAddDialogVisible = showAddDialog || internalShowAddDialog

    val platformFilter by viewModel.platformFilter.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val statusFilter by viewModel.statusFilter.collectAsState()
    val platforms = remember(resources) {
        resources
            .map { LearningPlatforms.fromResource(it.provider, it.url) }
            .distinctBy { it.key }
            .sortedBy { it.label.lowercase() }
    }
    val visibleResources = remember(resources, platformFilter, searchQuery, statusFilter) {
        val query = searchQuery.trim()
        resources.filter { resource ->
            val platformMatches = platformFilter == null ||
                    LearningPlatforms.fromResource(resource.provider, resource.url).key == platformFilter
            val statusMatches = statusFilter == "all" || resource.status == statusFilter
            val queryMatches = query.isEmpty() ||
                    resource.title.contains(query, ignoreCase = true) ||
                    resource.url?.contains(query, ignoreCase = true) == true ||
                    resource.provider?.contains(query, ignoreCase = true) == true
            platformMatches && statusMatches && queryMatches
        }
    }
    LaunchedEffect(platforms, platformFilter) {
        if (platformFilter != null && platforms.none { it.key == platformFilter }) {
            viewModel.setPlatformFilter(null)
        }
    }
    LaunchedEffect(targetResourceId, visibleResources, isLoading) {
        val targetId = targetResourceId ?: return@LaunchedEffect
        if (isLoading) return@LaunchedEffect
        val targetIndex = visibleResources.indexOfFirst { it.id == targetId }
        if (targetIndex >= 0) {
            listState.animateScrollToItem(targetIndex)
        }
        onTargetResourceShown()
    }

    fun clearFilters() {
        viewModel.setSearchQuery("")
        viewModel.setPlatformFilter(null)
        viewModel.setStatusFilter("all")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
            Spacer(modifier = Modifier.height(2.dp))

            if (resources.isNotEmpty() || searchQuery.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Search saved links...", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = editorialSearchFieldColors(),
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    }
                )
            }

            if (resources.isNotEmpty()) {
                val statusFilters = listOf(
                    "all" to "All",
                    "in_progress" to "Active",
                    "planned" to "Planned",
                    "paused" to "Paused",
                    "completed" to "Done"
                )
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(statusFilters) { (key, label) ->
                        FilterChip(
                            selected = statusFilter == key,
                            onClick = { viewModel.setStatusFilter(key) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(label) }
                        )
                    }
                }
            }

            if (platforms.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = platformFilter == null,
                            onClick = { viewModel.setPlatformFilter(null) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text("All platforms") }
                        )
                    }
                    items(platforms, key = { it.key }) { platform ->
                        FilterChip(
                            selected = platformFilter == platform.key,
                            onClick = { viewModel.setPlatformFilter(platform.key) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(platform.label) }
                        )
                    }
                }
            }

            // 1. Resources List or Empty State
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (resources.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = LocalSecondBrainColors.current.success.copy(alpha = 0.12f),
                            modifier = Modifier.size(54.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.MenuBook,
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                    tint = LocalSecondBrainColors.current.success
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Nothing saved yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Share course videos, reels, or links from any app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FilledTonalButton(
                            onClick = { internalShowAddDialog = true },
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add learning resource")
                        }
                    }
                }
            } else if (visibleResources.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No saved links match these filters.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { clearFilters() }) {
                            Text("Clear filters")
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visibleResources, key = { it.id }) { resource ->
                        LearningCardItem(
                            resource = resource,
                            onUpdateProgress = { newProgress -> viewModel.updateProgress(resource.id, newProgress) },
                            onDelete = { viewModel.deleteResource(resource.id) },
                            onOpenUrl = { url ->
                                try {
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse(LearningPlatforms.normalizedUrl(url) ?: url)
                                    )
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    Toast.makeText(
                                        context,
                                        "No app can open this link",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                    item {
                        Spacer(modifier = Modifier.height(84.dp)) // Padding for bottom bar & FAB
                    }
                }
            }
        }

        if (isAddDialogVisible) {
            AddCourseDialog(
                onDismiss = {
                    internalShowAddDialog = false
                    onDismissAddDialog()
                },
                onConfirm = { title, url, provider ->
                    viewModel.createResource(title, url, provider)
                    internalShowAddDialog = false
                    onDismissAddDialog()
                }
            )
        }
    }

@Composable
fun LearningCardItem(
    resource: LearningResourceEntity,
    onUpdateProgress: (Int) -> Unit,
    onDelete: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val isFinished = resource.progressPercent >= 100
    val platform = remember(resource.provider, resource.url) {
        LearningPlatforms.fromResource(resource.provider, resource.url)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resource.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = platform.label.uppercase(),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        if (!resource.url.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
                                    .clickable { onOpenUrl(resource.url) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        Icons.Default.OpenInNew,
                                        contentDescription = "Open Link",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "Open Link",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${resource.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Progress Bar & Percentage
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LinearProgressIndicator(
                    progress = { resource.progressPercent / 100f },
                    modifier = Modifier
                        .weight(1f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (isFinished) LocalSecondBrainColors.current.success else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Text(
                    text = "${resource.progressPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (isFinished) LocalSecondBrainColors.current.success else MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Progress Buttons (-10%, +10%, Complete)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Adjust: ",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    onClick = { onUpdateProgress(resource.progressPercent - 10) },
                    enabled = resource.progressPercent > 0,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("-10%", fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = { onUpdateProgress(resource.progressPercent + 10) },
                    enabled = resource.progressPercent < 100,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("+10%", fontSize = 12.sp)
                }
                if (!isFinished) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        onClick = { onUpdateProgress(100) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Done", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun AddCourseDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String?, String?) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var provider by rememberSaveable { mutableStateOf<String?>(null) }
    val normalizedUrl = LearningPlatforms.normalizedUrl(url)
    val isUrlValid = normalizedUrl == null || runCatching {
        val uri = Uri.parse(normalizedUrl)
        (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) &&
            !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Add Learning Resource",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text("Course, video, or post title *", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = editorialOutlineFieldColors()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("Resource URL (optional)", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = editorialOutlineFieldColors()
                )
                if (!isUrlValid) {
                    Text(
                        text = "Enter a valid HTTP/HTTPS URL",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Text("Provider / Type:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                val providers = listOf(
                    "Auto",
                    "YouTube",
                    "Coursera",
                    "Udemy",
                    "Frontend Masters",
                    "Facebook",
                    "Instagram",
                    "LinkedIn",
                    "TikTok",
                    "Book",
                    "Docs",
                    "Other"
                )
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(providers) { p ->
                        FilterChip(
                            selected = if (p == "Auto") provider == null else provider == p,
                            onClick = { provider = if (p == "Auto") null else p },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(p, fontSize = 12.sp) },
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && isUrlValid) {
                        val resolvedProvider = provider
                            ?: normalizedUrl?.let { LearningPlatforms.fromUrl(it).label }
                        onConfirm(title.trim(), normalizedUrl, resolvedProvider)
                    }
                },
                enabled = title.isNotBlank() && isUrlValid,
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Save Resource")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(28.dp)
    )
}
