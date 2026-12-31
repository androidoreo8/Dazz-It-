package app.dazzit.player.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.core.dsp.*
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSimpleAlertDialog
import kotlinx.coroutines.*

internal enum class SquigPicker(val title: String) {
    SOURCE("Choose source"), MODEL_TARGET("Choose an IEM target"), TARGET("Target curves")
}

private enum class CatalogFilter(val label: String) {
    ALL("All"), IN_EAR("In-ear"), HEADPHONES("Headphones"), EARBUDS("Earbuds"), SAVED("Downloaded");

    fun accepts(site: SquigReviewerSite): Boolean = when (this) {
        IN_EAR -> site.displayName.endsWith(" · IEMs", true)
        HEADPHONES -> site.displayName.endsWith(" · Headphones", true)
        EARBUDS -> site.displayName.endsWith(" · Earbuds", true)
        else -> true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SquigCatalogSheet(
    picker: SquigPicker,
    comparison: SquigComparison,
    dismiss: () -> Unit,
) {
    val targets = picker == SquigPicker.TARGET
    val catalog: SquigCatalogModel = viewModel(key = "squig-catalog-$targets")
    val context = LocalContext.current
    LaunchedEffect(catalog) { catalog.open(context, targets) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(CatalogFilter.ALL) }
    var origin by rememberSaveable { mutableStateOf<SquigSiteOrigin?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember { mutableStateOf<SquigPhoneEntry?>(null) }
    var loading by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val saved = catalog.saved
    val index = catalog.index
    val listState = rememberLazyListState()
    val rows by key(index, query, category, origin, if (category == CatalogFilter.SAVED) saved else null) {
        produceState<List<SquigPhoneEntry>?>(null) {
            if (query.isNotBlank()) delay(120)
            value = withContext(Dispatchers.Default) {
                val search = if (category == CatalogFilter.SAVED) SquigSearch(saved.values.toList()) else index
                search.search(query).filter { category.accepts(it.site) && (origin == null || it.site.origin == origin) }
            }
        }
    }
    LaunchedEffect(query, category, origin, more) { listState.scrollToItem(0) }

    fun select(entry: SquigPhoneEntry) {
        if (loading != null) return
        loading = entry.uniqueId
        error = null
        scope.launch {
            try {
                val curve = comparison.curves.firstOrNull { it.id == entry.uniqueId && it.isModel != targets }
                    ?: catalog.load(entry)
                if (curve == null) {
                    error = "Graph unavailable from ${entry.site.host}"
                    return@launch
                }
                when (picker) {
                    SquigPicker.TARGET -> {
                        comparison.add(curve)
                        comparison.activate(curve)
                    }
                    SquigPicker.MODEL_TARGET -> comparison.selectModel(curve, asTarget = true)
                    SquigPicker.SOURCE -> comparison.selectModel(curve, asTarget = false)
                }
                dismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Couldn’t open graph"
            } finally {
                loading = null
            }
        }
    }

    HigSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(picker.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (category == CatalogFilter.SAVED) "${saved.size} downloaded"
                        else "${catalog.count} " + if (targets) "target curves" else "measurements",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { more = !more }) {
                    Icon(Icons.Outlined.Tune, contentDescription = "Reviewer filters and custom sites")
                }
                IconButton(enabled = catalog.progress == null, onClick = { catalog.refresh() }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh catalog")
                }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it; error = null }, singleLine = true,
                placeholder = { Text(if (targets) "Search targets or reviewers" else "Search models or reviewers", maxLines = 1) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).testTag("squig_search_input"),
                shape = MaterialTheme.shapes.large,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CatalogFilter.entries.forEach { option ->
                    FilterChip(selected = category == option, onClick = { category = option },
                        label = { Text(option.label) })
                }
            }
            if (origin != null && !more) {
                InputChip(selected = true, onClick = { origin = null }, label = { Text(origin?.label.orEmpty()) },
                    trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Clear reviewer filter") })
            }
            val note = error ?: catalog.progress ?: catalog.notice
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall,
                color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                if (more) item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SquigSiteOrigin.entries.forEach { option ->
                            FilterChip(selected = origin == option,
                                onClick = { origin = if (origin == option) null else option },
                                label = { Text(option.label) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(custom, { custom = it; error = null }, singleLine = true,
                            modifier = Modifier.weight(1f), label = { Text("Custom .squig.link site") })
                        TextButton(enabled = catalog.progress == null && custom.isNotBlank(), onClick = {
                            val site = SquigLinkCrawler.buildCustomSubdomainSite(custom)
                            if (site == null) error = "Enter a valid Squig subdomain" else {
                                category = CatalogFilter.ALL
                                origin = SquigSiteOrigin.CUSTOM_SUBDOMAIN
                                custom = ""
                                query = ""
                                error = null
                                focus.clearFocus()
                                catalog.refresh(site)
                            }
                        }) { Text("Add") }
                    }
                }
                if (rows?.isEmpty() == true) item {
                    Text(when {
                        category == CatalogFilter.SAVED && saved.isEmpty() -> "Tap the download icon beside a graph to keep it offline."
                        catalog.progress != null -> "Still checking reviewers…"
                        catalog.count == 0 -> "Refresh the catalog when online."
                        else -> "No matches. Try another name or filter."
                    }, modifier = Modifier.padding(vertical = 18.dp))
                }
                items(rows.orEmpty(), key = { it.uniqueId }) { entry ->
                    val id = entry.uniqueId
                    val offline = id in saved
                    val source = !targets && comparison.measurement?.id == id
                    val target = comparison.target?.let { it.id == id && it.isModel != targets } == true
                    val disabled = picker == SquigPicker.MODEL_TARGET && source
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).clickable(enabled = !disabled && loading == null,
                                onClickLabel = picker.title, onClick = { select(entry) })
                                .padding(vertical = 12.dp, horizontal = 2.dp),
                        ) {
                            Text(entry.displayLabel, style = MaterialTheme.typography.titleMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val role = when {
                                source -> " · Source"
                                target -> " · Target"
                                else -> ""
                            }
                            Text(entry.site.displayName + role, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (catalog.saving == id || loading == id) {
                            CircularProgressIndicator(Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(enabled = catalog.downloadsReady && catalog.saving == null, onClick = {
                                error = null
                                if (offline) pendingRemoval = entry else catalog.changeDownload(entry, remove = false)
                            }) {
                                Icon(if (offline) Icons.Outlined.OfflinePin else Icons.Outlined.FileDownload,
                                    contentDescription = (if (offline) "Remove offline copy of " else "Download ") + entry.displayLabel,
                                    tint = if (offline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                }
            }
        }
    }
    pendingRemoval?.let { entry ->
        HigSimpleAlertDialog(title = "Remove offline copy?", message = entry.displayLabel,
            confirmLabel = "Remove", dismissLabel = "Cancel", onConfirm = {
                pendingRemoval = null
                catalog.changeDownload(entry, remove = true)
            }, onDismissRequest = { pendingRemoval = null }, destructive = true)
    }
}
