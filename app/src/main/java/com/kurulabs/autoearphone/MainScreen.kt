package com.kurulabs.autoearphone

import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

data class MainModel(val screen: Screen, val rows: List<Row>, val devices: List<DeviceItem>, val chosen: Output?)

class MainActions(
    val toggle: (Boolean) -> Unit,
    val fix: (Fix) -> Unit,
    val pick: (Output) -> Unit,
    val markCar: (Output, Boolean) -> Unit,
    val open: (Row) -> Unit,
    val diagnostics: () -> Unit,
)

/** Stateless apart from the pending "is this your car?" question. [askAbout] preselects it for previews. */
@Composable
fun MainScreen(model: MainModel, actions: MainActions, askAbout: Output? = null) {
    var suspectAddress by rememberSaveable { mutableStateOf(askAbout?.address) }
    val suspect = model.devices.firstOrNull { it.output.address == suspectAddress }?.output

    val picker = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()

    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // "Off" art when something still has to be done before it can be switched on.
                StatusCard(model.screen, model.rows.any { it.note.level == Level.ATTENTION }, actions)
                val readiness = @Composable {
                    ReadinessList(model.rows) { row ->
                        // A connected or unchosen earphone is sorted out in the picker, not in Settings.
                        if (row.note in listOf(Note.EARPHONE_NONE, Note.EARPHONE_CONNECTED, Note.EARPHONE_ACTIVE) &&
                            model.devices.isNotEmpty()
                        ) {
                            scope.launch { picker.bringIntoView() }
                        } else {
                            actions.open(row)
                        }
                    }
                }
                // With nothing chosen yet, choosing is the next step, so the picker comes first.
                if (model.chosen != null) readiness()
                Earphones(model, Modifier.bringIntoViewRequester(picker), actions.markCar) { item ->
                    if (item.likelyCar) suspectAddress = item.output.address else actions.pick(item.output)
                }
                if (model.chosen == null) readiness()
                CallsNote(model.screen.fix) { actions.fix(Fix.BLUETOOTH_SETTINGS) }
                ClayButton(
                    actions.diagnostics,
                    Modifier.align(Alignment.CenterHorizontally),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) { Text(stringResource(R.string.diagnostics)) }
            }
        }
    }

    if (suspect != null) {
        AlertDialog(
            onDismissRequest = { suspectAddress = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(32.dp),
            icon = { Image(painterResource(R.drawable.art_car), null, Modifier.height(if (largeText()) 64.dp else 112.dp)) },
            title = { Text(stringResource(R.string.car_title)) },
            text = {
                Text(
                    stringResource(R.string.car_text, suspect.name),
                    Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            // The safe answer is the prominent one.
            confirmButton = {
                ClayButton({ suspectAddress = null }) { Text(stringResource(R.string.car_cancel)) }
            },
            dismissButton = {
                TextButton({
                    suspectAddress = null
                    actions.pick(suspect)
                }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.car_use)) }
            },
        )
    }
}

@Composable
private fun largeText() = LocalDensity.current.fontScale > 1.3f

