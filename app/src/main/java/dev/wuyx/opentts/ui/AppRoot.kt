package dev.wuyx.opentts.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.ui.icons.AppIcons
import dev.wuyx.opentts.ui.screens.AboutScreen
import dev.wuyx.opentts.ui.screens.AcknowledgementsScreen
import dev.wuyx.opentts.ui.screens.AppTopBar
import dev.wuyx.opentts.ui.screens.BenchmarkScreen
import dev.wuyx.opentts.ui.screens.HelpScreen
import dev.wuyx.opentts.ui.screens.HomeScreen
import dev.wuyx.opentts.ui.screens.LegalScreen
import dev.wuyx.opentts.ui.screens.ModelManagementScreen
import dev.wuyx.opentts.ui.screens.RulesScreen
import dev.wuyx.opentts.ui.screens.SearchScreen
import dev.wuyx.opentts.ui.screens.SettingsScreen
import dev.wuyx.opentts.ui.screens.VoiceEditScreen
import dev.wuyx.opentts.ui.screens.WelcomeScreen
import dev.wuyx.opentts.ui.screens.rememberReducedMotion

/** Top-level destinations, ordered by use: the voice library, the audition bench, then configuration. */
enum class Tab(val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    VOICES(R.string.tab_voices, AppIcons.Waves, AppIcons.Waves),
    LAB(R.string.tab_lab, Icons.Outlined.PlayArrow, Icons.Filled.PlayArrow),
    SETTINGS(R.string.tab_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
}

sealed class Screen(val title: Int) {
    data class Tabs(val tab: Tab) : Screen(tab.label)
    data object Search : Screen(R.string.home_search_voices)
    data object ModelManagement : Screen(R.string.model_title)
    data object Rules : Screen(R.string.rules_title)
    data object Help : Screen(R.string.settings_help)
    data object Legal : Screen(R.string.settings_legal)
    data object Acknowledgements : Screen(R.string.settings_ack)
    data object About : Screen(R.string.settings_about)
    data class EditVoice(val id: String) : Screen(R.string.edit_title_create)
}

// The stack survives rotation and process death as plain strings.
private fun Screen.encode(): String = when (this) {
    is Screen.Tabs -> "tabs:${tab.name}"
    Screen.Search -> "search"
    Screen.ModelManagement -> "models"
    Screen.Rules -> "rules"
    Screen.Help -> "help"
    Screen.Legal -> "legal"
    Screen.Acknowledgements -> "ack"
    Screen.About -> "about"
    is Screen.EditVoice -> "edit:$id"
}

private fun decodeScreen(s: String): Screen = when {
    s.startsWith("tabs:") -> Screen.Tabs(Tab.valueOf(s.removePrefix("tabs:")))
    s == "search" -> Screen.Search
    s == "models" -> Screen.ModelManagement
    s == "rules" -> Screen.Rules
    s == "help" -> Screen.Help
    s == "legal" -> Screen.Legal
    s == "ack" -> Screen.Acknowledgements
    s == "about" -> Screen.About
    s.startsWith("edit:") -> Screen.EditVoice(s.removePrefix("edit:"))
    else -> Screen.Tabs(Tab.VOICES)
}

private val StackSaver = listSaver<List<Screen>, String>(
    save = { it.map(Screen::encode) },
    restore = { it.map(::decodeScreen).ifEmpty { listOf(Screen.Tabs(Tab.VOICES)) } },
)

@Composable
fun AppRoot(vm: MainViewModel) {
    var backStack by rememberSaveable(stateSaver = StackSaver) { mutableStateOf(listOf<Screen>(Screen.Tabs(Tab.VOICES))) }
    val top = backStack.last()
    val currentTab = (top as? Screen.Tabs)?.tab
    // On a pushed screen the bar/rail keeps the tab the stack grew from highlighted, so "where am I" stays answerable.
    val stackTab = (backStack.first() as? Screen.Tabs)?.tab
    val snackbar = remember { SnackbarHostState() }
    val legalAccepted by vm.legalAccepted.collectAsState()
    val message by vm.message.collectAsState()
    val reduced = rememberReducedMotion()
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val holder = rememberSaveableStateHolder()
    var direction by remember { mutableIntStateOf(0) }

    fun pop() { if (backStack.size > 1) { direction = -1; backStack = backStack.dropLast(1) } }
    fun push(s: Screen) { direction = 1; backStack = backStack + s }
    fun switchTab(t: Tab) { if (currentTab != t) { direction = 0; backStack = listOf(Screen.Tabs(t)) } }

    BackHandler(enabled = backStack.size > 1) { pop() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }

    if (!legalAccepted) {
        WelcomeScreen(onDone = { vm.acceptLegal() })
        return
    }

    Row(Modifier.fillMaxSize()) {
        if (wide) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.background) {
                Tab.entries.forEach { t ->
                    NavigationRailItem(
                        selected = stackTab == t, onClick = { switchTab(t) }, icon = { Icon(if (stackTab == t) t.selectedIcon else t.icon, contentDescription = null) },
                        label = { Text(stringResource(t.label), style = MaterialTheme.typography.labelMedium) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
        Scaffold(
            topBar = {
                // Tab roots draw their own bar; every pushed screen gets a back arrow and its title.
                if (currentTab == null) {
                    val title = stringResource(if (top is Screen.EditVoice && vm.voice(top.id) != null) R.string.edit_title_edit else top.title)
                    AppTopBar(
                        title = title,
                        navigationIcon = { IconButton(onClick = ::pop) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) } },
                    )
                }
            },
            bottomBar = {
                if (!wide && currentTab != null) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = stackTab == t, onClick = { switchTab(t) },
                                icon = { Icon(if (stackTab == t) t.selectedIcon else t.icon, contentDescription = null) },
                                label = { Text(stringResource(t.label), style = MaterialTheme.typography.labelMedium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            val contentPadding = if (currentTab != null) PaddingValues(bottom = padding.calculateBottomPadding()) else padding
            val dir = direction
            Box(Modifier.fillMaxSize().padding(contentPadding)) {
                AnimatedContent(
                    targetState = top,
                    transitionSpec = {
                        when {
                            reduced || dir == 0 -> fadeIn(tween(140)) togetherWith fadeOut(tween(90))
                            dir < 0 -> (slideInHorizontally(tween(260)) { -it / 6 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(200)) { it / 6 } + fadeOut(tween(140)))
                            else -> (slideInHorizontally(tween(260)) { it / 6 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(200)) { -it / 6 } + fadeOut(tween(140)))
                        }
                    },
                    label = "screen",
                ) { screen ->
                    when (screen) {
                        is Screen.Tabs -> holder.SaveableStateProvider(screen.tab.name) {
                            when (screen.tab) {
                                Tab.VOICES -> HomeScreen(
                                    vm,
                                    onEdit = { push(Screen.EditVoice(it)) },
                                    onSettings = { switchTab(Tab.SETTINGS) },
                                    onSearch = { push(Screen.Search) },
                                    onModels = { push(Screen.ModelManagement) },
                                )
                                Tab.LAB -> BenchmarkScreen(vm)
                                Tab.SETTINGS -> SettingsScreen(vm, onNavigate = { push(it) })
                            }
                        }
                        Screen.Search -> SearchScreen(vm, onEdit = { push(Screen.EditVoice(it)) })
                        Screen.ModelManagement -> ModelManagementScreen(vm)
                        Screen.Rules -> RulesScreen(vm)
                        Screen.Help -> HelpScreen()
                        Screen.Legal -> LegalScreen()
                        Screen.Acknowledgements -> AcknowledgementsScreen()
                        Screen.About -> AboutScreen(vm.versionName)
                        is Screen.EditVoice -> VoiceEditScreen(vm, screen.id, onDone = ::pop)
                    }
                }
            }
        }
    }
}
