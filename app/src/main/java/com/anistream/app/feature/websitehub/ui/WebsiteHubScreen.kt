package com.anistream.app.feature.websitehub.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.anistream.app.feature.websitehub.components.WebsiteUrlBar
import com.anistream.app.feature.websitehub.model.RecentWebsite
import com.anistream.app.feature.websitehub.model.WebsiteIdentity
import com.anistream.app.feature.websitehub.viewmodel.WebsiteHubUiState
import com.anistream.app.ui.component.EmptyState
import com.anistream.app.ui.component.ScreenHeader

/**
 * The hub: paste an address, open it in the WebView browser, and keep the sites
 * that are worth returning to. Everything stays on this device.
 */
@Composable
fun WebsiteHubScreen(
    state: WebsiteHubUiState,
    onUrlChange: (String) -> Unit,
    onOpenInput: () -> Unit,
    onSaveInput: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRemoveSaved: (String) -> Unit,
    onSaveRecent: (RecentWebsite) -> Unit,
    onClearRecent: () -> Unit,
    onClearBrowsingData: () -> Unit,
    onMessageShown: () -> Unit,
    onBack: () -> Unit
) {
    var showClearDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(title = "Website Hub", onBack = onBack)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = "Open any website inside AniStream. The page renders in a secure " +
                            "WebView with AniStream's own toolbar around it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    WebsiteUrlBar(
                        value = state.urlInput,
                        onValueChange = onUrlChange,
                        onSubmit = onOpenInput,
                        error = state.inputError
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenInput,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Open website")
                        }
                        OutlinedButton(
                            onClick = onSaveInput,
                            shape = RoundedCornerShape(14.dp),
                            enabled = state.urlInput.isNotBlank()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BookmarkAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Only http:// and https:// addresses open here. Script, file, " +
                            "content and app-launch links are blocked.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                }

                if (state.isEmpty) {
                    item {
                        EmptyState(
                            icon = Icons.Outlined.Language,
                            title = "Your web, in one place",
                            message = "Paste an address above to open a site here, then save the " +
                                "ones you use often so they are one tap away."
                        )
                    }
                }

                if (state.recentlyVisited.isNotEmpty()) {
                    item {
                        HubSectionHeader(
                            title = "Recently visited",
                            actionLabel = "Clear",
                            onAction = onClearRecent
                        )
                    }
                    items(state.recentlyVisited, key = { "recent-${it.url}" }) { recent ->
                        WebsiteRow(
                            name = recent.name,
                            url = recent.url,
                            faviconUrl = recent.faviconUrl,
                            onClick = { onOpenUrl(recent.url) },
                            trailing = {
                                IconButton(onClick = { onSaveRecent(recent) }) {
                                    Icon(
                                        imageVector = if (state.isSaved(recent.url)) {
                                            Icons.Filled.Bookmark
                                        } else {
                                            Icons.Outlined.BookmarkBorder
                                        },
                                        contentDescription = if (state.isSaved(recent.url)) {
                                            "Already saved"
                                        } else {
                                            "Save ${recent.name}"
                                        },
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        )
                    }
                }

                if (state.savedWebsites.isNotEmpty()) {
                    item {
                        HubSectionHeader(title = "Saved websites")
                    }
                    items(state.savedWebsites, key = { "saved-${it.url}" }) { site ->
                        WebsiteRow(
                            name = site.name,
                            url = site.url,
                            faviconUrl = site.faviconUrl,
                            onClick = { onOpenUrl(site.url) },
                            trailing = {
                                IconButton(onClick = { onRemoveSaved(site.url) }) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Remove ${site.name}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        )
                    }
                }

                if (!state.isEmpty) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Clear browsing data")
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear browsing data?") },
            text = {
                Text(
                    "This removes saved websites, recent visits, cookies and site storage that " +
                        "AniStream kept on this device. Sites you are signed into will be signed out."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearBrowsingData()
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HubSectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun WebsiteRow(
    name: String,
    url: String,
    faviconUrl: String?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WebsiteFavicon(faviconUrl = faviconUrl, name = name)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = WebsiteIdentity.host(url),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            trailing()
        }
    }
}

/**
 * Shows the site's own favicon when it can be loaded and falls back to the
 * site's initial, so no icon request ever leaves for a third-party service.
 */
@Composable
private fun WebsiteFavicon(
    faviconUrl: String?,
    name: String,
    size: Dp = 36.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.trim().take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        if (!faviconUrl.isNullOrBlank()) {
            AsyncImage(
                model = faviconUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(size * 0.62f)
                    .clip(RoundedCornerShape(4.dp))
            )
        }
    }
}
