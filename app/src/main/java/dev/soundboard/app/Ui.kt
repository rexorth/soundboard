@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package dev.soundboard.app

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class Tab { SOUNDS, SETTINGS }

@Composable
fun App(vm: BoardViewModel) {
    val sounds by vm.sounds.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.SOUNDS) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importUris(it) }
    val addSounds = { picker.launch(arrayOf("audio/*")) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(enabled = drawer.isOpen) {
        if (editingId != null) editingId = null else scope.launch { drawer.close() }
    }

    fun edit(id: String) {
        editingId = id
        tab = Tab.SOUNDS
        scope.launch { drawer.open() }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.widthIn(max = 380.dp)) {
                DrawerContent(
                    vm = vm,
                    sounds = sounds,
                    settings = settings,
                    tab = tab,
                    onTab = { tab = it },
                    editingId = editingId,
                    onEdit = { editingId = it },
                    onAdd = addSounds,
                    onClose = { scope.launch { drawer.close() } },
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Soundboard", fontWeight = FontWeight.Bold, fontSize = 26.sp) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Open menu")
                        }
                    },
                    actions = {
                        if (playing.isNotEmpty()) {
                            Text(
                                "${playing.size} playing",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        Button(
                            onClick = vm::stopAll,
                            enabled = playing.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.onSurface,
                                contentColor = MaterialTheme.colorScheme.surface,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(AppIcons.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop all")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { inner ->
            Box(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding())) {
                if (sounds.isEmpty()) {
                    EmptyBoard(onAdd = addSounds, onDemo = vm::addDemos, busy = busy)
                } else {
                    Board(
                        sounds = sounds,
                        settings = settings,
                        playing = playing,
                        bottom = inner.calculateBottomPadding(),
                        onPress = vm::press,
                        onEdit = ::edit,
                        onAdd = addSounds,
                    )
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }
}

/* ---------------- main board ---------------- */

@Composable
private fun Board(
    sounds: List<Sound>,
    settings: AppSettings,
    playing: Map<String, PlayInfo>,
    bottom: androidx.compose.ui.unit.Dp,
    onPress: (String) -> Unit,
    onEdit: (String) -> Unit,
    onAdd: () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(settings.padSize.minDp.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(sounds, key = { it.id }) { s ->
            Pad(
                sound = s,
                info = playing[s.id],
                mode = s.mode ?: settings.mode,
                size = settings.padSize,
                touchDown = settings.playOnTouchDown,
                haptics = settings.haptics,
                onPress = { onPress(s.id) },
                onEdit = { onEdit(s.id) },
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "add") {
            Box(
                Modifier
                    .aspectRatio(1f)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp))
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Add, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Add sounds", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Pad(
    sound: Sound,
    info: PlayInfo?,
    mode: RepressMode,
    size: PadSize,
    touchDown: Boolean,
    haptics: Boolean,
    onPress: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = Color(sound.color)
    val fg = if (bg.luminance() > 0.4f) Ink else Color.White
    val view = LocalView.current
    val press by rememberUpdatedState {
        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onPress()
    }
    val edit by rememberUpdatedState {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onEdit()
    }
    val source = remember { MutableInteractionSource() }
    val clickPressed by source.collectIsPressedAsState()
    var downPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (clickPressed || downPressed) 0.95f else 1f, tween(80), label = "scale")

    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(info) {
        if (info == null || info.duration <= 0) {
            progress = 0f
            return@LaunchedEffect
        }
        while (true) {
            val e = withFrameMillis { SystemClock.uptimeMillis() - info.start }
            progress = if (info.loop) (e % info.duration).toFloat() / info.duration
            else (e.toFloat() / info.duration).coerceIn(0f, 1f)
        }
    }

    val gesture = if (touchDown) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    downPressed = true
                    press()
                    tryAwaitRelease()
                    downPressed = false
                },
                onLongPress = { edit() },
            )
        }
    } else {
        Modifier.combinedClickable(
            interactionSource = source,
            indication = ripple(color = fg),
            onClickLabel = "Play",
            onLongClickLabel = "Edit",
            onLongClick = { edit() },
            onClick = { press() },
        )
    }

    Box(
        modifier
            .aspectRatio(1f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (info != null) Modifier.border(3.dp, bg, RoundedCornerShape(27.dp)) else Modifier)
            .padding(5.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(bg)
            .semantics { contentDescription = sound.name + if (info != null) ", playing" else "" }
            .then(gesture),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.Black.copy(alpha = 0.2f)))
        CompositionLocalProvider(LocalContentColor provides fg) {
            Text(
                sound.name,
                color = fg,
                fontSize = size.textSp.sp,
                lineHeight = (size.textSp * 1.12f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart).padding(size.padDp.dp),
            )
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(size.padDp.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(AppIcons.mode(mode), mode.label, Modifier.size(18.dp), tint = fg.copy(alpha = 0.85f))
                if (sound.loop) Icon(AppIcons.Loop, "Loops", Modifier.size(18.dp), tint = fg.copy(alpha = 0.85f))
                Spacer(Modifier.weight(1f))
                if (info != null) EqBars(fg)
            }
        }
    }
}

