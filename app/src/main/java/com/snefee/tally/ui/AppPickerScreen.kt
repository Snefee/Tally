package com.snefee.tally.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private class AppEntry(val label: String, val packageName: String, val icon: ImageBitmap)

// Picks the apps that keep internet while the soft limiter is on.
@Composable
fun AppPickerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = Tally.colors
    val store = remember { SettingsStore.get(context) }
    val settings by store.settings.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    // The groups are fixed when the screen opens. A tick only changes the box, so a row never
    // jumps away under the finger. The next visit sorts it into the right group.
    val allowedOnEntry = remember { store.settings.value.allowedPackages }

    // Null while loading. Icons are drawn once, off the main thread.
    val apps by produceState<List<AppEntry>?>(initialValue = null) {
        value = withContext(Dispatchers.Default) { loadLaunchableApps(context.packageManager, context.packageName) }
    }

    val shown = apps?.filter {
        query.isBlank() ||
                it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            ScreenHeader(
                title = stringResource(R.string.apps_title),
                backLabel = stringResource(R.string.button_back),
                onBack = onBack,
            )

            Text(
                text = stringResource(R.string.apps_hint),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 12.dp),
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.apps_search)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (shown == null) {
                Text(
                    text = stringResource(R.string.apps_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.muted,
                    modifier = Modifier.padding(top = 16.dp),
                )
            } else {
                // Each group keeps the alphabetical order of the full list.
                val (top, rest) = shown.partition { it.packageName in allowedOnEntry }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                ) {
                    if (top.isNotEmpty()) {
                        item(key = "header_allowed") { GroupHeader(stringResource(R.string.apps_group_allowed)) }
                        items(top, key = { it.packageName }) { app ->
                            AppRow(app, app.packageName in settings.allowedPackages) {
                                toggle(store, app.packageName, it)
                            }
                        }
                    }

                    if (rest.isNotEmpty()) {
                        // Without any allowed app there is nothing to tell apart, so no header.
                        if (top.isNotEmpty()) {
                            item(key = "header_other") { GroupHeader(stringResource(R.string.apps_group_other)) }
                        }
                        items(rest, key = { it.packageName }) { app ->
                            AppRow(app, app.packageName in settings.allowedPackages) {
                                toggle(store, app.packageName, it)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = Mono,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.9.sp,
        ),
        color = Tally.colors.muted,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun AppRow(app: AppEntry, allowed: Boolean, onToggle: (Boolean) -> Unit) {
    val c = Tally.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onToggle(!allowed) }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            bitmap = app.icon,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
                maxLines = 1,
            )
        }
        // The row handles the click, the box only shows the state.
        Checkbox(checked = allowed, onCheckedChange = null)
    }
}

private fun toggle(store: SettingsStore, packageName: String, allow: Boolean) {
    store.update {
        it.copy(allowedPackages = if (allow) it.allowedPackages + packageName else it.allowedPackages - packageName)
    }
}

@Suppress("DEPRECATION")
private fun loadLaunchableApps(pm: PackageManager, ownPackage: String): List<AppEntry> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    return pm.queryIntentActivities(intent, 0)
        .asSequence()
        .filter { it.activityInfo.packageName != ownPackage }
        .distinctBy { it.activityInfo.packageName }
        .map {
            AppEntry(
                label = it.loadLabel(pm).toString(),
                packageName = it.activityInfo.packageName,
                icon = it.loadIcon(pm).toBitmap(96, 96).asImageBitmap(),
            )
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}