package com.kurulabs.autoearphone

import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.launch
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.dp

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
                StatusCard(model.screen, actions)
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
                TextButton(actions.diagnostics, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.diagnostics))
                }
            }
        }
    }

    if (suspect != null) {
        AlertDialog(
            onDismissRequest = { suspectAddress = null },
            icon = { Icon(painterResource(R.drawable.ic_car), null) },
            title = { Text(stringResource(R.string.car_title)) },
            text = { Text(stringResource(R.string.car_text, suspect.name)) },
            // The safe answer is the prominent one.
            confirmButton = {
                Button({ suspectAddress = null }) { Text(stringResource(R.string.car_cancel)) }
            },
            dismissButton = {
                TextButton({
                    suspectAddress = null
                    actions.pick(suspect)
                }) { Text(stringResource(R.string.car_use)) }
            },
        )
    }
}

@Composable
private fun StatusCard(screen: Screen, actions: MainActions) {
    val context = LocalContext.current
    val colors = toneColors(screen.kind.tone, isSystemInDarkTheme())
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = colors.container, contentColor = colors.onContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PowerButton(screen.on, colors, actions.toggle)
            Text(
                stringResource(if (screen.on) R.string.on else R.string.off),
                style = MaterialTheme.typography.labelLarge,
            )
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusIcon(screen.kind.tone)
                Text(
                    screen.title(context),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(screen.detail(context), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
            screen.fix?.let { fix ->
                Button(
                    { actions.fix(fix) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.fill, contentColor = colors.onFill),
                ) {
                    Text(fix.label(context), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun StatusIcon(tone: Tone) {
    val still = Settings.Global.getFloat(
        LocalContext.current.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) == 0f
    if (tone == Tone.BUSY && !still) {
        CircularProgressIndicator(Modifier.size(32.dp), color = toneColors(tone, isSystemInDarkTheme()).onContainer)
    } else {
        Icon(painterResource(tone.icon), null, Modifier.size(32.dp))
    }
}

/** The on/off control: filled when on, outlined when off. */
@Composable
private fun PowerButton(on: Boolean, colors: ToneColors, toggle: (Boolean) -> Unit) {
    val label = stringResource(R.string.route_switch)
    val state = stringResource(if (on) R.string.on else R.string.off)
    Surface(
        shape = CircleShape,
        color = if (on) colors.fill else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (on) colors.onFill else MaterialTheme.colorScheme.onSurface,
        border = if (on) null else BorderStroke(3.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .size(144.dp)
            .clip(CircleShape)
            .toggleable(value = on, role = Role.Switch, onValueChange = toggle)
            .semantics {
                contentDescription = label
                stateDescription = state
            },
    ) {
        Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_power), null, Modifier.size(64.dp))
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
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            ) {
                Row(
                    Modifier.padding(16.dp).semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_earphone), null, Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(model.chosen.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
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
                Modifier.fillMaxWidth().padding(start = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(if (item.likelyCar) R.drawable.ic_car else R.drawable.ic_bluetooth), null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                }
                val description = stringResource(R.string.pick_description, item.output.name)
                OutlinedButton(
                    { pick(item) },
                    Modifier.heightIn(min = 48.dp).semantics { contentDescription = description },
                ) { Text(stringResource(R.string.pick)) }
            }
        }
        if (model.devices.isEmpty()) {
            Text(stringResource(R.string.no_earphone), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * One tappable indicator per prerequisite. What needs attention gets a full-width highlighted row; the rest
 * are compact tiles, two across, so the main control stays dominant. State is told by glyph and words.
 */
@Composable
private fun ReadinessList(rows: List<Row>, open: (Row) -> Unit) {
    // Two columns leave too little width for large text.
    val columns = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.readiness))
        val (attention, fine) = rows.partition { it.note.level == Level.ATTENTION }
        for (row in attention) Indicator(row, Modifier.fillMaxWidth(), open)
        // These have more to say than half a line holds: a device name or an explanation.
        val (wide, small) = fine.partition {
            it.item == Item.EARPHONE || it.item == Item.CAR ||
                it.note == Note.DEBUG_NOT_NEEDED || it.note == Note.AUTO_ROUTE_FIRST
        }
        for (pair in small.chunked(columns)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (attention) warning.container else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (attention) warning.onContainer else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = label, role = Role.Button) { open(row) },
    ) {
        Row(
            Modifier.fillMaxHeight().heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(row.item.icon), null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(row.item.label), style = MaterialTheme.typography.titleSmall)
                Text(row.text(LocalContext.current), style = MaterialTheme.typography.bodySmall)
            }
            Icon(
                painterResource(row.note.level.icon), null, Modifier.size(18.dp),
                tint = when (row.note.level) {
                    Level.ON -> toneColors(Tone.GOOD, dark).fill
                    Level.ATTENTION -> warning.onContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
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
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

/** [statusFix] avoids a second "open Bluetooth" button when the status card already offers it. */
@Composable
private fun CallsNote(statusFix: Fix?, openBluetooth: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionTitle(stringResource(R.string.calls_title))
            Text(stringResource(R.string.calls_note), style = MaterialTheme.typography.bodyMedium)
            if (statusFix != Fix.BLUETOOTH_SETTINGS) {
                TextButton(openBluetooth, Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.fix_bluetooth_settings))
                }
            }
        }
    }
}
