package com.updatechecker.app

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.window.Dialog
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppFilter(val label: String) {
    All("All"),
    Updates("Updates"),
    Stores("From a store"),
    Apk("APK files"),
    Old("Old"),
    System("System"),
}

private fun AppItem.matches(filter: AppFilter): Boolean = when (filter) {
    AppFilter.All -> !isSystem
    AppFilter.Updates -> Checker.statusOf(this) == Status.Update
    AppFilter.Stores -> !isSystem && store != null
    AppFilter.Apk -> isApk
    AppFilter.Old -> isOld
    AppFilter.System -> isSystem
}

enum class AppSort(val label: String) {
    Updates("Updates first"),
    Name("Name"),
    Recent("Recently updated"),
    Store("Play Store first"),
    Apk("APK files first"),
    Size("Largest first"),
}

/** The list comes sorted by name and sorting is stable, so equal apps stay in the order of their names. */
private fun List<AppItem>.sortedFor(sort: AppSort): List<AppItem> {
    val updatesFirst = compareBy<AppItem> {
        when (Checker.knownStatusOf(it)) {
            Status.Update -> 0
            Status.UpToDate -> 2
            else -> 1
        }
    }
    return when (sort) {
        AppSort.Updates -> sortedWith(updatesFirst)
        AppSort.Name -> this
        AppSort.Recent -> sortedByDescending { it.updatedAt }
        AppSort.Store -> sortedWith(
            compareBy<AppItem> { if (it.store?.packageName == PLAY_STORE) 0 else if (it.store != null) 1 else 2 }.then(updatesFirst)
        )
        AppSort.Apk -> sortedWith(compareBy<AppItem> { !it.isApk }.then(updatesFirst))
        AppSort.Size -> sortedByDescending { it.sizeBytes }
    }
}

// ---------- Shared parts ----------

@Composable
private fun ScreenTitle(text: String, side: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            fontSize = 26.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        side()
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 18.dp, vertical = 4.dp),
        content = content,
    )
}

@Composable
private fun Line() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun TwoLines(title: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            title,
            fontSize = 17.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(sub, fontSize = 14.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LinkRow(title: String, sub: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 68.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TwoLines(title, sub, Modifier.weight(1f))
        Text(
            value,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            modifier = Modifier.weight(1f),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun BigButton(
    text: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container,
            disabledContentColor = content,
        ),
    ) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AppIcon(packageName: String, size: Dp) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap(144, 144).asImageBitmap()
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(size * 0.3f)
    val bitmap = image
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(size).clip(shape))
    } else {
        Box(Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.primaryContainer))
    }
}

// ---------- Home ----------

@Composable
fun HomeScreen(
    apps: List<AppItem>?,
    onCheckAll: () -> Unit,
    onOpenList: (AppFilter) -> Unit,
    onOpenSystem: () -> Unit,
) {
    val mine = apps.orEmpty().filter { !it.isSystem }
    val states = mine.map { Checker.statusOf(it) }
    val updates = states.count { it == Status.Update }
    val latest = states.count { it == Status.UpToDate }
    val checked = Checker.lastCheck
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("Update Checker") {
            if (checked != null) {
                Text(
                    "Checked " + dateText(checked, if (dateText(checked) == dateText(System.currentTimeMillis())) "h:mm a" else "d MMM"),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(HeroGreen)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    apps == null -> HeroLine(null, "Reading your apps…")
                    Checker.running -> HeroLine("${Checker.done}", "of ${Checker.total} apps checked")
                    Checker.problem != null -> HeroLine(null, "The check failed: ${Checker.problem}")
                    checked == null -> HeroLine("${mine.size}", "apps, not checked yet")
                    updates > 0 -> HeroLine("$updates", if (updates == 1) "update available" else "updates available") {
                        onOpenList(AppFilter.Updates)
                    }
                    else -> HeroLine(null, "No updates found")
                }
                if (apps != null) {
                    UpdateGrid(states)
                    Row(Modifier.fillMaxWidth()) {
                        Legend(Amber, "Update", updates, Modifier.weight(1f))
                        Legend(Mint, "Latest", latest, Modifier.weight(1f))
                        Legend(DimGreen, "Unknown", mine.size - updates - latest, Modifier.weight(1f))
                    }
                    val failed = mine.filter { Checker.statusOf(it) == Status.Failed }
                    if (failed.isNotEmpty() && Checker.problem == null && !Checker.running) {
                        Text(
                            "${failed.size} not checked: ${Checker.resultOf(failed.first())?.error}",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = Amber,
                        )
                    }
                }
                HeroButton(
                    text = if (Checker.running) "Checking…" else "Check all",
                    enabled = apps != null && !Checker.running,
                    onClick = onCheckAll,
                )
            }
            if (apps != null) {
                Panel {
                    LinkRow("My apps", "Installed or updated by you", "${mine.size}") { onOpenList(AppFilter.All) }
                    Line()
                    LinkRow("From a store", "Play Store and other stores", "${mine.count { it.store != null }}") {
                        onOpenList(AppFilter.Stores)
                    }
                    Line()
                    LinkRow("APK files", "Installed from a file, also mods", "${mine.count { it.isApk }}") {
                        onOpenList(AppFilter.Apk)
                    }
                    Line()
                    LinkRow("Android system", "Version and security patch", Build.VERSION.RELEASE, onOpenSystem)
                }
            }
        }
    }
}