@Composable
private fun EqBars(color: Color) {
    val t = rememberInfiniteTransition(label = "eq")
    Row(Modifier.height(16.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { i ->
            val h by t.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(350), RepeatMode.Reverse, StartOffset(i * 120)),
                label = "bar$i",
            )
            Box(Modifier.width(4.dp).fillMaxHeight(h).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

@Composable
private fun EmptyBoard(onAdd: () -> Unit, onDemo: () -> Unit, busy: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PALETTE.take(4).forEach { Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(it))) }
        }
        Spacer(Modifier.height(28.dp))
        Text("Your board is empty", fontSize = 30.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            "Add audio files from your phone (MP3, WAV, OGG, M4A…). They're copied into the app, so they stay put even if you move the originals.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAdd, enabled = !busy, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(48.dp)) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add sounds", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onDemo, enabled = !busy, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(48.dp)) {
            Text("Try demo sounds", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Tip: you can also share audio files to Soundboard from your file manager.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/* ---------------- sidebar ---------------- */

@Composable
private fun DrawerContent(
    vm: BoardViewModel,
    sounds: List<Sound>,
    settings: AppSettings,
    tab: Tab,
    onTab: (Tab) -> Unit,
    editingId: String?,
    onEdit: (String?) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                Tab.entries.forEachIndexed { i, t ->
                    SegmentedButton(
                        selected = tab == t,
                        onClick = { onTab(t) },
                        shape = SegmentedButtonDefaults.itemShape(i, Tab.entries.size),
                        icon = {},
                    ) { Text(if (t == Tab.SOUNDS) "Sounds" else "Settings") }
                }
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close menu") }
        }
        val editing = sounds.firstOrNull { it.id == editingId }
        when {
            tab == Tab.SETTINGS -> SettingsPanel(vm, settings, sounds)
            editing != null -> SoundEditor(vm, editing, sounds.indexOf(editing), sounds.size, settings, onBack = { onEdit(null) })
            else -> SoundList(sounds, settings, onAdd, onEdit = { onEdit(it) })
        }
    }
}

@Composable
private fun SoundList(sounds: List<Sound>, settings: AppSettings, onAdd: () -> Unit, onEdit: (String) -> Unit) {
    Column {
        Button(onClick = onAdd, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add sounds", fontWeight = FontWeight.SemiBold)
        }
        SectionLabel(if (sounds.isEmpty()) "No sounds yet" else if (sounds.size == 1) "1 sound" else "${sounds.size} sounds")
        LazyColumn(Modifier.weight(1f)) {
            items(sounds, key = { it.id }) { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onEdit(s.id) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(Color(s.color)))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${(s.mode ?: settings.mode).label} · ${formatDuration(s.durationMs)}${if (s.loop) " · loops" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Text(
                    "Tip: long-press a pad to edit it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SoundEditor(vm: BoardViewModel, sound: Sound, index: Int, count: Int, settings: AppSettings, onBack: () -> Unit) {
    var name by remember(sound.id) { mutableStateOf(sound.name) }
    var confirmDelete by remember { mutableStateOf(false) }
    val update = { change: (Sound) -> Sound -> vm.updateSound(sound.id, change) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("All sounds")
        }
        OutlinedTextField(
            value = name,
            onValueChange = { v ->
                name = v.take(60)
                update { it.copy(name = name.trim().ifEmpty { "Sound" }) }
            },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${formatDuration(sound.durationMs)} · ${formatBytes(sound.sizeBytes)} · ${sound.fileName.substringAfterLast('.').uppercase()}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
        )

        SectionLabel("Colour")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PALETTE.forEach { c ->
                val selected = c == sound.color
                Box(
                    Modifier
                        .size(42.dp)
                        .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(13.dp)) else Modifier)
                        .padding(if (selected) 4.dp else 0.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(c))
                        .selectable(selected = selected, role = Role.RadioButton) { update { it.copy(color = c) } },
                )
            }
        }

        SectionLabel("When pressed while playing")
        RadioRow("Use default", "Currently: ${settings.mode.label}", sound.mode == null) { update { it.copy(mode = null) } }
        RepressMode.entries.forEach { m ->
            RadioRow(m.label, m.desc, sound.mode == m, AppIcons.mode(m)) { update { it.copy(mode = m) } }
        }

        SectionLabel("Volume")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(value = sound.volume, onValueChange = { v -> update { it.copy(volume = v) } }, modifier = Modifier.weight(1f))
            Text("${(sound.volume * 100).roundToInt()}%", Modifier.width(52.dp), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SwitchRow("Loop", "Repeat until stopped", sound.loop) { v -> update { it.copy(loop = v) } }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.press(sound.id) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Preview")
            }
            OutlinedButton(onClick = { vm.move(sound.id, -1) }, enabled = index > 0, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, "Move earlier")
            }
            OutlinedButton(onClick = { vm.move(sound.id, 1) }, enabled = index < count - 1, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, "Move later")
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { confirmDelete = true },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Delete, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Delete sound")
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${sound.name}”?") },
            text = { Text("The app's copy of this sound is removed. Your original file isn't touched.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onBack()
                    vm.delete(sound.id)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingsPanel(vm: BoardViewModel, settings: AppSettings, sounds: List<Sound>) {
    var confirmClear by remember { mutableStateOf(false) }
    val set = vm::updateSettings

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        SectionLabel("When a playing pad is pressed again")
        RepressMode.entries.forEach { m ->
            RadioRow(m.label, m.desc, settings.mode == m, AppIcons.mode(m)) { set { it.copy(mode = m) } }
        }
        Text(
            "Each sound can override this in its own settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )

        SectionLabel("Playback")
        SwitchRow("One sound at a time", "Starting a pad stops the others", settings.exclusive) { v -> set { it.copy(exclusive = v) } }
        FieldLabel("Fade out when stopping")
        Segmented(Fade.entries, settings.fade, { it.label }) { f -> set { it.copy(fade = f) } }
        FieldLabel("Master volume")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(value = settings.masterVolume, onValueChange = { v -> set { it.copy(masterVolume = v) } }, modifier = Modifier.weight(1f))
            Text("${(settings.masterVolume * 100).roundToInt()}%", Modifier.width(52.dp), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionLabel("Pads")
        FieldLabel("Pad size")
        Segmented(PadSize.entries, settings.padSize, { it.label }) { p -> set { it.copy(padSize = p) } }
        Spacer(Modifier.height(8.dp))
        SwitchRow("Play on touch", "Starts the instant you touch a pad. Scrolling the board may trigger sounds.", settings.playOnTouchDown) { v ->
            set { it.copy(playOnTouchDown = v) }
        }
        SwitchRow("Vibrate on tap", "Uses your phone's touch feedback setting", settings.haptics) { v -> set { it.copy(haptics = v) } }
        SwitchRow("Keep screen on", "While the board is open", settings.keepScreenOn) { v -> set { it.copy(keepScreenOn = v) } }

        SectionLabel("Storage")
        Text(
            if (sounds.isEmpty()) "No sounds stored."
            else "${sounds.size} sound${if (sounds.size == 1) "" else "s"} · ${formatBytes(sounds.sumOf { it.sizeBytes })} stored in the app",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
        )
        OutlinedButton(
            onClick = { confirmClear = true },
            enabled = sounds.isNotEmpty(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Remove all sounds") }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Remove all sounds?") },
            text = { Text("This clears the board. Your original files aren't touched.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.deleteAll() }) { Text("Remove all", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

/* ---------------- small building blocks ---------------- */

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp))
}

@Composable
private fun RadioRow(title: String, desc: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(
                selected = o == selected,
                onClick = { onSelect(o) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = {},
            ) { Text(label(o), maxLines = 1) }
        }
    }
}
