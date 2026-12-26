// SPDX-License-Identifier: GPL-3.0-or-later
package local.carnet.android

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Escale's look (~/Projects/escale-look.md): one corner scale from the launcher's roundness,
// one search field, connected button groups instead of pill segmented rows.

/**
 * Escale's search bar: one filled field of 48 dp with `medium` corners. A scope (the folder) goes
 * [inside] it as a chip, never as a separate control beside it. With [onClose], the cross at its end
 * closes the field instead of clearing it.
 */
@Composable
fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int = R.drawable.sym_search,
    focus: FocusRequester? = null,
    onSubmit: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    inside: (@Composable RowScope.() -> Unit)? = null,
) {
    Surface(modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sym(icon, null, Modifier.padding(start = 12.dp, end = 12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val style = MaterialTheme.typography.bodyLarge
                if (value.isEmpty()) Text(placeholder, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value, onChange, Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
                    singleLine = true,
                    keyboardOptions = if (onSubmit != null) KeyboardOptions(imeAction = ImeAction.Search) else KeyboardOptions.Default,
                    keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
                    textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                )
            }
            if (value.isNotEmpty() && onClose == null) IconButton({ onChange("") }) { Sym(R.drawable.sym_close, "Clear") }
            if (inside != null) Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) { inside() } else Spacer(Modifier.width(4.dp))
            if (onClose != null) IconButton(onClose) { Sym(R.drawable.sym_close, "Close") }
        }
    }
}

/** A scope inside a [SearchField]: the folder or vault it searches, a tap changes it. */
@Composable
fun ScopeChip(label: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    Surface(onClick, Modifier.heightIn(min = 36.dp), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Sym(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One choice of a [Choices] group. */
class Choice(val label: String, @DrawableRes val icon: Int)

/** Escale's connected button group: `large` outer corners and `small` inner ones, so it follows the roundness. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Choices(choices: List<Choice>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val outer = MaterialTheme.shapes.large
    val inner = MaterialTheme.shapes.small
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        choices.forEachIndexed { i, c ->
            val shape = joined(outer, inner, first = i == 0, last = i == choices.lastIndex)
            ToggleButton(
                i == selected, { onSelect(i) }, Modifier.weight(1f).height(40.dp),
                shapes = ToggleButtonShapes(shape, shape, shape), contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                // Only the chosen one shows its icon, so three labels fit a side panel.
                if (i == selected) {
                    Sym(c.icon, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(c.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun joined(outer: CornerBasedShape, inner: CornerBasedShape, first: Boolean, last: Boolean): CornerBasedShape =
    RoundedCornerShape(
        topStart = if (first) outer.topStart else inner.topStart,
        bottomStart = if (first) outer.bottomStart else inner.bottomStart,
        topEnd = if (last) outer.topEnd else inner.topEnd,
        bottomEnd = if (last) outer.bottomEnd else inner.bottomEnd,
    )

/** Escale's preference group: rows on `surfaceBright`, 2 dp apart, the group's corners `medium`. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.foundation.layout.Column(
        modifier.padding(horizontal = 12.dp).clip(MaterialTheme.shapes.medium),
        verticalArrangement = Arrangement.spacedBy(2.dp), content = content,
    )
}

/** A row of a [Group]. */
@Composable
fun Modifier.groupRow(): Modifier = clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceBright)