@Composable
private fun HeroLine(number: String?, text: String, onClick: (() -> Unit)? = null) {
    Row(
        if (onClick != null) Modifier.fillMaxWidth().clickable(onClick = onClick) else Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (number != null) {
            Text(number, fontSize = 64.sp, lineHeight = 68.sp, fontWeight = FontWeight.Bold, color = Amber)
        }
        Text(
            text,
            modifier = Modifier.weight(1f),
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
        )
    }
}

/** The big button on the green card: white in the light theme, mint in the dark one, where white is glaring. */
@Composable
private fun HeroButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    BigButton(
        text,
        container = if (dark) colors.primary else Color.White,
        content = if (dark) colors.onPrimary else HeroGreen,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        onClick = onClick,
    )
}

private const val GRID_COLUMNS = 16
private const val GRID_CELLS = GRID_COLUMNS * 4

/** Updates first, then the latest ones, then the unknown. One cell per app, or a share of them above 64 apps. */
@Composable
private fun UpdateGrid(states: List<Status>) {
    val updates = states.count { it == Status.Update }
    val latest = states.count { it == Status.UpToDate }
    val cells = minOf(states.size, GRID_CELLS)
    // Rounded up, so that even one update shows.
    fun share(count: Int) = if (states.isEmpty()) 0 else (count * cells + states.size - 1) / states.size
    val amber = share(updates)
    val mint = amber + share(latest)
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "$updates of ${states.size} apps have an update"
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        (0 until cells).chunked(GRID_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { i ->
                    val color = if (i < amber) Amber else if (i < mint) Mint else DimGreen
                    Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
                }
                repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The number above its name, so that large numbers and large text still fit in one line. */
@Composable
private fun Legend(color: Color, name: String, count: Int, modifier: Modifier) {
    Column(modifier) {
        Text("$count", fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
            Text(name, fontSize = 14.sp, letterSpacing = 0.sp, maxLines = 1, color = OnHeroSoft)
        }
    }
}

// ---------- Apps ----------

@Composable
fun AppsScreen(
    apps: List<AppItem>?,
    showSystem: Boolean,
    filter: AppFilter,
    onFilter: (AppFilter) -> Unit,
    sort: AppSort,
    onSort: (AppSort) -> Unit,
    hideLatest: Boolean,
    onHideLatest: (Boolean) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    listState: LazyListState,
    onCheckAll: () -> Unit,
    onCheck: (AppItem) -> Unit,
    onOpen: (AppItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toTop = { scope.launch { listState.scrollToItem(0) } }
    // Sorted again when a check ends, not after every answer, so that rows do not jump away from the finger.
    val sorted = remember(apps, sort, Checker.running, Checker.lastCheck) { apps?.sortedFor(sort) }
    val visible = sorted?.filter { !hideLatest || Checker.statusOf(it) != Status.UpToDate }
    val shown = visible.orEmpty().filter { it.matches(filter) && it.name.contains(query.trim(), ignoreCase = true) }

    var wasRunning by remember { mutableStateOf(Checker.running) }
    LaunchedEffect(Checker.running) {
        if (wasRunning && !Checker.running && sort != AppSort.Name) listState.scrollToItem(0)
        wasRunning = Checker.running
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Apps") {
            TextButton(onClick = onCheckAll, enabled = apps != null && !Checker.running) {
                Text(
                    if (Checker.running) "${Checker.done} of ${Checker.total}" else "Check all",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search apps") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = {
                    SortMenu(
                        sort = sort,
                        onSort = { onSort(it); toTop() },
                        hideLatest = hideLatest,
                        onHideLatest = { onHideLatest(it); toTop() },
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppFilter.entries.filter { showSystem || it != AppFilter.System }.forEach { f ->
                    val count = visible?.count { it.matches(f) }
                    Choice(if (count == null) f.label else "${f.label} $count", selected = f == filter) {
                        onFilter(f)
                        toTop()
                    }
                }
            }
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(MaterialTheme.colorScheme.surface),
                state = listState,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            ) {
                if (shown.isEmpty()) {
                    item {
                        Text(
                            when {
                                apps == null -> "Reading your apps…"
                                filter == AppFilter.Updates && Checker.running -> "Checking…"
                                query.isNotBlank() -> "No app with this name"
                                filter == AppFilter.Updates && Checker.lastCheck == null -> "Tap Check all to look for updates"
                                filter == AppFilter.Updates -> "No updates found"
                                hideLatest -> "Nothing here. Apps with the latest version are hidden."
                                else -> "Nothing here"
                            },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(shown, key = { it.packageName }) { app ->
                    AppRow(
                        app = app,
                        onOpen = { onOpen(app) },
                        onCheck = { onCheck(app) },
                        onGet = { context.openUpdate(app, Checker.resultOf(app)?.latest) },
                    )
                    Line()
                }
            }
        }
    }
}

/** Sorting and hiding behind one icon in the search field. The icon is coloured while apps are hidden. */
@Composable
private fun SortMenu(sort: AppSort, onSort: (AppSort) -> Unit, hideLatest: Boolean, onHideLatest: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }

    @Composable
    fun Item(text: String, selected: Boolean, onClick: () -> Unit) = DropdownMenuItem(
        text = {
            Text(
                text,
                fontSize = 16.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) colors.primary else colors.onSurface,
            )
        },
        trailingIcon = {
            if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = "Selected", tint = colors.primary)
        },
        onClick = {
            open = false
            onClick()
        },
    )

    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                painterResource(R.drawable.ic_sort),
                contentDescription = "Sort and hide",
                tint = if (hideLatest) colors.primary else colors.onSurfaceVariant,
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(18.dp),
            containerColor = colors.surface,
        ) {
            Text(
                "Sort by",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                fontSize = 14.sp,
                color = colors.onSurfaceVariant,
            )
            AppSort.entries.forEach { s -> Item(s.label, selected = s == sort) { onSort(s) } }
            Line()
            Item("Hide latest", selected = hideLatest) { onHideLatest(!hideLatest) }
        }
    }
}

@Composable
private fun AppRow(app: AppItem, onOpen: () -> Unit, onCheck: () -> Unit, onGet: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val status = Checker.statusOf(app)
    val latest = Checker.resultOf(app)?.latest
    val playDate = Checker.resultOf(app)?.playDate?.let { dateText(it + 43_200_000) } // noon, so the day is right in every time zone
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 76.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(app.packageName, 46.dp)
        Column(Modifier.weight(1f)) {
            Text(
                app.name,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurface,
            )
            Text(
                when (status) {
                    Status.Update -> if (latest != null) "${app.version} → ${latest.version}" else "${app.version} · updated on Play $playDate"
                    Status.NotFound -> "${app.version} · no version info"
                    Status.Failed -> "${app.version} · check failed"
                    else -> "${app.version} · ${ageText(app.ageDays)}"
                },
                fontSize = 14.sp,
                maxLines = if (status == Status.Update) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                color = if (status == Status.Update) colors.tertiary else colors.onSurfaceVariant,
            )
            OriginTag(app)
        }
        when (status) {
            Status.Update -> RowButton("Update", colors.primary, colors.onPrimary, onGet)
            Status.UpToDate -> Text("Latest", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
            Status.Checking -> Text("Checking…", fontSize = 14.sp, color = colors.onSurfaceVariant)
            Status.NotFound -> RowButton(
                if (app.store != null) "Store" else "Search", colors.primaryContainer, colors.onPrimaryContainer, onGet
            )
            else -> RowButton("Check", colors.primaryContainer, colors.onPrimaryContainer, onCheck)
        }
    }
}

/** Green for store apps, amber for APK files. */
@Composable
private fun OriginTag(app: AppItem) {
    val colors = MaterialTheme.colorScheme
    Text(
        app.origin,
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (app.isApk) colors.tertiaryContainer else colors.primaryContainer)
            .padding(horizontal = 7.dp),
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        color = if (app.isApk) colors.onTertiaryContainer else colors.onPrimaryContainer,
    )
}

