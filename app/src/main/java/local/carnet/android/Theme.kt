package local.carnet.android

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

/** Material 3 Expressive in the device's own colours, light or dark with the system. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CarnetTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
}

@Composable
fun Sym(@DrawableRes id: Int, description: String? = null, modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    Icon(painterResource(id), description, modifier.size(24.dp), tint = if (tint == Color.Unspecified) LocalContentColor.current else tint)
}

val fontNames = listOf("Sans", "Serif", "Mono")

fun fontOf(name: String): FontFamily = when (name) {
    "Serif" -> FontFamily.Serif
    "Mono" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

/** A dialog with one text field: names for new and renamed notes and folders. */
@Composable
fun TextPrompt(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true) },
        confirmButton = { TextButton({ if (value.text.isNotBlank()) onDone(value.text.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun Confirm(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** A row with an icon and a label, for lists in sheets and dialogs. */
@Composable
fun ItemRow(@DrawableRes icon: Int?, label: String, detail: String? = null, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Sym(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** Chooses a folder inside the vault ("" is the top level). */
@Composable
fun VaultFolderPicker(title: String, exclude: String? = null, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val v = Hub.vault ?: return
    Hub.revision
    val folders = listOf("") + v.entries.filter { it.folder && (exclude == null || (it.path != exclude && !it.path.startsWith("$exclude/"))) }.map { it.path }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(folders) { f ->
                    ItemRow(R.drawable.sym_folder, if (f.isEmpty()) v.name else f.substringAfterLast('/'), if ('/' in f) f.substringBeforeLast('/') else null) { onPick(f) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** Browses the phone's storage for a folder to open as a vault. */
@Composable
fun StorageFolderPicker(start: File, onDismiss: () -> Unit, onPick: (File) -> Unit) {
    var dir by remember { mutableStateOf(start.takeIf { it.isDirectory } ?: android.os.Environment.getExternalStorageDirectory()) }
    val children = remember(dir) { dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedWith(compareBy(local.carnet.core.nameOrder) { it.name }) ?: emptyList() }
    val top = android.os.Environment.getExternalStorageDirectory()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dir.name.ifEmpty { "Storage" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (dir != top && dir.parentFile != null) item { ItemRow(R.drawable.sym_arrow_back, "Up") { dir = dir.parentFile!! } }
                items(children) { f -> ItemRow(R.drawable.sym_folder, f.name) { dir = f } }
                if (children.isEmpty()) item { Text("No folders here.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton({ onPick(dir) }) { Text("Open this folder") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    )
}

val Gap = Arrangement.spacedBy(8.dp)
