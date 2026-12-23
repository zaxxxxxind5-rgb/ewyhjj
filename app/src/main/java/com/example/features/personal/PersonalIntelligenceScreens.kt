package com.example.features.personal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.database.NoteEntity
import com.example.core.database.ReminderEntity
import com.example.core.database.VisualMemoryEntity
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassIconButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.theme.NyvoraError
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesAndRemindersScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var editingNote by remember { mutableStateOf<NoteEntity?>(null) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showReminderDialog by remember { mutableStateOf(false) }

    val filteredNotes = remember(notes, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) notes else notes.filter {
            it.title.lowercase().contains(q) || it.content.lowercase().contains(q) || it.tag.lowercase().contains(q)
        }
    }
    val filteredReminders = remember(reminders, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) reminders else reminders.filter {
            it.title.lowercase().contains(q) || it.notes.lowercase().contains(q)
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Notes & Reminders",
                subtitle = "Local Room v3 storage with AlarmManager alerts",
                onBack = onBack,
                actions = {
                    LiquidGlassIconButton(
                        onClick = {
                            if (selectedTab == 0) {
                                editingNote = null
                                showNoteDialog = true
                            } else {
                                showReminderDialog = true
                            }
                        },
                        modifier = Modifier.testTag("personal_add_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = if (selectedTab == 0) "New note" else "New reminder",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            )

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Notes (${notes.size})") },
                    icon = { Icon(Icons.Default.StickyNote2, contentDescription = null) },
                    modifier = Modifier.testTag("tab_notes")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Reminders (${reminders.count { !it.isCompleted }})") },
                    icon = { Icon(Icons.Default.Alarm, contentDescription = null) },
                    modifier = Modifier.testTag("tab_reminders")
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(if (selectedTab == 0) "Search notes or tags..." else "Search reminders or tasks...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = nyvoraGlassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personal_search_input")
                )
                Spacer(modifier = Modifier.height(10.dp))

                if (selectedTab == 0) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (filteredNotes.isEmpty()) {
                            item {
                                NyvoraCard {
                                    Text("No notes yet", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "Tap + or say \"Take a note buy milk\" in chat or voice.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(filteredNotes, key = { it.id }) { note ->
                                NoteCard(
                                    note = note,
                                    onEdit = {
                                        editingNote = note
                                        showNoteDialog = true
                                    },
                                    onTogglePin = { viewModel.togglePinNote(note) },
                                    onDelete = { viewModel.deleteNote(note.id) }
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (filteredReminders.isEmpty()) {
                            item {
                                NyvoraCard {
                                    Text("No reminders yet", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "Tap + or say \"Remind me to call Ahmed in 30 minutes\".",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(filteredReminders, key = { it.id }) { reminder ->
                                ReminderCard(
                                    reminder = reminder,
                                    onToggleComplete = { viewModel.toggleReminderComplete(reminder) },
                                    onSnooze15m = { viewModel.snoozeReminder15m(reminder.id) },
                                    onDelete = { viewModel.deleteReminder(reminder.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNoteDialog) {
        NoteEditorDialog(
            initial = editingNote,
            onDismiss = { showNoteDialog = false },
            onSave = { title, content, tag, pinned ->
                viewModel.saveNote(title, content, tag, pinned, editingNote?.id ?: 0L)
                showNoteDialog = false
            }
        )
    }

    if (showReminderDialog) {
        ReminderEditorDialog(
            onDismiss = { showReminderDialog = false },
            onSave = { title, notesText, delayMinutes, recurrence, priority ->
                val dueMs = if (delayMinutes > 0L) System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(delayMinutes) else null
                viewModel.saveReminder(title, notesText, dueMs, recurrence, priority)
                showReminderDialog = false
            }
        )
    }
}

@Composable
private fun NoteCard(
    note: NoteEntity,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit
) {
    NyvoraCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = note.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StatusPill(label = note.tag, tone = if (note.isPinned) PillTone.BLUE else PillTone.NEUTRAL)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = note.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row {
                IconButton(onClick = onTogglePin, modifier = Modifier.testTag("note_pin_${note.id}")) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = if (note.isPinned) "Unpin note" else "Pin note",
                        tint = if (note.isPinned) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.testTag("note_edit_${note.id}")) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit note", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("note_delete_${note.id}")) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete note", tint = NyvoraError)
                }
            }
        }
    }
}

@Composable
private fun ReminderCard(
    reminder: ReminderEntity,
    onToggleComplete: () -> Unit,
    onSnooze15m: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
    val dueText = reminder.dueAtMs?.let { dateFmt.format(Date(it)) } ?: "No time set"

    NyvoraCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleComplete,
                modifier = Modifier.testTag("reminder_toggle_${reminder.id}")
            ) {
                Icon(
                    imageVector = if (reminder.isCompleted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = if (reminder.isCompleted) "Mark pending" else "Mark completed",
                    tint = if (reminder.isCompleted) Color(0xFF34D399) else MaterialTheme.colorScheme.tertiary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reminder.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (reminder.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                )
                if (reminder.notes.isNotBlank()) {
                    Text(
                        text = reminder.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(label = dueText, tone = if (reminder.isCompleted) PillTone.SUCCESS else PillTone.BLUE)
                    if (reminder.recurrence != "NONE") {
                        StatusPill(label = reminder.recurrence, tone = PillTone.NEUTRAL)
                    }
                    if (reminder.priority == "HIGH") {
                        StatusPill(label = "HIGH", tone = PillTone.WARNING)
                    }
                }
            }
            if (!reminder.isCompleted) {
                IconButton(onClick = onSnooze15m, modifier = Modifier.testTag("reminder_snooze_${reminder.id}")) {
                    Icon(Icons.Default.Snooze, contentDescription = "Snooze 15 minutes", tint = MaterialTheme.colorScheme.tertiary)
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.testTag("reminder_delete_${reminder.id}")) {
                Icon(Icons.Default.Delete, contentDescription = "Delete reminder", tint = NyvoraError)
            }
        }
    }
}

@Composable
private fun NoteEditorDialog(
    initial: NoteEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var content by remember { mutableStateOf(initial?.content.orEmpty()) }
    var tag by remember { mutableStateOf(initial?.tag ?: "General") }
    var pinned by remember { mutableStateOf(initial?.isPinned ?: false) }

    AlertDialog(
        containerColor = nyvoraGlassDialogContainerColor(),
        titleContentColor = nyvoraGlassDialogTitleColor(),
        textContentColor = nyvoraGlassDialogTextColor(),
        shape = nyvoraGlassDialogShape(),
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Note" else "Edit Note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("note_dialog_title")
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Content") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("note_dialog_content")
                )
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    label = { Text("Tag") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { pinned = !pinned }
                ) {
                    Checkbox(checked = pinned, onCheckedChange = { pinned = it })
                    Text("Pin to top")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title, content, tag, pinned) },
                enabled = content.isNotBlank() || title.isNotBlank(),
                modifier = Modifier.testTag("note_dialog_save")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderEditorDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, Long, String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var delayMinutes by remember { mutableStateOf(30L) }
    var recurrence by remember { mutableStateOf("NONE") }
    var priority by remember { mutableStateOf("MEDIUM") }

    AlertDialog(
        containerColor = nyvoraGlassDialogContainerColor(),
        titleContentColor = nyvoraGlassDialogTitleColor(),
        textContentColor = nyvoraGlassDialogTextColor(),
        shape = nyvoraGlassDialogShape(),
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text("New Reminder / To-Do") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("What should I remind you about?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("reminder_dialog_title")
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Due in", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0L to "No timer", 15L to "15m", 30L to "30m", 60L to "1h", 180L to "3h", 1440L to "1 day").forEach { (mins, label) ->
                        FilterChip(
                            selected = delayMinutes == mins,
                            onClick = { delayMinutes = mins },
                            label = { Text(label) }
                        )
                    }
                }
                Text("Repeat", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("NONE", "DAILY", "WEEKLY").forEach { rec ->
                        FilterChip(
                            selected = recurrence == rec,
                            onClick = { recurrence = rec },
                            label = { Text(rec) }
                        )
                    }
                }
                Text("Priority", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("LOW", "MEDIUM", "HIGH").forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(p) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title, notes, delayMinutes, recurrence, priority) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("reminder_dialog_save")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun VisualMemoriesScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onOpenVisualLens: () -> Unit
) {
    val memories by viewModel.visualMemories.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var editingMemory by remember { mutableStateOf<VisualMemoryEntity?>(null) }

    val filtered = remember(memories, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) memories else memories.filter {
            it.caption.lowercase().contains(q) ||
                it.contextDescription.lowercase().contains(q) ||
                it.tags.lowercase().contains(q)
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Visual Memories",
                subtitle = "Explicitly saved snapshots (no facial recognition)",
                onBack = onBack,
                actions = {
                    LiquidGlassIconButton(
                        onClick = onOpenVisualLens,
                        modifier = Modifier.testTag("visual_memories_open_lens_btn")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Open Visual Lens", tint = MaterialTheme.colorScheme.tertiary)
                    }
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search captions, context, or tags...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = nyvoraGlassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("visual_memories_search_input")
                )
                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            NyvoraCard {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("No visual memories saved", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        "Open Visual Lens, capture a frame, and tap Save Memory to store important diagrams, notes, or errors locally.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LiquidGlassButton(
                                        onClick = onOpenVisualLens,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Open Visual Lens")
                                    }
                                }
                            }
                        }
                    } else {
                        items(filtered, key = { it.id }) { mem ->
                            NyvoraCard {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(180.dp)
                                    ) {
                                        AsyncImage(
                                            model = File(mem.imagePath),
                                            contentDescription = mem.caption,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(16.dp))
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(mem.caption, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                            if (mem.tags.isNotBlank()) {
                                                Text("Tags: ${mem.tags}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                            }
                                        }
                                        IconButton(onClick = { editingMemory = mem }) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit caption", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { viewModel.deleteVisualMemory(mem.id) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete visual memory", tint = NyvoraError)
                                        }
                                    }
                                    if (mem.contextDescription.isNotBlank()) {
                                        Text(
                                            text = mem.contextDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingMemory?.let { mem ->
        var caption by remember(mem.id) { mutableStateOf(mem.caption) }
        var tags by remember(mem.id) { mutableStateOf(mem.tags) }
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { editingMemory = null },
            title = { Text("Edit Visual Memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = caption,
                        onValueChange = { caption = it },
                        label = { Text("Caption") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tags,
                        onValueChange = { tags = it },
                        label = { Text("Tags") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateVisualMemoryMetadata(mem.id, caption, mem.contextDescription, tags)
                    editingMemory = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingMemory = null }) { Text("Cancel") }
            }
        )
    }
}
