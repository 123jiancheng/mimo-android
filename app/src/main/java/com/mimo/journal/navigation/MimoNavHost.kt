package com.mimo.journal.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mimo.journal.MimoViewModel
import com.mimo.journal.Reading
import com.mimo.journal.ui.*
import com.mimo.journal.widget.hasMimoWidget

private fun NavHostController.root(route: String) {
    navigate(route) {
        popUpTo("record") { inclusive = route == "record" }
        launchSingleTop = true
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MimoNavHost(
    model: MimoViewModel,
    unlocked: Boolean,
    authenticate: (() -> Unit) -> Unit
) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route?.substringBefore('/')?.substringBefore('?') ?: "record"
    val settings by model.settings.collectAsStateWithLifecycle()
    val journal by model.journal.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val greeting by model.widgetGreeting.collectAsStateWithLifecycle()
    val widgetEntry by model.widgetEntry.collectAsStateWithLifecycle()
    val savedEntry by model.savedEntryId.collectAsStateWithLifecycle()
    val reading by model.reading.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var handledGreeting by remember { mutableIntStateOf(0) }
    val messages = remember { SnackbarHostState() }
    val entries = journal?.getOrNull().orEmpty()

    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        messages.showSnackbar(message)
        model.notice.compareAndSet(message, null)
    }
    val finish = { model.leave(); nav.root("record") }
    LaunchedEffect(greeting, settings, unlocked) {
        if (greeting > handledGreeting && settings != null && (settings?.lock != true || unlocked)) {
            handledGreeting = greeting
            if (route != "record") finish()
        }
    }

    LaunchedEffect(widgetEntry, journal, settings, unlocked, busy) {
        val id = widgetEntry ?: return@LaunchedEffect
        if (journal?.isSuccess != true || settings == null || busy ||
            (settings?.lock == true && !unlocked)) return@LaunchedEffect
        if (!model.widgetEntry.compareAndSet(id, null)) return@LaunchedEffect
        if (entries.any { it.id == id }) {
            finish()
            model.begin(id)
            nav.navigate("chat/$id") { launchSingleTop = true }
        } else {
            finish()
        }
    }

    val goBack = back@{
        if (route == "echo" && reading is Reading.Back) {
            if (!busy) model.flipLetter()
            return@back
        }
        when (route) {
            "echo" -> model.exitReading()
            "example" -> model.closeLetter()
            "chat", "saved" -> model.leave()
        }
        nav.popBackStack()
        Unit
    }
    val isHome = route == "record" || route == "journal"
    LaunchedEffect(savedEntry, backStack, settings, unlocked) {
        val id = savedEntry ?: return@LaunchedEffect
        if (backStack == null || settings == null || (settings?.lock == true && !unlocked)) return@LaunchedEffect
        if (route == "record") nav.navigate("saved/$id") { launchSingleTop = true }
        if (route == "record" || route == "saved") model.acknowledgeMood(id)
    }
    LaunchedEffect(reading, route, settings, unlocked) {
        if (reading is Reading.Front && route in setOf("chat", "example", "entry") &&
            settings != null && (settings?.lock != true || unlocked)) {
            nav.navigate("echo") { launchSingleTop = true }
        }
    }
    val titles = mapOf("saved" to "已记录", "chat" to "倾诉", "flip" to "翻一个面",
        "entry" to "记录详情", "settings" to "设置", "example" to "心事回声",
        "echo" to "心事回声")
    val imeVisible = WindowInsets.isImeVisible
    var tabHeight by remember { mutableIntStateOf(0) }
    val tabPadding = with(LocalDensity.current) { tabHeight.toDp() }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Panel, Night, Night)))
        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        if (settings == null || (settings?.lock == true && !unlocked)) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Titled("MIMO")
                if (settings == null) CircularProgressIndicator()
                else Action("解锁日记") { authenticate {} }
            }
        } else {
            BackHandler(route in setOf("chat", "saved", "echo", "example"), onBack = goBack)
            Column(Modifier.fillMaxSize().imePadding()
                .padding(bottom = if (isHome && !imeVisible) tabPadding else 0.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 54.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    if (isHome) {
                        Row(Modifier.weight(1f).padding(start = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            MimoMark()
                            Text("MIMO", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        }
                        TextButton(onClick = { nav.navigate("settings") }, enabled = !busy) {
                            ActionLabel("设置", "settings")
                        }
                    } else {
                        TextButton(onClick = goBack) { ActionLabel("返回", "back") }
                        Text(titles[route].orEmpty(), Modifier.weight(1f).padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.titleMedium)
                    }
                }
                NavHost(nav, startDestination = "record", modifier = Modifier.weight(1f)) {
                    composable("record") {
                        if (settings?.widgetGuideSeen == false && !remember { hasMimoWidget(context) }) {
                            FirstWidgetGuide(model::markWidgetGuideSeen)
                        }
                        RecordScreen(busy || savedEntry != null, handledGreeting, onMood = model::saveMood,
                            onExample = { model.startExample(); nav.navigate("example") })
                    }
                    composable("saved/{id}") { item ->
                        val id = item.arguments?.getString("id").orEmpty()
                        val entry = entries.find { it.id == id }
                        if (entry == null) EntryUnavailable(journal)
                        else SavedScreen(entry.mood, finish) {
                            model.begin(id)
                            nav.navigate("chat/$id") { popUpTo("saved/$id") { inclusive = true } }
                        }
                    }
                    composable("chat/{id}") { item ->
                        val id = item.arguments?.getString("id").orEmpty()
                        LaunchedEffect(id) { model.begin(id) }
                        val entry = entries.find { it.id == id }
                        if (entry == null) EntryUnavailable(journal)
                        else ConversationScreen(entry, model, finish,
                            flip = { nav.navigate("flip/$id") },
                            open = model::openLetter)
                    }
                    composable("flip/{id}") { item ->
                        val entry = entries.find { it.id == item.arguments?.getString("id") }
                        if (entry == null) EntryUnavailable(journal)
                        else PerspectiveScreen(entry, model, goBack)
                    }
                    composable("journal") {
                        JournalScreen(journal, search, updateSearch = { search = it }) { id, anchor ->
                            nav.navigate("entry/$id" + (anchor?.let { "?anchor=$it" } ?: ""))
                        }
                    }
                    composable("entry/{id}?anchor={anchor}",
                        arguments = listOf(navArgument("anchor") { type = NavType.StringType; nullable = true })) { item ->
                        val entry = entries.find { it.id == item.arguments?.getString("id") }
                        if (entry == null) EntryUnavailable(journal)
                        else DetailScreen(entry, item.arguments?.getString("anchor"), model, goBack) { echoId ->
                            model.openSavedLetter(entry.id, echoId)
                        }
                    }
                    composable("settings") {
                        SettingsScreen(settings ?: return@composable, busy, model, authenticate)
                    }
                    composable("example") {
                        PageColumn {
                            LetterCard(true, busy, model::openLetter, goBack)
                        }
                    }
                    composable("echo") {
                        EchoScreen(model, goBack) {
                            model.exitReading()
                            nav.popBackStack()
                        }
                    }
                }
            }
            if (isHome) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { tabHeight = it.height }) {
                    HorizontalDivider(thickness = 2.dp, color = Border)
                    NavigationBar(containerColor = Night, contentColor = Ink,
                        windowInsets = WindowInsets(0, 0, 0, 0)) {
                        listOf("record" to "记录", "journal" to "回看").forEach { (destination, label) ->
                            NavigationBarItem(route == destination, { if (!busy) nav.root(destination) },
                                icon = { MimoIcon(if (destination == "record") "record" else "journal",
                                    if (route == destination) Brand else Muted) },
                                label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = SurfaceTone, selectedTextColor = Ink, unselectedTextColor = Muted
                                ))
                        }
                    }
                }
            }
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
    }
}