@Composable
private fun RowButton(text: String, container: Color, content: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

@Composable
private fun Choice(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    idle: Color = MaterialTheme.colorScheme.surface,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) HeroGreen else idle,
            contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        ),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

// ---------- Details ----------

@Composable
fun DetailsScreen(app: AppItem, onCheck: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val status = Checker.statusOf(app)
    val latest = Checker.resultOf(app)?.latest
    val playDate = Checker.resultOf(app)?.playDate?.let { dateText(it + 43_200_000) } // noon, so the day is right in every time zone
    val storeName = app.store?.name
    Column(Modifier.fillMaxSize()) {
        IconButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = "Back", tint = colors.onBackground)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AppIcon(app.packageName, 76.dp)
                Column {
                    Text(
                        app.name,
                        fontSize = 24.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onBackground,
                    )
                    Text(app.packageName, fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
            }
            val note = when (status) {
                Status.Update -> if (app.isApk && latest?.source == PLAY_SOURCE)
                    "Version ${latest.version} is on the Play Store. This app came from an APK file, so the Play Store version may not install over it, above all if it is a mod."
                else if (latest != null) "Version ${latest.version} is available."
                else "Google Play does not show a version number for this app, but it was updated there on $playDate, after your version was installed."
                Status.NotFound -> if (playDate != null)
                    "Google Play does not show a version number for this app. It was last updated there on $playDate."
                else if (storeName != null) "No version info found. Look for an update in $storeName."
                else "No download page found. Search opens Google with the app's name."
                Status.Failed -> "The check failed: ${Checker.resultOf(app)?.error}"
                else -> null
            }
            if (note != null) {
                Text(
                    note,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.tertiaryContainer)
                        .padding(16.dp),
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                    color = colors.onTertiaryContainer,
                )
            }
            Panel {
                InfoRow("Installed version", app.version)
                Line()
                InfoRow(
                    "Latest version",
                    when (status) {
                        Status.Checking -> "Checking…"
                        Status.Unchecked, Status.Failed -> "Not checked"
                        else -> latest?.let { "${it.version} (${it.source})" }
                            ?: if (playDate != null) "Hidden by Google Play" else "Unknown"
                    },
                )
                Line()
                InfoRow("Installed from", app.origin)
                val result = Checker.resultOf(app)
                val onPlay = result?.onPlay == true || latest?.source == PLAY_SOURCE
                if (onPlay && app.store?.packageName != PLAY_STORE) {
                    Line()
                    PlayLink { context.openInPlay(app.packageName) }
                }
                Line()
                InfoRow("Last updated", dateText(app.updatedAt))
                Line()
                InfoRow("First installed", dateText(app.installedAt))
                Line()
                InfoRow("Size", sizeText(app.sizeBytes))
                Line()
                InfoRow("Permissions", "${app.permissionCount}")
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (status == Status.Update || status == Status.NotFound) {
                BigButton(
                    when {
                        storeName != null -> if (status == Status.Update) "Update in $storeName" else "Open $storeName"
                        status == Status.Update && latest?.source != PLAY_SOURCE -> "Download update"
                        else -> "Search for the APK"
                    },
                    colors.primary, colors.onPrimary, Modifier.fillMaxWidth(),
                ) { context.openUpdate(app, latest) }
            } else {
                BigButton(
                    if (status == Status.Checking) "Checking…" else "Check for update",
                    colors.primary, colors.onPrimary, Modifier.fillMaxWidth(),
                    enabled = status != Status.Checking,
                    onClick = onCheck,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Open", colors.primaryContainer, colors.onPrimaryContainer, Modifier.weight(1f)) {
                    context.launchApp(app.packageName)
                }
                if (app.canUninstall) {
                    BigButton("Uninstall", colors.surface, colors.error, Modifier.weight(1f)) {
                        context.uninstallApp(app.packageName)
                    }
                }
            }
        }
    }
}

