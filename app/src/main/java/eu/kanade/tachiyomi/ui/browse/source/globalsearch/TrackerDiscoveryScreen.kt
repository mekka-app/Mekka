package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.core.common.util.QuerySanitizer.sanitize
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
/** Tracker entries are metadata, not readable sources; the user explicitly chooses a source match. */
class TrackerDiscoveryScreen(private val initialQuery: String = "") : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val trackers = remember { Injekt.get<TrackerManager>().loggedInTrackers() }
        var selectedTracker by remember { mutableStateOf(trackers.firstOrNull()) }
        var menuExpanded by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf(initialQuery) }
        var results by remember { mutableStateOf<List<TrackSearch>>(emptyList()) }
        var selected by remember { mutableStateOf<TrackSearch?>(null) }
        var loading by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var searched by remember { mutableStateOf(false) }
        var job by remember { mutableStateOf<Job?>(null) }
        var requestId by remember { mutableStateOf(0) }
        val scope = rememberCoroutineScope()

        fun search() {
            val tracker = selectedTracker ?: return
            val text = query.trim()
            if (text.isEmpty()) return
            val id = ++requestId
            job?.cancel()
            loading = true
            failed = false
            searched = true
            results = emptyList()
            job = scope.launch {
                try {
                    val response = withContext(Dispatchers.IO) { tracker.search(text.sanitize()) }
                    if (id == requestId) results = response
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (id == requestId) failed = true
                } finally {
                    if (id == requestId) loading = false
                }
            }
        }

        LaunchedEffect(Unit) {
            if (initialQuery.isNotBlank()) search()
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.mekuri_tracker_search),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { padding ->
            Column(modifier = Modifier.padding(padding).padding(horizontal = 16.dp)) {
                Text(stringResource(KMR.strings.mekuri_tracker_search_hint))
                if (trackers.isEmpty()) {
                    Text(stringResource(KMR.strings.mekuri_tracker_login_required), modifier = Modifier.padding(top = 16.dp))
                } else {
                    Row {
                        TextButton(onClick = { menuExpanded = true }) {
                            Text(selectedTracker?.name.orEmpty())
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            trackers.forEach { tracker ->
                                DropdownMenuItem(
                                    text = { Text(tracker.name) },
                                    onClick = {
                                        requestId++
                                        job?.cancel()
                                        loading = false
                                        selectedTracker = tracker
                                        results = emptyList()
                                        searched = false
                                        menuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(KMR.strings.mekuri_tracker_search)) },
                    )
                    Button(onClick = ::search, enabled = query.isNotBlank() && !loading) {
                        Text(stringResource(MR.strings.action_search))
                    }
                    when {
                        loading -> CircularProgressIndicator()
                        failed -> Text(stringResource(KMR.strings.mekuri_tracker_search_error))
                        searched && results.isEmpty() -> Text(stringResource(MR.strings.no_results_found))
                        else -> LazyColumn {
                            items(results) { item ->
                                Column(
                                    modifier = Modifier.fillMaxWidth().clickable { selected = item }.padding(vertical = 12.dp),
                                ) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                                    if (item.authors.isNotEmpty()) Text(item.authors.joinToString())
                                }
                            }
                        }
                    }
                }
            }
        }

        selected?.let { item ->
            val url = runCatching { item.tracking_url }.getOrDefault("")
            val webUrl = runCatching { Uri.parse(url) }.getOrNull()?.takeIf { it.scheme in setOf("http", "https") }
            AlertDialog(
                onDismissRequest = { selected = null },
                title = { Text(item.title) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        if (item.authors.isNotEmpty()) Text(item.authors.joinToString())
                        if (item.publishing_status.isNotBlank()) Text(item.publishing_status)
                        if (item.summary.isNotBlank()) Text(item.summary, modifier = Modifier.padding(top = 8.dp))
                        if (webUrl != null) {
                            TextButton(onClick = { context.openInBrowser(webUrl) }) {
                                Text(stringResource(KMR.strings.mekuri_open_tracker))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        selected = null
                        navigator.push(GlobalSearchScreen(item.title))
                    }) {
                        Text(stringResource(KMR.strings.mekuri_find_sources))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { selected = null }) { Text(stringResource(MR.strings.action_cancel)) }
                },
            )
        }
    }
}
// KMK <--