/** The hero: a clay slab in the state's colour. The art only decorates; words and glyphs carry the state. */
@Composable
private fun StatusCard(screen: Screen, somethingToDo: Boolean, actions: MainActions) {
    val context = LocalContext.current
    val colors = toneColors(screen.kind.tone, isSystemInDarkTheme())
    val art = when (screen.kind.tone) {
        Tone.GOOD -> R.drawable.art_on
        Tone.PROBLEM -> R.drawable.art_attention
        Tone.BUSY -> R.drawable.art_off
        Tone.OFF -> if (somethingToDo) R.drawable.art_off else R.drawable.art_ready
    }
    CompositionLocalProvider(LocalContentColor provides colors.onContainer) {
        Column(
            Modifier.fillMaxWidth().clay(colors.container, RoundedCornerShape(36.dp), 6.dp).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Crossfade(art, label = "art") {
                Image(painterResource(it), null, Modifier.height(if (largeText()) 88.dp else 112.dp))
            }
            PowerButton(screen.on, colors, actions.toggle)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusIcon(screen.kind.tone, colors)
                Text(
                    stringResource(if (screen.on) R.string.on else R.string.off),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    screen.title(context),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(screen.detail(context), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
            screen.fix?.let { fix ->
                ClayButton(
                    { actions.fix(fix) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    color = colors.fill,
                    contentColor = colors.onFill,
                ) {
                    Text(fix.label(context), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun StatusIcon(tone: Tone, colors: ToneColors) {
    val still = Settings.Global.getFloat(
        LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) == 0f
    if (tone == Tone.BUSY && !still) {
        CircularProgressIndicator(Modifier.size(36.dp), color = colors.onContainer)
    } else {
        ClayChip(tone.icon, colors.fill, colors.onFill)
    }
}

/**
 * The on/off control, a clay dome in a socket: off it is cream and stands high, on it is coloured and
 * stays pushed in.
 */
@Composable
private fun PowerButton(on: Boolean, colors: ToneColors, toggle: (Boolean) -> Unit) {
    val label = stringResource(R.string.route_switch)
    val state = stringResource(if (on) R.string.on else R.string.off)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateDpAsState(if (pressed) 1.dp else if (on) 4.dp else 11.dp, label = "depth")
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, label = "scale")
    // Off stays quiet in the dark, but must still read as a thing that stands up.
    val dome = when {
        on -> colors.fill
        isSystemInDarkTheme() -> Color(0xFF4A4770)
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    Box(
        Modifier
            .size(168.dp)
            .clip(CircleShape)
            .toggleable(value = on, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = toggle)
            .semantics {
                contentDescription = label
                stateDescription = state
            }
            // The socket the dome sits in.
            .background(Color.Black.copy(alpha = if (isSystemInDarkTheme()) 0.28f else 0.07f))
            .innerShadow(CircleShape, Shadow(radius = 12.dp, color = Color.Black.copy(alpha = 0.22f), offset = DpOffset(0.dp, 5.dp))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(136.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clay(dome, CircleShape, depth),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_power), null, Modifier.size(68.dp),
                tint = if (on) colors.onFill else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun Earphones(
    model: MainModel,
    modifier: Modifier,
    markCar: (Output, Boolean) -> Unit,
    pick: (DeviceItem) -> Unit,
) {
    val chosen = model.devices.firstOrNull { it.chosen }
    val others = model.devices.filterNot { it.chosen }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.earphone))
        if (model.chosen != null) {
            Box(
                Modifier.fillMaxWidth()
                    .clay(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp))
                    .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(24.dp)),
            ) {
                Row(
                    Modifier.padding(16.dp).semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ClayChip(R.drawable.ic_earphone, Indigo, Color.White, size = 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(model.chosen.name, style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(
                                when {
                                    chosen == null -> R.string.device_missing
                                    chosen.active -> R.string.device_active
                                    else -> R.string.device_connected
                                },
                                model.chosen.address.takeLast(5),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (others.isNotEmpty() && model.chosen != null) {
            Text(
                stringResource(R.string.other_devices),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        for (item in others) {
            Row(
                Modifier.fillMaxWidth()
                    .clay(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.likelyCar) {
                    ClayChip(R.drawable.ic_car, Mustard, Color(0xFF2B1B00), Modifier.align(Alignment.Top))
                } else {
                    ClayChip(R.drawable.ic_bluetooth, Indigo, Color.White, Modifier.align(Alignment.Top))
                }
                Column(Modifier.weight(1f)) {
                    Text(item.output.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(
                            when {
                                item.confirmedCar -> R.string.device_car_sure
                                item.likelyCar -> R.string.device_car
                                else -> R.string.device_connected
                            },
                            item.output.address.takeLast(5),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // A guess can be confirmed or denied; the owner's word is never guessed over.
                    if (!item.confirmedCar) CarMark(R.string.mark_car) { markCar(item.output, true) }
                    if (item.likelyCar) CarMark(R.string.mark_not_car) { markCar(item.output, false) }
                    // Beside large text it would squeeze the name into a sliver.
                    if (largeText()) PickButton(item, pick)
                }
                if (!largeText()) PickButton(item, pick)
            }
        }
        if (model.devices.isEmpty()) {
            Text(stringResource(R.string.no_earphone), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PickButton(item: DeviceItem, pick: (DeviceItem) -> Unit) {
    val description = stringResource(R.string.pick_description, item.output.name)
    ClayButton(
        { pick(item) },
        Modifier.semantics { contentDescription = description },
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) { Text(stringResource(R.string.pick)) }
}

/**
 * One tappable indicator per prerequisite. What needs attention gets a full-width highlighted row; the rest
 * are compact tiles, two across, so the main control stays dominant. State is told by glyph and words.
 */
@Composable
private fun ReadinessList(rows: List<Row>, open: (Row) -> Unit) {
    // Two columns leave too little width for large text.
    val columns = if (largeText()) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(R.string.readiness))
        val (attention, fine) = rows.partition { it.note.level == Level.ATTENTION }
        for (row in attention) Indicator(row, Modifier.fillMaxWidth(), open)
        // These have more to say than half a line holds: a device name or an explanation.
        val (wide, small) = fine.partition {
            it.item == Item.EARPHONE || it.item == Item.CAR ||
                it.note == Note.DEBUG_NOT_NEEDED || it.note == Note.AUTO_ROUTE_FIRST
        }
        for (pair in small.chunked(columns)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in pair) Indicator(row, Modifier.weight(1f).fillMaxHeight(), open)
            }
        }
        for (row in wide) Indicator(row, Modifier.fillMaxWidth(), open)
    }
}

@Composable
private fun Indicator(row: Row, modifier: Modifier, open: (Row) -> Unit) {
    val dark = isSystemInDarkTheme()
    val warning = toneColors(Tone.PROBLEM, dark)
    val attention = row.note.level == Level.ATTENTION
    val label = stringResource(R.string.open_setting)
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateDpAsState(if (pressed) 1.dp else 3.dp, label = "depth")
    CompositionLocalProvider(
        LocalContentColor provides if (attention) warning.onContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier
                .clay(if (attention) warning.container else MaterialTheme.colorScheme.surfaceContainer, shape, depth)
                .clip(shape)
                .clickable(interaction, LocalIndication.current, onClickLabel = label, role = Role.Button) { open(row) }
                .heightIn(min = 64.dp)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // What it is, with its state as a second glyph on the corner; the words say both too.
            Box(Modifier.size(42.dp)) {
                if (attention) {
                    ClayChip(row.item.icon, Color(0xFFFFC247), Color(0xFF2B1B00))
                } else {
                    ClayChip(row.item.icon, Indigo, Color.White)
                }
                Icon(
                    painterResource(row.note.level.icon), null,
                    Modifier.align(Alignment.BottomEnd).size(18.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape).padding(1.dp),
                    tint = when (row.note.level) {
                        Level.ON -> toneColors(Tone.GOOD, dark).fill
                        Level.ATTENTION -> if (dark) warning.fill else warning.onContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(row.item.label), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(row.text(LocalContext.current), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun CarMark(label: Int, mark: () -> Unit) =
    // Square-ish corners: a pill clips the first letter once large text wraps.
    TextButton(
        mark,
        Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Text(stringResource(label))
    }

@Composable
private fun SectionTitle(text: String) =
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 4.dp).semantics { heading() },
    )

/** [statusFix] avoids a second "open Bluetooth" button when the status card already offers it. */
@Composable
private fun CallsNote(statusFix: Fix?, openBluetooth: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clay(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(28.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.art_call), null, Modifier.size(44.dp))
            SectionTitle(stringResource(R.string.calls_title))
        }
        Text(stringResource(R.string.calls_note), style = MaterialTheme.typography.bodyLarge)
        if (statusFix != Fix.BLUETOOTH_SETTINGS) {
            ClayButton(
                openBluetooth,
                Modifier.align(Alignment.End),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(stringResource(R.string.fix_bluetooth_settings))
            }
        }
    }
}
