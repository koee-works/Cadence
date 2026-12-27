package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.ScheduleRuleType
import com.example.notifications.NotificationHelper
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.setTimesSchedule
import com.example.ui.components.CategorizedIconPicker
import com.example.ui.components.SetTimesEditorBlock
import com.example.ui.components.TagChipPill
import com.example.ui.components.TagEditorDialog
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.TagPalette
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoutineEditorScreen(
    routineId: Long?,
    uiState: CadenceUiState,
    onBack: () -> Unit,
    onSaveRoutine: (
        existingId: Long?,
        name: String,
        notes: String,
        iconKey: String,
        colorArgb: Long,
        ruleType: ScheduleRuleType,
        intervalMinutes: Int,
        loopWindowStartMinutes: Int,
        loopWindowEndMinutes: Int,
        dependsOnRoutineId: Long?,
        dependencyDelayMinutes: Int,
        reminderEnabled: Boolean,
        alertQuality: AlertQuality,
        reminderOffsetMinutes: Int,
        customReminderText: String,
        tagIds: List<Long>,
        startTimerImmediately: Boolean,
        setTimesJson: String?,
    ) -> Unit,
    onCreateTag: (name: String, colorArgb: Long, iconKey: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotifPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var canExactAlarms by remember {
        mutableStateOf(NotificationHelper.canScheduleExactAlarms(context))
    }
    var canFullScreenIntent by remember {
        mutableStateOf(NotificationHelper.canUseFullScreenIntent(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
                canExactAlarms = NotificationHelper.canScheduleExactAlarms(context)
                canFullScreenIntent = NotificationHelper.canUseFullScreenIntent(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
    }

    val existing = routineId?.let { id ->
        uiState.routines.firstOrNull { it.routine.id == id }
    }
    var initializedFromExisting by rememberSaveable(routineId) {
        mutableStateOf(existing != null)
    }

    var name by rememberSaveable(routineId) { mutableStateOf(existing?.routine?.name ?: "") }
    var notes by rememberSaveable(routineId) { mutableStateOf(existing?.routine?.notes ?: "") }
    var iconKey by rememberSaveable(routineId) { mutableStateOf(existing?.routine?.iconKey ?: "child_care") }
    var colorArgb by rememberSaveable(routineId) {
        mutableLongStateOf(existing?.routine?.colorArgb ?: TagPalette[0].value.toLong())
    }
    var ruleType by rememberSaveable(routineId) {
        mutableStateOf(existing?.routine?.ruleType ?: ScheduleRuleType.AFTER_COMPLETION)
    }
    var intervalMinutes by rememberSaveable(routineId) {
        mutableIntStateOf(existing?.routine?.intervalMinutes ?: 180)
    }
    var loopStartMinutes by rememberSaveable(routineId) {
        mutableIntStateOf(existing?.routine?.loopWindowStartMinutes ?: 7 * 60)
    }
    var loopEndMinutes by rememberSaveable(routineId) {
        mutableIntStateOf(existing?.routine?.loopWindowEndMinutes ?: 21 * 60)
    }
    var dependsOnId by rememberSaveable(routineId) {
        mutableStateOf(existing?.routine?.dependsOnRoutineId)
    }
    var dependencyDelayMinutes by rememberSaveable(routineId) {
        mutableIntStateOf(existing?.routine?.dependencyDelayMinutes ?: 0)
    }
    var reminderEnabled by rememberSaveable(routineId) {
        mutableStateOf(existing?.routine?.reminderEnabled ?: true)
    }
    var alertQuality by rememberSaveable(routineId) {
        mutableStateOf(existing?.routine?.alertQuality ?: AlertQuality.STANDARD_NOTIFICATION)
    }
    // New routines start from the Settings default; after that the routine's own lead is used as-is.
    var reminderOffsetMinutes by rememberSaveable(routineId) {
        mutableIntStateOf(existing?.routine?.reminderOffsetMinutes ?: uiState.settings.defaultLeadMinutes)
    }
    var customReminderText by rememberSaveable(routineId) {
        mutableStateOf(existing?.routine?.customReminderText ?: "")
    }
    var selectedTagIdArray by rememberSaveable(routineId) {
        mutableStateOf(existing?.tags?.map { it.id }?.toLongArray() ?: LongArray(0))
    }
    var startTimerImmediately by rememberSaveable(routineId) { mutableStateOf(true) }
    // At Set Times schedule, kept as JSON so it survives configuration changes.
    var setTimesJson by rememberSaveable(routineId) {
        mutableStateOf((existing?.routine?.setTimesSchedule() ?: SetTimesSchedule()).toJson().toString())
    }
    val setTimes = remember(setTimesJson) { SetTimesSchedule.sanitize(setTimesJson) ?: SetTimesSchedule(timesMinutes = emptyList()) }
    var showCreateTagDialog by remember { mutableStateOf(false) }

    LaunchedEffect(routineId, existing?.routine?.id) {
        if (!initializedFromExisting && existing != null) {
            name = existing.routine.name
            notes = existing.routine.notes
            iconKey = existing.routine.iconKey
            colorArgb = existing.routine.colorArgb
            ruleType = existing.routine.ruleType
            intervalMinutes = existing.routine.intervalMinutes
            loopStartMinutes = existing.routine.loopWindowStartMinutes
            loopEndMinutes = existing.routine.loopWindowEndMinutes
            dependsOnId = existing.routine.dependsOnRoutineId
            dependencyDelayMinutes = existing.routine.dependencyDelayMinutes
            reminderEnabled = existing.routine.reminderEnabled
            alertQuality = existing.routine.alertQuality
            reminderOffsetMinutes = existing.routine.reminderOffsetMinutes
            customReminderText = existing.routine.customReminderText
            existing.routine.setTimesSchedule()?.let { setTimesJson = it.toJson().toString() }
            selectedTagIdArray = existing.tags.map { it.id }.toLongArray()
            initializedFromExisting = true
        }
    }

    val availablePrerequisites = remember(uiState.routines, routineId) {
        uiState.routines.map { it.routine }.filter { it.id != routineId }
    }

    val canSave = name.isNotBlank() &&
        (ruleType != ScheduleRuleType.AFTER_DEPENDENCY || dependsOnId != null) &&
        (ruleType != ScheduleRuleType.SET_TIMES || setTimes.problem() == null)

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "New Routine" else "Edit Routine") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            onSaveRoutine(
                                routineId,
                                name,
                                notes,
                                iconKey,
                                colorArgb,
                                ruleType,
                                intervalMinutes,
                                loopStartMinutes,
                                loopEndMinutes,
                                dependsOnId,
                                dependencyDelayMinutes,
                                reminderEnabled,
                                alertQuality,
                                reminderOffsetMinutes,
                                customReminderText,
                                selectedTagIdArray.toList(),
                                startTimerImmediately,
                                if (ruleType == ScheduleRuleType.SET_TIMES) setTimesJson else null,
                            )
                            onBack()
                        },
                        enabled = canSave,
                        shape = CircleShape,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("save_routine_button"),
                    ) {
                        Text("Save")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .testTag("routine_editor_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Identity section
                item {
                    val extended = LocalCadenceColors.current
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = extended.cardSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Activity Identity", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("Routine name (e.g., Feeding, Diaper Change)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("routine_name_input"),
                            )
                            OutlinedTextField(
                                value = notes,
                                onValueChange = { notes = it },
                                label = { Text("Care notes / checklist (optional)") },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Text("Accent Color", style = MaterialTheme.typography.labelMedium)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TagPalette.forEach { swatch ->
                                    val swatchArgb = swatch.value.toLong()
                                    val selected = swatchArgb == colorArgb
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(swatch)
                                            .then(
                                                if (selected) {
                                                    Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .clickable { colorArgb = swatchArgb },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = "Selected color",
                                                tint = LocalCadenceColors.current.heroContent,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            CategorizedIconPicker(
                                selectedIconKey = iconKey,
                                accentColor = Color(colorArgb.toULong()),
                                onSelectIcon = { iconKey = it },
                                compactDialog = false,
                            )
                        }
                    }
                }

                // Rule Type Section
                item {
                    val extended = LocalCadenceColors.current
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = extended.cardSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Timing & Rule", style = MaterialTheme.typography.titleMedium)

                            val rules = listOf(
                                Triple(
                                    ScheduleRuleType.AFTER_COMPLETION,
                                    "From Logged Event",
                                    "Flexible timer starts from whenever you log now (e.g., +3h)",
                                ),
                                Triple(
                                    ScheduleRuleType.SET_TIMES,
                                    "At Set Times",
                                    "Due at chosen times on chosen days (e.g., 8 AM and 8 PM on weekdays)",
                                ),
                                Triple(
                                    ScheduleRuleType.DAILY_LOOP,
                                    "Loop in Day",
                                    "Repeats across a daily active window (e.g., 8 AM – 8 PM)",
                                ),
                                Triple(
                                    ScheduleRuleType.AFTER_DEPENDENCY,
                                    "Dependent Chain",
                                    "Starts automatically once a prerequisite activity is completed",
                                ),
                                Triple(
                                    ScheduleRuleType.MANUAL_ONLY,
                                    "On-Demand",
                                    "Log whenever needed without automatic countdowns",
                                ),
                            )

                            rules.forEach { (type, title, desc) ->
                                val selected = ruleType == type
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        extended.sectionSurface
                                    },
                                    border = if (!selected) BorderStroke(1.dp, extended.cardBorder) else null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { ruleType = type }
                                        .testTag("rule_option_${type.name}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = desc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (selected) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = "Selected rule",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }

                            when (ruleType) {
                                ScheduleRuleType.AFTER_COMPLETION -> {
                                    IntervalPickerBlock(
                                        label = "Timer duration after logging",
                                        minutes = intervalMinutes,
                                        onMinutesChanged = { intervalMinutes = it },
                                    )
                                    if (existing == null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("Start first countdown immediately", style = MaterialTheme.typography.bodyMedium)
                                            Switch(
                                                checked = startTimerImmediately,
                                                onCheckedChange = { startTimerImmediately = it },
                                            )
                                        }
                                    }
                                }
                                ScheduleRuleType.DAILY_LOOP -> {
                                    IntervalPickerBlock(
                                        label = "Repeat interval",
                                        minutes = intervalMinutes,
                                        onMinutesChanged = { intervalMinutes = it.coerceAtLeast(15) },
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        HourWindowStepper(
                                            label = "Window Start",
                                            minutesOfDay = loopStartMinutes,
                                            use24Hour = uiState.settings.use24HourFormat,
                                            onChange = { loopStartMinutes = it },
                                            modifier = Modifier.weight(1f),
                                        )
                                        HourWindowStepper(
                                            label = "Window End",
                                            minutesOfDay = loopEndMinutes,
                                            use24Hour = uiState.settings.use24HourFormat,
                                            onChange = { loopEndMinutes = it },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                ScheduleRuleType.AFTER_DEPENDENCY -> {
                                    Text("Prerequisite Routine (A -> B)", style = MaterialTheme.typography.labelLarge)
                                    if (availablePrerequisites.isEmpty()) {
                                        Text(
                                            text = "Create another routine first so this one can depend on it.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    } else {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            availablePrerequisites.forEach { candidate ->
                                                FilterChip(
                                                    selected = dependsOnId == candidate.id,
                                                    onClick = { dependsOnId = candidate.id },
                                                    label = { Text(candidate.name) },
                                                )
                                            }
                                        }
                                    }
                                    Text("Delay after prerequisite completes", style = MaterialTheme.typography.labelMedium)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(0 to "Immediate", 5 to "5m", 15 to "15m", 30 to "30m", 60 to "1h").forEach { (mins, lbl) ->
                                            FilterChip(
                                                selected = dependencyDelayMinutes == mins,
                                                onClick = { dependencyDelayMinutes = mins },
                                                label = { Text(lbl) },
                                            )
                                        }
                                    }
                                }
                                ScheduleRuleType.MANUAL_ONLY -> Unit
                                ScheduleRuleType.SET_TIMES -> SetTimesEditorBlock(
                                    schedule = setTimes,
                                    // The tally fields are the repository's to set.
                                    onChange = { setTimesJson = it.toJson().toString() },
                                    use24Hour = uiState.settings.use24HourFormat,
                                )
                            }
                        }
                    }
                }

                // Tags Section
                item {
                    val extended = LocalCadenceColors.current
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = extended.cardSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Tags", style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { showCreateTagDialog = true }) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("New Tag")
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                uiState.tags.forEach { tag ->
                                    val isSelected = tag.id in selectedTagIdArray
                                    TagChipPill(
                                        tag = tag,
                                        selected = isSelected,
                                        onClick = {
                                            val next = if (isSelected) {
                                                selectedTagIdArray.filter { it != tag.id }
                                            } else {
                                                selectedTagIdArray.toList() + tag.id
                                            }
                                            selectedTagIdArray = next.distinct().toLongArray()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Alert Quality & Customizable Reminder Section
                item {
                    val extended = LocalCadenceColors.current
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = extended.cardSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Alert & Reminder", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (reminderEnabled) "Choose silent, standard, or alarm alert" else "Alerts muted for this routine",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = reminderEnabled,
                                    onCheckedChange = { reminderEnabled = it },
                                    modifier = Modifier.testTag("routine_reminder_switch"),
                                )
                            }

                            if (reminderEnabled) {
                                Text("Alert Quality", style = MaterialTheme.typography.labelLarge)

                                val qualityOptions = listOf(
                                    Triple(
                                        AlertQuality.SILENT_NOTIFICATION,
                                        "Silent",
                                        "Quiet banner in shade; no sound or vibration",
                                    ),
                                    Triple(
                                        AlertQuality.STANDARD_NOTIFICATION,
                                        "Standard",
                                        "Reminder sound and vibration with Log & Snooze",
                                    ),
                                    Triple(
                                        AlertQuality.ALARM,
                                        "Alarm",
                                        "Urgent looping alarm tone & full-screen alert",
                                    ),
                                )

                                qualityOptions.forEach { (quality, title, desc) ->
                                    val selected = alertQuality == quality
                                    val qualityIcon = when (quality) {
                                        AlertQuality.SILENT_NOTIFICATION -> Icons.Rounded.NotificationsPaused
                                        AlertQuality.STANDARD_NOTIFICATION -> Icons.Rounded.NotificationsActive
                                        AlertQuality.ALARM -> Icons.Rounded.Alarm
                                    }
                                    val containerColor = when {
                                        selected && quality == AlertQuality.ALARM -> MaterialTheme.colorScheme.secondaryContainer
                                        selected -> MaterialTheme.colorScheme.primaryContainer
                                        else -> extended.sectionSurface
                                    }
                                    val iconTint = when {
                                        selected && quality == AlertQuality.ALARM -> MaterialTheme.colorScheme.onSecondaryContainer
                                        selected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }

                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = containerColor,
                                        border = if (!selected) BorderStroke(1.dp, extended.cardBorder) else null,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(MaterialTheme.shapes.medium)
                                            .clickable { alertQuality = quality }
                                            .testTag("alert_quality_${quality.name}"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(
                                                imageVector = qualityIcon,
                                                contentDescription = null,
                                                tint = iconTint,
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    text = desc,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (selected) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = "Selected alert quality",
                                                    tint = iconTint,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (alertQuality == AlertQuality.ALARM &&
                                    (!hasNotifPermission || !canExactAlarms || !canFullScreenIntent)
                                ) {
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = "Extra permissions improve Alarm reliability",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            Text(
                                                text = "Allow exact alarm timing and full-screen lock-screen display so this alarm triggers on time even when locked.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (!hasNotifPermission) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                            } else {
                                                                NotificationHelper.openNotificationSettings(context)
                                                            }
                                                        },
                                                        shape = CircleShape,
                                                    ) {
                                                        Text("Allow Notifications")
                                                    }
                                                }
                                                if (!canExactAlarms) {
                                                    OutlinedButton(
                                                        onClick = { NotificationHelper.openExactAlarmSettings(context) },
                                                        shape = CircleShape,
                                                    ) {
                                                        Text("Allow Exact Alarms")
                                                    }
                                                }
                                                if (!canFullScreenIntent) {
                                                    OutlinedButton(
                                                        onClick = { NotificationHelper.openFullScreenIntentSettings(context) },
                                                        shape = CircleShape,
                                                    ) {
                                                        Text("Allow Full-Screen")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Text("Lead time", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(0 to "At due", 5 to "5m early", 10 to "10m early", 15 to "15m early", 30 to "30m early").forEach { (mins, lbl) ->
                                        FilterChip(
                                            selected = reminderOffsetMinutes == mins,
                                            onClick = { reminderOffsetMinutes = mins },
                                            label = { Text(lbl) },
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = customReminderText,
                                    onValueChange = { customReminderText = it },
                                    label = { Text("Custom alert message (optional)") },
                                    maxLines = 2,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateTagDialog) {
        TagEditorDialog(
            onDismiss = { showCreateTagDialog = false },
            onSave = { tagName, tagColor, tagIcon ->
                onCreateTag(tagName, tagColor, tagIcon)
                showCreateTagDialog = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntervalPickerBlock(
    label: String,
    minutes: Int,
    onMinutesChanged: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FilledTonalIconButton(
                onClick = { onMinutesChanged((minutes - 15).coerceAtLeast(15)) },
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease 15 minutes")
            }
            Text(
                text = TimeFormatters.formatDurationMinutes(minutes),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            FilledTonalIconButton(
                onClick = { onMinutesChanged((minutes + 15).coerceAtMost(24 * 60)) },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase 15 minutes")
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(60 to "1h", 120 to "2h", 150 to "2h 30m", 180 to "3h", 240 to "4h", 360 to "6h").forEach { (preset, text) ->
                FilterChip(
                    selected = minutes == preset,
                    onClick = { onMinutesChanged(preset) },
                    label = { Text(text) },
                )
            }
        }
    }
}

@Composable
private fun HourWindowStepper(
    label: String,
    minutesOfDay: Int,
    use24Hour: Boolean,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCadenceColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = extended.sectionSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(
                text = TimeFormatters.formatMinuteOfDay(minutesOfDay, use24Hour),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { onChange((minutesOfDay - 60 + 1440) % 1440) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Earlier", modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = { onChange((minutesOfDay + 60) % 1440) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Later", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
