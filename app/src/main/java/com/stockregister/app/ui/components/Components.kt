package com.stockregister.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.ui.showDate
import com.stockregister.app.ui.theme.ChevronIcon
import com.stockregister.app.ui.theme.cardBorder
import java.time.LocalDate

/** Tells the tab bar that the open page holds typed input that leaving would lose. */
class Unsaved { var dirty by mutableStateOf(false) }
val LocalUnsaved = staticCompositionLocalOf { Unsaved() }

@Composable
fun DiscardDialog(onDiscard: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(R.string.discard_title)) },
        confirmButton = {
            TextButton(onDiscard, Modifier.testTag("discard")) { Text(stringResource(R.string.discard), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onKeep) { Text(stringResource(R.string.keep_editing)) } },
    )
}

/** Narrow screens and large text: side-by-side controls are stacked instead. */
@Composable
fun isCompact(): Boolean = LocalConfiguration.current.screenWidthDp < 360 || LocalDensity.current.fontScale > 1.3f

/** Buttons side by side, or one below the other where their words would be cut. */
@Composable
fun ButtonRow(vararg buttons: @Composable (Modifier) -> Unit) {
    if (isCompact()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { it(Modifier.fillMaxWidth().heightIn(min = 52.dp)) }
    } else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { it(Modifier.weight(1f).heightIn(min = 52.dp).fillMaxHeight()) }
    }
}

val TightButton = PaddingValues(horizontal = 6.dp, vertical = 8.dp)

/** The whole row, words included, is one switch or tick box. */
@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, switch: Boolean = false) {
    Row(
        modifier.heightIn(min = 48.dp).toggleable(checked, enabled, if (switch) Role.Switch else Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!switch) Checkbox(checked, null, enabled = enabled)
        Text(label, if (switch) Modifier.weight(1f) else Modifier)
        if (switch) Switch(checked, null, enabled = enabled)
    }
}

/** Opens and closes the rarely used fields of a page; every page with such fields uses this one. */
@Composable
fun MoreDetails(open: Boolean, onToggle: () -> Unit) {
    TextButton(onToggle, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("more_details")) {
        Text(stringResource(if (open) R.string.less_details else R.string.more_details))
    }
}

/** One row of a list that opens a page or starts something. */
@Composable
fun LinkRow(label: String, modifier: Modifier = Modifier, chevron: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (chevron) Icon(ChevronIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Standard page: title bar, optional back and a scrolling column (or a custom body). With [dirty], leaving asks first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    scroll: Boolean = true,
    dirty: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val unsaved = LocalUnsaved.current
    if (dirty) {
        BackHandler { asking = true }
        DisposableEffect(unsaved) {
            unsaved.dirty = true
            onDispose { unsaved.dirty = false }
        }
    }
    if (asking && onBack != null) DiscardDialog({ asking = false; onBack() }) { asking = false }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                if (onBack != null) {
                    IconButton(onClick = { if (dirty) asking = true else onBack() }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                }
            },
            actions = actions,
            windowInsets = WindowInsets(0),
        )
        val base = Modifier.fillMaxSize().imePadding()
        Column(
            if (scroll) base.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)
            else base.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp), border = cardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

/** Two columns, stacked on narrow screens or large fonts. */
@Composable
fun KeyValue(label: String, value: String, highlight: Boolean = false) {
    val stacked = isCompact()
    val style = MaterialTheme.typography.bodyLarge
    val weight = if (highlight) FontWeight.Bold else FontWeight.Normal
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    if (stacked) {
        Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = labelColor)
            Text(value, style = style, fontWeight = weight)
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, Modifier.weight(0.42f), style = style, color = labelColor)
            Text(value, Modifier.weight(0.58f), style = style, fontWeight = weight, textAlign = TextAlign.End)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

enum class Status(val label: Int, val icon: Int, val light: Color, val dark: Color) {
    AVAILABLE(R.string.status_available, R.drawable.ic_ok, Color(0xFF1B6E20), Color(0xFF81C784)),
    LOW(R.string.status_low, R.drawable.ic_warning, Color(0xFF8A6100), Color(0xFFFFCA28)),
    EXPIRING(R.string.status_expiring, R.drawable.ic_clock, Color(0xFFB54708), Color(0xFFFFA726)),
    EXPIRED(R.string.status_expired, R.drawable.ic_error, Color(0xFFB3261E), Color(0xFFF2B8B5)),
    ZERO(R.string.status_zero, R.drawable.ic_empty, Color(0xFF5F6368), Color(0xFFBDC1C6)),
    DAMAGED(R.string.status_damaged, R.drawable.ic_block, Color(0xFF6A1B9A), Color(0xFFCE93D8)),
    QUARANTINE(R.string.status_quarantine, R.drawable.ic_block, Color(0xFF6A1B9A), Color(0xFFCE93D8)),
}

/** Status is always icon, word and colour together. */
@Composable
fun Badge(status: Status) {
    val color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) status.dark else status.light
    Row(
        Modifier.background(color.copy(alpha = 0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(status.icon), null, Modifier.size(14.dp), tint = color)
        Text(stringResource(status.label), color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Badges(list: List<Status>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { Badge(it) }
    }
}

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    singleLine: Boolean = true,
    error: String? = null,
    tag: String? = null,
) {
    OutlinedTextField(
        value, onChange,
        modifier.fillMaxWidth().then(if (tag != null) Modifier.testTag(tag) else Modifier),
        label = { Text(label) },
        singleLine = singleLine,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        textStyle = if (number) MaterialTheme.typography.headlineSmall else LocalTextStyle.current,
    )
}

/** Read-only drop-down of (value, shown text) pairs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Picker(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tag: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }, modifier) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second.orEmpty(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); open = false })
            }
        }
    }
}

/** Empty string means no date. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, onChange: (String) -> Unit, optional: Boolean = true) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedCard(onClick = { open = true }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(8.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (value.isEmpty()) stringResource(R.string.unknown) else showDate(value), style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (optional && value.isNotEmpty()) TextButton(onClick = { onChange("") }) { Text(stringResource(R.string.clear)) }
    }
    if (open) {
        val start = runCatching { LocalDate.parse(value).toEpochDay() * 86_400_000L }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = start)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L)).toString()) }
                    open = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
}

@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tag: String? = null) {
    Button(
        onClick, modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        enabled = enabled,
    ) { Text(text, style = MaterialTheme.typography.titleMedium) }
}

@Composable
fun ConfirmDialog(
    title: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !busy, modifier = Modifier.testTag("confirm")) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ErrorText(text: String?) {
    if (text != null) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Text(text, Modifier.fillMaxWidth().padding(12.dp).testTag("error"), color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What a paged list shows while it has no rows: still loading, failed (with a retry) or really [empty]. */
@Composable
fun ListState(rows: androidx.paging.compose.LazyPagingItems<*>, empty: String) {
    if (rows.itemCount > 0) return
    when (rows.loadState.refresh) {
        is androidx.paging.LoadState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Empty(stringResource(R.string.load_failed))
            OutlinedButton({ rows.retry() }) { Text(stringResource(R.string.retry)) }
        }
        is androidx.paging.LoadState.Loading -> Empty(stringResource(R.string.loading))
        else -> Empty(empty)
    }
}
