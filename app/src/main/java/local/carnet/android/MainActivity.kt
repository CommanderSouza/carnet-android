package local.carnet.android

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.File
import kotlinx.coroutines.launch
import local.carnet.core.Md
import local.carnet.core.Table
import local.carnet.core.noteName
import local.escale.theme.EscaleTheme

class MainActivity : ComponentActivity() {
    /** Set by the "Quick note" shortcut; read once by the UI. */
    private val pendingCapture = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Hub.init(this)
        if (handleShare(intent)) return
        publishShortcut()
        pendingCapture.value = intent?.action == ACTION_CAPTURE
        if (savedInstanceState == null) openAsked(intent)
        Hub.openFileHandler = { f -> openFile(f) }
        setContent { EscaleTheme { Root(pendingCapture) { finish() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (handleShare(intent)) return
        if (intent.action == ACTION_CAPTURE) pendingCapture.value = true
        openAsked(intent)
    }

    private fun openAsked(intent: Intent?) {
        if (intent?.action == ACTION_OPEN) Hub.asked = intent.getStringExtra("path")
    }

    override fun onStop() {
        super.onStop()
        Hub.stop()
    }

    /**
     * Text shared from another app goes to Quick Notes, like the desktop's `carnet capture`.
     * Shared pictures go there too, saved in the vault's attachment folder like Obsidian's.
     */
    private fun handleShare(intent: Intent?): Boolean {
        if (intent == null) return false
        if (intent.action == Intent.ACTION_SEND_MULTIPLE || (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true)) {
            val uris = if (intent.action == Intent.ACTION_SEND) listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
                else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            val ok = uris.isNotEmpty() && Environment.isExternalStorageManager() && Hub.capturePictures(this, uris)
            val message = when {
                ok -> if (uris.size == 1) "Picture added to Quick Notes" else "Pictures added to Quick Notes"
                !Environment.isExternalStorageManager() -> "Open Carnet once to choose the vault"
                else -> "Carnet could not read the picture"
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            finish()
            return true
        }
        if (intent.action != Intent.ACTION_SEND) return false
        val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
            .filter { it.isNotBlank() }.distinct().joinToString(" ")
        val ok = text.isNotBlank() && Environment.isExternalStorageManager() && Hub.capture(text)
        Toast.makeText(this, if (ok) "Added to Quick Notes" else "Open Carnet once to choose the vault", Toast.LENGTH_SHORT).show()
        finish()
        return true
    }

    private fun publishShortcut() {
        val sm = getSystemService(ShortcutManager::class.java) ?: return
        val capture = ShortcutInfo.Builder(this, "capture")
            .setShortLabel("Quick note")
            .setLongLabel("Add to Quick Notes")
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(Intent(this, MainActivity::class.java).setAction(ACTION_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            .build()
        sm.dynamicShortcuts = listOf(capture)
    }

    /** Pictures, PDFs and other attachments open in the app the phone uses for them. */
    private fun openFile(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { Toast.makeText(this, "No app opens ${file.name}", Toast.LENGTH_SHORT).show() }
    }

    companion object {
        const val ACTION_CAPTURE = "local.carnet.action.CAPTURE"
        /** Escale's: opens the note at `path`, relative to the vault. */
        const val ACTION_OPEN = "local.carnet.action.OPEN"
    }
}

@Composable
private fun Root(pendingCapture: MutableState<Boolean>, finish: () -> Unit) {
    var allFiles by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleResumeEffect(Unit) {
        allFiles = Environment.isExternalStorageManager()
        if (allFiles) Hub.start()
        onPauseOrDispose { Hub.flushAll() }
    }
    LaunchedEffect(Hub.asked, Hub.revision) { Hub.openAsked() }
    when {
        !allFiles -> PermissionScreen()
        Hub.vault == null -> VaultScreen()
        else -> App()
    }
    if (pendingCapture.value && allFiles && Hub.vault != null) CaptureDialog({ pendingCapture.value = false }) { pendingCapture.value = false; finish() }
}

@Composable
private fun Setup(title: String, text: String, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Sym(R.drawable.sym_description, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            content()
        }
    }
}

@Composable
private fun PermissionScreen() {
    val context = LocalContext.current
    Setup(
        "Allow file access",
        "Carnet works on a vault, a folder of Markdown notes that Navette syncs with the computer. " +
            "To read and write the notes, it needs All files access.",
    ) {
        Button({
            context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
        }, Modifier.height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Allow") }
    }
}

@Composable
private fun VaultScreen() {
    var path by rememberSaveable { mutableStateOf(Hub.lastVault ?: Hub.defaultVault.path) }
    var browse by remember { mutableStateOf(false) }
    Setup("Choose the vault", "The folder of notes, as Navette syncs it. ${Hub.defaultVault.path} is where Navette puts Cloud/Notes.") {
        OutlinedTextField(
            path, { path = it }, Modifier.fillMaxWidth(), label = { Text("Folder") }, singleLine = true,
            trailingIcon = { IconButton({ browse = true }) { Sym(R.drawable.sym_folder_open, "Browse") } },
        )
        Spacer(Modifier.height(16.dp))
        Button(
            { File(path.trim()).let { if (it.isDirectory) Hub.openVault(it) else Hub.error = "That folder does not exist." } },
            Modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium,
        ) { Text("Open this vault") }
        Hub.error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (browse) StorageFolderPicker(File(path), { browse = false }) { browse = false; Hub.error = null; Hub.openVault(it) }
}

@Composable
private fun CaptureDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick note") },
        text = {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Added to Quick Notes with the time") })
        },
        confirmButton = { TextButton({ if (text.isNotBlank() && Hub.capture(text)) onDone() }) { Text("Add") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** Dialogs and sheets the main screen can show. */
private sealed interface Show {
    data object Switcher : Show
    data object LinkPicker : Show
    data object Palette : Show
    data object Settings : Show
    data object Tabs : Show
    data object Missing : Show
    data class Panel(val path: String?, val folder: String?) : Show
    data class Asked(val ask: Ask) : Show
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun App() {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val clip = LocalClipboardManager.current
    var show by remember { mutableStateOf<Show?>(null) }
    var jump by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var editing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val tab = Hub.tab
    val place = tab?.place
    val notePath = (place as? Place.Note)?.path

    LaunchedEffect(Hub.message, Hub.error) {
        val m = Hub.error ?: Hub.message ?: return@LaunchedEffect
        Hub.error = null; Hub.message = null
        snack.showSnackbar(m, duration = SnackbarDuration.Long)
    }
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(!drawer.isOpen && tab?.canBack == true) { Hub.back() }
    val finding = notePath != null && Finder.isOpen(notePath)
    BackHandler(!drawer.isOpen && finding) { Finder.close() }

    val onTag: (String) -> Unit = { q -> Side.search(q); scope.launch { drawer.open() } }
    val onJump: (String, Int) -> Unit = { p, line -> jump = p to line }
    val ask: (Ask) -> Unit = { show = Show.Asked(it) }

    val commands = buildList {
        add(Command("New note", R.drawable.sym_note_add) { Hub.newNote() })
        add(Command("New folder", R.drawable.sym_create_new_folder) { Hub.newFolder()?.let { ask(Ask.Rename(it)) } })
        add(Command("Quick switcher", R.drawable.sym_search) { show = Show.Switcher })
        add(Command("Search all notes", R.drawable.sym_search) { Side.tab = SideTab.Search; scope.launch { drawer.open() } })
        add(Command("Graph view", R.drawable.sym_hub) { Hub.openView(Place.Graph) })
        add(Command("Cards View", R.drawable.sym_dashboard) { Hub.openView(Place.Cards) })
        add(Command("Bookmarks", R.drawable.sym_bookmark) { Side.tab = SideTab.Bookmarks; scope.launch { drawer.open() } })
        if (notePath != null) {
            add(Command(if (Hub.reading) "Edit note" else "Reading view", R.drawable.sym_menu_book) { Hub.reading = !Hub.reading; Hub.saveSettings() })
            add(Command("Find in note", R.drawable.sym_search) { Finder.open(notePath) })
            val marked = notePath in Hub.bookmarks
            add(Command(if (marked) "Remove bookmark" else "Bookmark note", R.drawable.sym_bookmark) { Hub.setBookmarked(notePath, !marked) })
            add(Command("Rename note", R.drawable.sym_drive_file_rename_outline) { ask(Ask.Rename(notePath)) })
            add(Command("Move note", R.drawable.sym_drive_file_move) { ask(Ask.Move(notePath)) })
            add(Command("Delete note", R.drawable.sym_delete) { ask(Ask.Delete(notePath)) })
            add(Command("Copy note", R.drawable.sym_content_copy) { Hub.text(notePath)?.let { clip.setText(AnnotatedString(it)) } })
            add(Command("Backlinks, links and outline", R.drawable.sym_side_navigation) { show = Show.Panel(notePath, null) })
        }
        add(Command("Tags and properties of the vault", R.drawable.sym_sell) { show = Show.Panel(null, "") })
        add(Command("Back", R.drawable.sym_arrow_back) { Hub.back() })
        add(Command("Forward", R.drawable.sym_arrow_forward) { Hub.forward() })
        add(Command("New tab", R.drawable.sym_tab) { Hub.newTab() })
        add(Command("Close tab", R.drawable.sym_close) { Hub.closeTab(Hub.current) })
        add(Command("Close all tabs", R.drawable.sym_close) { Hub.closeAll() })
        add(Command("Collapse all folders", R.drawable.sym_unfold_less) { Side.setExpanded(emptySet()) })
        add(Command("Missing links", R.drawable.sym_link_off) { show = Show.Missing })
        add(Command("Settings", R.drawable.sym_settings) { show = Show.Settings })
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Sidebar({ scope.launch { drawer.close() } }, ask, onJump)
            }
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    navigationIcon = { IconButton({ scope.launch { drawer.open() } }) { Sym(R.drawable.sym_folder_open, "Files, search and bookmarks") } },
                    title = {
                        val title = when (place) {
                            is Place.Note -> noteName(place.path)
                            Place.Graph -> "Graph view"
                            Place.Cards -> "Cards View"
                            null -> Hub.vault?.name ?: ""
                        }
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.then(if (notePath != null) Modifier.clickable { ask(Ask.Rename(notePath)) } else Modifier))
                    },
                    actions = {
                        if (notePath != null) {
                            IconButton({ Hub.flushAll(); Hub.reading = !Hub.reading; Hub.saveSettings() }) {
                                val table = Table.formatFor(notePath) != null
                                Sym(
                                    if (Hub.reading) R.drawable.sym_edit_note else if (table) R.drawable.sym_table else R.drawable.sym_menu_book,
                                    if (Hub.reading) "Edit" else if (table) "Table view" else "Reading view",
                                )
                            }
                            IconButton({ show = Show.Panel(notePath, null) }) { Sym(R.drawable.sym_side_navigation, "Backlinks, links and outline") }
                        } else if (place != null) {
                            val folder = when (place) { Place.Graph -> GraphOptions(Hub.vjson("graph")).folder; else -> CardPrefs(Hub.vjson("cards")).folder }
                            IconButton({ show = Show.Panel(null, folder) }) { Sym(R.drawable.sym_side_navigation, "Notes in view") }
                        }
                        MoreMenu(
                            notePath?.let { { Finder.open(it) } }, { show = Show.Panel(null, "") }, { show = Show.Missing }, { ask(Ask.ManageVaults) }, { show = Show.Settings },
                        )
                    },
                )
            },
            bottomBar = {
                val doc = notePath?.let { Hub.doc(it) }
                if (doc != null && editing && imeVisible && !Hub.reading) {
                    Box(Modifier.imePadding()) { FormatBar(doc) { show = Show.LinkPicker } }
                } else if (!imeVisible) {
                    BottomBar(tab, { show = Show.Switcher }, { show = Show.Tabs }) { show = Show.Palette }
                }
            },
        ) { padding ->
            // While finding, the page ends above the keyboard, so no match hides behind it.
            Column(Modifier.padding(padding).fillMaxSize().then(if (finding) Modifier.consumeWindowInsets(padding).imePadding() else Modifier)) {
                if (finding) FindBar()
                Box(Modifier.weight(1f).fillMaxWidth()) { when (place) {
                    is Place.Note -> {
                        val doc = Hub.doc(place.path)
                        if (doc == null) Gone(place.path) else {
                            val j = jump?.takeIf { it.first == place.path }?.second
                            val footer = @Composable { StatusLine(doc) { show = Show.Panel(place.path, null) } }
                            val table = Table.formatFor(place.path)
                            if (Hub.reading && table != null) TableFileView(place.path, doc.value.text, table, footer)
                            else if (Hub.reading) ReadingView(place.path, doc.value.text, j, { jump = null }, onTag, footer)
                            else EditorView(doc, j, { jump = null }, focus, { editing = it }, footer)
                        }
                    }
                    Place.Graph -> GraphView(onTag)
                    Place.Cards -> CardsView(onTag) { show = Show.Panel(it, null) }
                    null -> EmptyTab({ show = Show.Switcher })
                } }
            }
        }
    }

    when (val s = show) {
        null -> Unit
        Show.Switcher -> QuickSwitcher({ show = null }) { p, create ->
            show = null
            if (create) Hub.follow(p) else if (Hub.opensHere(p)) Hub.openNote(p) else Hub.openFile(p)
        }
        Show.LinkPicker -> QuickSwitcher({ show = null }, "Link to a note") { p, _ ->
            show = null
            val doc = notePath?.let { Hub.doc(it) } ?: return@QuickSwitcher
            val name = if (p.endsWith(".md")) noteName(p) else p.substringAfterLast('/')
            historyOf(doc.path).mark(doc.value)
            Hub.edit(doc, Format.insert(doc.value, "[[$name]]"))
            focus.requestFocus()
        }
        Show.Palette -> CommandPalette(commands) { show = null }
        Show.Settings -> SettingsDialog { show = null }
        Show.Tabs -> TabsSheet { show = null }
        Show.Missing -> MissingLinks({ show = null }, onJump)
        is Show.Panel -> RightPanel(s.path, s.folder, { show = null }, onJump, onTag)
        is Show.Asked -> when (val a = s.ask) {
            is Ask.Rename -> {
                val v = Hub.vault
                val isFolder = v?.absolute(a.path)?.isDirectory == true
                TextPrompt(if (isFolder) "Rename folder" else "Rename note", if (isFolder || a.path.endsWith(".md")) noteName(a.path) else a.path.substringAfterLast('/'), "Rename", { show = null }) {
                    show = null; Hub.rename(a.path, it)
                }
            }
            is Ask.Move -> VaultFolderPicker("Move ${noteName(a.path)} to", exclude = a.path.takeIf { Hub.vault?.absolute(it)?.isDirectory == true }, onDismiss = { show = null }) {
                show = null; Hub.move(a.path, it)
            }
            is Ask.Delete -> Confirm("Delete ${noteName(a.path)}?", "It goes to the vault's .trash folder, as in Obsidian.", "Delete", { show = null }) {
                show = null; Hub.trash(a.path)
            }
            is Ask.NewNoteIn -> { show = null; Hub.newNote(a.folder) }
            Ask.OpenVault -> StorageFolderPicker(Hub.vault?.root?.parentFile ?: Environment.getExternalStorageDirectory(), { show = null }) { show = null; Hub.openVault(it) }
            Ask.ManageVaults -> ManageVaults { show = null }
        }
    }
}

/** Navigation and the views, one tap each; note actions are in the palette and the drawer. */
@Composable
private fun BottomBar(tab: TabState?, switcher: () -> Unit, tabs: () -> Unit, palette: () -> Unit) {
    BottomAppBar {
        IconButton({ Hub.back() }, enabled = tab?.canBack == true) { Sym(R.drawable.sym_arrow_back, "Back") }
        IconButton({ Hub.forward() }, enabled = tab?.canForward == true) { Sym(R.drawable.sym_arrow_forward, "Forward") }
        Spacer(Modifier.weight(1f))
        IconButton(switcher) { Sym(R.drawable.sym_search, "Quick switcher") }
        IconButton({ Hub.openView(Place.Graph) }) { Sym(R.drawable.sym_hub, "Graph view") }
        IconButton({ Hub.openView(Place.Cards) }) { Sym(R.drawable.sym_dashboard, "Cards View") }
        IconButton(palette) { Sym(R.drawable.sym_keyboard_command_key, "All commands") }
        IconButton(tabs) {
            BadgedBox({ if (Hub.tabs.size > 1) Badge { Text("${Hub.tabs.size}") } }) { Sym(R.drawable.sym_tab, "Tabs") }
        }
    }
}

@Composable
private fun StatusLine(doc: Doc, onBacklinks: () -> Unit) {
    val v = Hub.vault ?: return
    val format = Table.formatFor(doc.path)
    val line = if (format != null) {
        val shape = remember(doc.value.text) { Table.parse(doc.value.text, format) }
        val rows = (shape.rows.size - 1).coerceAtLeast(0)
        "$rows row${if (rows == 1) "" else "s"}  ·  ${shape.columns} column${if (shape.columns == 1) "" else "s"}"
    } else {
        val (words, chars) = remember(doc.value.text) { Md.counts(doc.value.text) }
        val backlinks = remember(doc.path, Hub.revision, Hub.texts) { v.backlinks(doc.path, Hub.corpus()).size }
        "$backlinks backlinks  ·  $words words  ·  $chars characters"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
        TextButton(onBacklinks) {
            Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Gone(path: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${noteName(path)} no longer exists.", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        FilledTonalButton({ Hub.closeTab(Hub.current) }, Modifier.height(48.dp), shape = MaterialTheme.shapes.medium) { Text("Close tab") }
    }
}

/** A new tab: the quick actions and the notes changed last. */
@Composable
private fun EmptyTab(switcher: () -> Unit) {
    val v = Hub.vault ?: return
    Hub.revision
    val recent = v.notes.sortedByDescending { it.modified }.take(12)
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
        item {
            // The search bar opens the quick switcher, as Escale's opens its search.
            Surface(switcher, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp).height(48.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Sym(R.drawable.sym_search, null, Modifier.padding(horizontal = 12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Find or create a note", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, icon, go) in listOf<Triple<String, Int, () -> Unit>>(
                    Triple("New note", R.drawable.sym_note_add) { Hub.newNote(); Unit },
                    Triple("Graph", R.drawable.sym_hub) { Hub.openView(Place.Graph) },
                    Triple("Cards", R.drawable.sym_dashboard) { Hub.openView(Place.Cards) },
                )) {
                    FilledTonalButton(go, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Sym(icon, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(label, maxLines = 1)
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionLabel("Recently changed", Modifier.padding(start = 8.dp)) }
            item {
                Group(Modifier.padding(bottom = 12.dp)) {
                    for (e in recent) ItemRow(R.drawable.sym_description, e.name, local.carnet.core.parentOf(e.path).ifEmpty { null }, Modifier.groupRow()) { Hub.openNote(e.path) }
                }
            }
        }
    }
}

/** Settings and the rare vault actions, in the top bar's ⋮ menu as in every app of the family. */
@Composable
private fun MoreMenu(find: (() -> Unit)?, tags: () -> Unit, missing: () -> Unit, vaults: () -> Unit, settings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Sym(R.drawable.sym_more_vert, "More") }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium) {
            if (find != null) DropdownMenuItem({ Text("Find in note") }, { open = false; find() }, leadingIcon = { Sym(R.drawable.sym_search) })
            DropdownMenuItem({ Text("Tags and properties") }, { open = false; tags() }, leadingIcon = { Sym(R.drawable.sym_sell) })
            DropdownMenuItem({ Text("Missing links") }, { open = false; missing() }, leadingIcon = { Sym(R.drawable.sym_link_off) })
            DropdownMenuItem({ Text("Manage vaults") }, { open = false; vaults() }, leadingIcon = { Sym(R.drawable.sym_tune) })
            HorizontalDivider()
            DropdownMenuItem({ Text("Settings") }, { open = false; settings() }, leadingIcon = { Sym(R.drawable.sym_settings) })
        }
    }
}