/** For apps that were not installed from the Play Store but have a page there. */
@Composable
private fun PlayLink(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Also on the Play Store",
            modifier = Modifier.weight(1f),
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Open Play", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
}

// ---------- System ----------

@Composable
fun SystemScreen() {
    val context = LocalContext.current
    val patch = remember {
        runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(Build.VERSION.SECURITY_PATCH)?.time }.getOrNull()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("System")
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(HeroGreen)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column {
                    Text("Your phone runs", fontSize = 16.sp, color = OnHeroSoft)
                    Text(
                        "Android ${Build.VERSION.RELEASE}",
                        fontSize = 42.sp,
                        lineHeight = 50.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
                HeroButton("Check system update") {
                    context.openSystemUpdate()
                }
            }
            Panel {
                InfoRow("Security patch", patch?.let { dateText(it) } ?: "Unknown")
                Line()
                if (patch != null) {
                    val days = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - patch).coerceAtLeast(0)
                    InfoRow("Patch age", "$days days")
                    Line()
                }
                InfoRow("Model", "${Build.MANUFACTURER} ${Build.MODEL}")
                Line()
                InfoRow("API level", "${Build.VERSION.SDK_INT}")
            }
            Note("System updates come from the phone maker. The button opens the phone's own update settings.")
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    modifier = Modifier.padding(horizontal = 6.dp),
    fontSize = 15.sp,
    lineHeight = 22.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

// ---------- Settings ----------

@Composable
fun SettingsScreen(
    weekly: Boolean,
    onWeekly: (Boolean) -> Unit,
    aptoide: Boolean,
    onAptoide: (Boolean) -> Unit,
    showSystem: Boolean,
    onShowSystem: (Boolean) -> Unit,
    theme: Int,
    onTheme: (Int) -> Unit,
) {
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            onWeekly(true)
        } else {
            Toast.makeText(context, "The weekly check needs permission to notify you", Toast.LENGTH_LONG).show()
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("Settings")
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Panel {
                SwitchRow("Weekly check", "Notifies you when updates are found", weekly) { on ->
                    if (on && Build.VERSION.SDK_INT >= 33 && !WeeklyCheck.canNotify(context)) {
                        askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onWeekly(on)
                    }
                }
                Line()
                SwitchRow("Also use Aptoide", "An extra source; some networks block it", aptoide, onAptoide)
                Line()
                SwitchRow("Show system apps", "Adds a System filter to the list", showSystem, onShowSystem)
            }
            Panel {
                Text(
                    "Theme",
                    modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("Phone", "Light", "Dark").forEachIndexed { i, label ->
                        Choice(
                            label,
                            selected = theme == i,
                            modifier = Modifier.weight(1f),
                            idle = MaterialTheme.colorScheme.background,
                        ) { onTheme(i) }
                    }
                }
            }
            Note("A check looks up your apps by package name on Google Play, F-Droid and GitHub, and on Aptoide when it is on. It loads one web page per app, so Wi-Fi is best.")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { context.openInBrowser("https://github.com/mostakim99m") }
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AppIcon(context.packageName, 44.dp)
                TwoLines("Update Checker ${BuildConfig.VERSION_NAME}", "Developed by Mostakim Alam")
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TwoLines(title, sub, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ---------- About, shown on the first run ----------

@Composable
fun AboutDialog(onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDone) {
        Column(
            Modifier
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(colors.surface)
                .padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(LocalContext.current.packageName, 72.dp)
            Text(
                "Update Checker",
                modifier = Modifier.padding(top = 14.dp),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Text("Version ${BuildConfig.VERSION_NAME}", fontSize = 14.sp, color = colors.onSurfaceVariant)
            Text(
                "Checks every app on your phone for updates. To do that it looks them up by package name on Google Play, F-Droid and GitHub.",
                modifier = Modifier.padding(top = 16.dp),
                fontSize = 15.sp,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
                color = colors.onSurface,
            )
            Text(
                "Developed by Mostakim Alam",
                modifier = Modifier.padding(top = 16.dp, bottom = 20.dp),
                fontSize = 13.sp,
                color = colors.onSurfaceVariant,
            )
            BigButton("Get started", colors.primary, colors.onPrimary, Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}
