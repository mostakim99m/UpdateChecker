package com.updatechecker.app

import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val HeroGreen = Color(0xFF0B4A42)
val Amber = Color(0xFFFFC45C)
val Mint = Color(0xFF8FD6C7)
val DimGreen = Color(0xFF2F6E64)
val OnHeroSoft = Color(0xFFD5E7E3)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B6B5D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE8E2),
    onPrimaryContainer = HeroGreen,
    tertiary = Color(0xFF8F4E00),
    tertiaryContainer = Color(0xFFFFE9C7),
    onTertiaryContainer = Color(0xFF5E3300),
    error = Color(0xFFA3261C),
    background = Color(0xFFEEF2F1),
    onBackground = Color(0xFF12252B),
    surface = Color.White,
    onSurface = Color(0xFF12252B),
    onSurfaceVariant = Color(0xFF51646A),
    outlineVariant = Color(0xFFE1E8E6),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FD6C7),
    onPrimary = Color(0xFF05312B),
    primaryContainer = Color(0xFF0F4F46),
    onPrimaryContainer = Color(0xFFCFE8E2),
    tertiary = Amber,
    tertiaryContainer = Color(0xFF4A3109),
    onTertiaryContainer = Color(0xFFFFE9C7),
    error = Color(0xFFFFB4A9),
    background = Color(0xFF0C1719),
    onBackground = Color(0xFFE8F0EE),
    surface = Color(0xFF17272B),
    onSurface = Color(0xFFE8F0EE),
    onSurfaceVariant = Color(0xFFA3B5B9),
    outlineVariant = Color(0xFF2A3D42),
)

private enum class Tab(val label: String, val icon: Int) {
    Home("Home", R.drawable.ic_home),
    Apps("Apps", R.drawable.ic_apps),
    System("System", R.drawable.ic_system),
    Settings("Settings", R.drawable.ic_settings),
}

class MainActivity : ComponentActivity() {

    /** Going up reads the app list again, for example after coming back from an update. */
    private var scanKey by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        scanKey++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Settings.prefs(this)
        if (prefs.getBoolean("weekly", false)) WeeklyCheck.set(this, true)

        setContent {
            var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0)) }
            var showSystem by remember { mutableStateOf(prefs.getBoolean("showSystem", false)) }
            var weekly by remember { mutableStateOf(prefs.getBoolean("weekly", false)) }
            var aptoide by remember { mutableStateOf(Settings.useAptoide(this)) }
            var about by rememberSaveable { mutableStateOf(!prefs.getBoolean("aboutShown", false)) }

            val dark = when (theme) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }
            SideEffect {
                val style = if (dark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                // Replaces the start screen behind the app, so that it never shows through.
                window.setBackgroundDrawable(
                    ColorDrawable((if (dark) DarkColors else LightColors).background.toArgb())
                )
            }

            var apps by remember { mutableStateOf<List<AppItem>?>(null) }
            LaunchedEffect(scanKey) {
                Checker.restore(applicationContext)
                apps = withContext(Dispatchers.IO) { Apps.load(applicationContext) }
            }
            val list = apps.orEmpty()
            val checkAll = { Checker.checkAll(this, list.filter { !it.isSystem }, aptoide) }

            var tab by rememberSaveable { mutableStateOf(Tab.Home) }
            var filter by rememberSaveable { mutableStateOf(AppFilter.All) }
            var query by rememberSaveable { mutableStateOf("") }
            val listState = rememberLazyListState()
            var sort by remember {
                mutableStateOf(AppSort.entries.find { it.name == prefs.getString("sort", null) } ?: AppSort.Updates)
            }
            var hideLatest by remember { mutableStateOf(prefs.getBoolean("hideLatest", false)) }
            var openPackage by rememberSaveable { mutableStateOf<String?>(null) }
            val openApp = list.firstOrNull { it.packageName == openPackage }

            MaterialTheme(colorScheme = if (dark) DarkColors else LightColors) {
                BackHandler(enabled = openApp != null || tab != Tab.Home) {
                    if (openApp != null) openPackage = null else tab = Tab.Home
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (openApp != null) {
                        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DetailsScreen(
                                app = openApp,
                                onCheck = { Checker.checkOne(this@MainActivity, openApp, aptoide) },
                                onBack = { openPackage = null },
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                                when (tab) {
                                    Tab.Home -> HomeScreen(
                                        apps = apps,
                                        onCheckAll = checkAll,
                                        onOpenList = { filter = it; tab = Tab.Apps },
                                        onOpenSystem = { tab = Tab.System },
                                    )
                                    Tab.Apps -> AppsScreen(
                                        apps = apps,
                                        showSystem = showSystem,
                                        filter = filter,
                                        onFilter = { filter = it },
                                        sort = sort,
                                        onSort = {
                                            sort = it
                                            prefs.edit().putString("sort", it.name).apply()
                                        },
                                        hideLatest = hideLatest,
                                        onHideLatest = {
                                            hideLatest = it
                                            prefs.edit().putBoolean("hideLatest", it).apply()
                                        },
                                        query = query,
                                        onQuery = { query = it },
                                        listState = listState,
                                        onCheckAll = checkAll,
                                        onCheck = { Checker.checkOne(this@MainActivity, it, aptoide) },
                                        onOpen = { openPackage = it.packageName },
                                    )
                                    Tab.System -> SystemScreen()
                                    Tab.Settings -> SettingsScreen(
                                        weekly = weekly,
                                        onWeekly = {
                                            weekly = it
                                            prefs.edit().putBoolean("weekly", it).apply()
                                            WeeklyCheck.set(applicationContext, it)
                                        },
                                        aptoide = aptoide,
                                        onAptoide = {
                                            aptoide = it
                                            prefs.edit().putBoolean("aptoide", it).apply()
                                        },
                                        showSystem = showSystem,
                                        onShowSystem = {
                                            showSystem = it
                                            if (!it && filter == AppFilter.System) filter = AppFilter.All
                                            prefs.edit().putBoolean("showSystem", it).apply()
                                        },
                                        theme = theme,
                                        onTheme = {
                                            theme = it
                                            prefs.edit().putInt("theme", it).apply()
                                        },
                                    )
                                }
                            }
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                Tab.entries.forEach { t ->
                                    NavigationBarItem(
                                        selected = tab == t,
                                        onClick = { tab = t },
                                        icon = { Icon(painterResource(t.icon), contentDescription = null) },
                                        label = { Text(t.label) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                if (about) {
                    AboutDialog {
                        about = false
                        prefs.edit().putBoolean("aboutShown", true).apply()
                    }
                }
            }
        }
    }
}
