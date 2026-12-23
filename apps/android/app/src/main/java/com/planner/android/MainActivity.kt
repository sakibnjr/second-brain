package com.planner.android

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.planner.android.focus.FocusTimerController
import com.planner.android.focus.FocusTimerManager
import com.planner.android.data.GamificationManager
import com.planner.android.data.database.AppDatabase
import com.planner.android.data.repository.IdeaRepository
import com.planner.android.data.repository.LearningRepository
import com.planner.android.data.repository.TaskRepository
import com.planner.android.notifications.ReminderScheduler
import com.planner.android.sync.LocalAuthServer
import com.planner.android.sync.SupabaseClient
import com.planner.android.sync.SyncWorker
import com.planner.android.ui.components.ScheduleReminderCard
import com.planner.android.ui.screens.*
import com.planner.android.ui.utils.DateUtils
import com.planner.android.ui.utils.TaskFilters
import com.planner.android.ui.theme.AppThemeMode
import com.planner.android.ui.theme.LocalSecondBrainColors
import com.planner.android.ui.theme.SecondBrainTheme
import com.planner.android.ui.theme.ThemePreferences
import com.planner.android.ui.theme.editorialOutlineFieldColors
import com.planner.android.ui.viewmodels.*
import kotlinx.coroutines.launch

data class LearnNavigationRequest(
    val resourceId: String?,
    val status: String?
)

class MainActivity : ComponentActivity() {

    private lateinit var themePreferences: ThemePreferences
    private var themeMode by mutableStateOf(AppThemeMode.SYSTEM)
    private var learnNavigationRequest by mutableStateOf<LearnNavigationRequest?>(null)
    private var focusNavigationRequest by mutableStateOf(false)

    companion object {
        const val EXTRA_OPEN_LEARN = "com.planner.android.extra.OPEN_LEARN"
        const val EXTRA_OPEN_FOCUS = "com.planner.android.extra.OPEN_FOCUS"
        const val EXTRA_LEARNING_RESOURCE_ID = "com.planner.android.extra.LEARNING_RESOURCE_ID"
        const val EXTRA_LEARNING_STATUS = "com.planner.android.extra.LEARNING_STATUS"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. Setup Notification Channel & Gamification
        GamificationManager.init(applicationContext)
        ReminderScheduler.createNotificationChannel(applicationContext)
        ReminderScheduler.scheduleDayEndReminder(applicationContext)

        // 2. Initialize local-first SQLite persistence & repositories
        val database = AppDatabase.getDatabase(applicationContext)
        val taskRepository = TaskRepository(
            database.taskDao(),
            database.mutationQueueDao(),
            applicationContext
        )
        val ideaRepository = IdeaRepository(
            database.ideaDao(),
            database.mutationQueueDao(),
            applicationContext
        )
        val learningRepository = LearningRepository(
            database,
            applicationContext
        )

        // 3. Initialize Supabase Auth & WorkManager Cloud Sync
        val supabaseClient = SupabaseClient.getInstance(applicationContext)
        SyncWorker.schedulePeriodicSync(applicationContext)
        supabaseClient.scheduleDebouncedSync(1000)

        // Reschedule any pending task alarms
        lifecycleScope.launch {
            ReminderScheduler.rescheduleAllFromDatabase(applicationContext)
        }

        // Handle Google OAuth deep link if launched via redirect
        handleDeepLink(intent)
        FocusTimerController.ensureService(applicationContext)

        themePreferences = ThemePreferences(applicationContext)
        themeMode = themePreferences.getMode()

        setContent {
            val darkTheme = themeMode.isDark(isSystemInDarkTheme())
            SecondBrainTheme(darkTheme = darkTheme, window = window) {
                MainScreen(
                    database = database,
                    taskRepository = taskRepository,
                    ideaRepository = ideaRepository,
                    learningRepository = learningRepository,
                    supabaseClient = supabaseClient,
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        themePreferences.setMode(mode)
                        themeMode = mode
                    },
                    learnNavigationRequest = learnNavigationRequest,
                    onClearLearnNavigationRequest = { learnNavigationRequest = null },
                    focusNavigationRequest = focusNavigationRequest,
                    onClearFocusNavigationRequest = { focusNavigationRequest = false }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val supabaseClient = SupabaseClient.getInstance(applicationContext)
        if (supabaseClient.userProfile.value.isLoggedIn) {
            supabaseClient.scheduleDebouncedSync(1000)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_FOCUS, false) == true) {
            focusNavigationRequest = true
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_LEARN, false) == true) {
            learnNavigationRequest = LearnNavigationRequest(
                resourceId = intent.getStringExtra(EXTRA_LEARNING_RESOURCE_ID),
                status = intent.getStringExtra(EXTRA_LEARNING_STATUS)
            )
        }
        val uri = intent?.data ?: return
        if (uri.scheme == "secondbrain" && (uri.host == "auth-callback" || uri.host.isNullOrBlank())) {
            LocalAuthServer.stop()
            val supabaseClient = SupabaseClient.getInstance(applicationContext)
            lifecycleScope.launch {
                supabaseClient.handleOAuthCallback(uri)
                SyncWorker.enqueueImmediateSync(applicationContext)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    database: AppDatabase,
    taskRepository: TaskRepository,
    ideaRepository: IdeaRepository,
    learningRepository: LearningRepository,
    supabaseClient: SupabaseClient,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    learnNavigationRequest: LearnNavigationRequest? = null,
    onClearLearnNavigationRequest: () -> Unit = {},
    focusNavigationRequest: Boolean = false,
    onClearFocusNavigationRequest: () -> Unit = {}
) {
    // 0 = Home, 1 = Tasks, 2 = Ideas, 3 = Learning, 4 = Settings, 5 = Focus
    var selectedItem by rememberSaveable {
        mutableStateOf(
            when {
                learnNavigationRequest != null -> 3
                focusNavigationRequest -> 5
                else -> 0
            }
        )
    }
    var previousItem by rememberSaveable { mutableStateOf(0) }
    var focusPreviousItem by rememberSaveable { mutableStateOf(0) }
    var showUniversalQuickAdd by rememberSaveable { mutableStateOf(false) }
    var showAddIdeaDialog by rememberSaveable { mutableStateOf(false) }
    var showAddCourseDialog by rememberSaveable { mutableStateOf(false) }

    // Hoist list state so tab switches and activity recreation restore each scroll position.
    val dashboardListState = rememberLazyListState()
    val tasksListState = rememberLazyListState()
    val ideasListState = rememberLazyListState()
    val learningListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()
    val context = LocalContext.current
    val focusTimerManager = remember(context) { FocusTimerManager.getInstance(context) }

    BackHandler(enabled = selectedItem == 4 || selectedItem == 5) {
        selectedItem = if (selectedItem == 5) focusPreviousItem else previousItem
    }

    val userProfile by supabaseClient.userProfile.collectAsState()
    val syncStatus by supabaseClient.syncStatus.collectAsState()
    val pendingSyncCount by database.mutationQueueDao().getPendingCountFlow()
        .collectAsState(initial = 0)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // ViewModels with factories
    val dashboardViewModel: DashboardViewModel = viewModel(
        factory = DashboardViewModelFactory(
            taskRepository,
            ideaRepository,
            learningRepository,
            database.mutationQueueDao()
        )
    )
    val taskViewModel: TaskViewModel = viewModel(
        factory = TaskViewModelFactory(taskRepository)
    )
    val ideaViewModel: IdeaViewModel = viewModel(
        factory = IdeaViewModelFactory(ideaRepository)
    )
    val learningViewModel: LearningViewModel = viewModel(
        factory = LearningViewModelFactory(learningRepository)
    )

    LaunchedEffect(learnNavigationRequest) {
        val request = learnNavigationRequest ?: return@LaunchedEffect
        selectedItem = 3
        learningViewModel.setPlatformFilter(null)
        learningViewModel.setSearchQuery("")
        learningViewModel.setStatusFilter(request.status ?: "all")
        if (request.resourceId == null) {
            onClearLearnNavigationRequest()
        }
    }

    LaunchedEffect(focusNavigationRequest) {
        if (!focusNavigationRequest) return@LaunchedEffect
        if (selectedItem != 5) focusPreviousItem = selectedItem
        selectedItem = 5
        onClearFocusNavigationRequest()
    }

    val pendingSyncLabel = if (pendingSyncCount == 1) "1 change" else "$pendingSyncCount changes"
    val syncPillColor = when {
        syncStatus.state == "syncing" -> LocalSecondBrainColors.current.warning
        !userProfile.isLoggedIn -> MaterialTheme.colorScheme.onSurfaceVariant
        syncStatus.state == "offline" -> MaterialTheme.colorScheme.onSurfaceVariant
        syncStatus.state == "error" -> MaterialTheme.colorScheme.error
        pendingSyncCount > 0 -> LocalSecondBrainColors.current.warning
        syncStatus.state == "synced" -> LocalSecondBrainColors.current.success
        else -> MaterialTheme.colorScheme.primary
    }
    val syncPillLabel = when {
        syncStatus.state == "syncing" -> "Syncing"
        !userProfile.isLoggedIn -> "Local"
        syncStatus.state == "offline" -> "Offline"
        syncStatus.state == "error" -> "Error"
        pendingSyncCount > 0 -> "Pending"
        syncStatus.state == "synced" -> "Synced"
        else -> "Ready"
    }
    val syncPillDescription = when {
        !userProfile.isLoggedIn -> "Local mode · $pendingSyncLabel saved on this phone. Open settings to sign in and sync."
        syncStatus.state == "syncing" -> syncStatus.message
        syncStatus.state == "offline" || syncStatus.state == "error" ->
            "${syncStatus.message}. Tap to retry."
        pendingSyncCount > 0 -> "$pendingSyncLabel waiting. Tap to sync now."
        else -> "${syncStatus.message}. Tap to sync now."
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (selectedItem == 4 || selectedItem == 5) {
                            IconButton(
                                onClick = {
                                    selectedItem = if (selectedItem == 5) focusPreviousItem else previousItem
                                }
                            ) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (selectedItem == 4) "Settings" else "Focus",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        } else if (selectedItem == 0) {
                            Surface(
                                modifier = Modifier.size(44.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "SB",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = when (selectedItem) {
                                    1 -> "Tasks"
                                    2 -> "Ideas"
                                    3 -> "Learn"
                                    else -> "Second Brain"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                },
                actions = {
                    if (selectedItem != 4 && selectedItem != 5) {
                        // 1. Live sync state from auth, connectivity, errors and the mutation queue.
                        Surface(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = syncPillDescription
                                }
                                .clickable {
                                    if (userProfile.isLoggedIn) {
                                        scope.launch { supabaseClient.syncNow() }
                                    } else {
                                        previousItem = selectedItem
                                        selectedItem = 4
                                    }
                                },
                            shape = RoundedCornerShape(16.dp),
                            color = if (userProfile.isLoggedIn) {
                                syncPillColor.copy(alpha = 0.15f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(syncPillColor)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = syncPillLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = syncPillColor
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))

                        // 2. Profile / Settings avatar button
                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (selectedItem != 4) {
                                        previousItem = selectedItem
                                        selectedItem = 4
                                    }
                                },
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 2.dp,
                            shape = CircleShape
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (userProfile.isLoggedIn && !userProfile.name.isNullOrBlank()) {
                                    Text(
                                        text = userProfile.name.take(1).uppercase(),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = if (selectedItem == 4) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.semantics { contentDescription = "Open settings" }
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.Settings,
                                        contentDescription = "Open settings",
                                        modifier = Modifier.size(19.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            if (selectedItem != 4 && selectedItem != 5) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp),
                    shape = RoundedCornerShape(36.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        BottomNavItem(
                            icon = Icons.Filled.Home,
                            label = "Home",
                            isSelected = selectedItem == 0
                        ) {
                            selectedItem = 0
                        }

                        BottomNavItem(
                            icon = Icons.Filled.CheckCircle,
                            label = "Tasks",
                            isSelected = selectedItem == 1
                        ) {
                            selectedItem = 1
                        }

                        Surface(
                            modifier = Modifier
                                .size(52.dp)
                                .shadow(
                                    elevation = 8.dp,
                                    shape = CircleShape,
                                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                )
                                .clip(CircleShape)
                                .clickable {
                                    when (selectedItem) {
                                        0, 1 -> showUniversalQuickAdd = true
                                        2 -> showAddIdeaDialog = true
                                        3 -> showAddCourseDialog = true
                                        else -> showUniversalQuickAdd = true
                                    }
                                },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = when (selectedItem) {
                                        0, 1 -> "Add task"
                                        2 -> "Add idea"
                                        3 -> "Add learning resource"
                                        else -> "Add new"
                                    },
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }

                        BottomNavItem(
                            icon = Icons.Filled.Lightbulb,
                            label = "Ideas",
                            isSelected = selectedItem == 2
                        ) {
                            selectedItem = 2
                        }

                        BottomNavItem(
                            icon = Icons.Filled.School,
                            label = "Learn",
                            isSelected = selectedItem == 3
                        ) {
                            selectedItem = 3
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            color = MaterialTheme.colorScheme.background
        ) {
            when (selectedItem) {
                0 -> DashboardScreen(
                    viewModel = dashboardViewModel,
                    userName = if (userProfile.isLoggedIn && !userProfile.name.isNullOrBlank()) userProfile.name else null,
                    onNavigate = { destination ->
                        when (destination) {
                            is DashboardDestination.Tab -> selectedItem = destination.index
                            is DashboardDestination.Tasks -> {
                                taskViewModel.setSearchQuery("")
                                taskViewModel.setStatusFilter(
                                    when (destination.filter) {
                                        DashboardTaskFilter.TODAY -> TaskFilters.TODAY
                                        DashboardTaskFilter.OVERDUE -> TaskFilters.OVERDUE
                                        DashboardTaskFilter.ALL -> TaskFilters.ALL
                                    }
                                )
                                selectedItem = 1
                            }
                            DashboardDestination.CaptureIdea -> {
                                selectedItem = 2
                                showAddIdeaDialog = true
                            }
                            DashboardDestination.AddLearningResource -> {
                                selectedItem = 3
                                showAddCourseDialog = true
                            }
                            DashboardDestination.OpenFocus -> {
                                focusPreviousItem = selectedItem
                                selectedItem = 5
                            }
                        }
                    },
                    onOpenQuickAdd = { showUniversalQuickAdd = true },
                    listState = dashboardListState,
                    snackbarHostState = snackbarHostState
                )
                1 -> TasksScreen(
                    viewModel = taskViewModel,
                    listState = tasksListState,
                    snackbarHostState = snackbarHostState
                )
                2 -> IdeasScreen(
                    viewModel = ideaViewModel,
                    showAddDialog = showAddIdeaDialog,
                    onDismissAddDialog = { showAddIdeaDialog = false },
                    listState = ideasListState
                )
                3 -> LearningScreen(
                    viewModel = learningViewModel,
                    showAddDialog = showAddCourseDialog,
                    onDismissAddDialog = { showAddCourseDialog = false },
                    listState = learningListState,
                    targetResourceId = learnNavigationRequest?.resourceId,
                    onTargetResourceShown = onClearLearnNavigationRequest
                )
                4 -> SettingsScreen(
                    supabaseClient = supabaseClient,
                    mutationQueueDao = database.mutationQueueDao(),
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    onOpenFocus = {
                        focusPreviousItem = selectedItem
                        selectedItem = 5
                    },
                    listState = settingsListState
                )
                5 -> FocusScreen(manager = focusTimerManager)
            }
        }
    }

    // Universal Quick Add Task Modal Dialog
    if (showUniversalQuickAdd) {
        UniversalQuickAddTaskDialog(
            onDismiss = { showUniversalQuickAdd = false },
            onConfirm = { title, desc, priority, dueAtIso, reminderAtIso ->
                scope.launch {
                    taskRepository.createTask(
                        title = title,
                        description = desc.ifBlank { null },
                        priority = priority,
                        dueAt = dueAtIso,
                        reminderAt = reminderAtIso
                    )
                }
                showUniversalQuickAdd = false
            }
        )
    }
}

@Composable
fun BottomNavItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .defaultMinSize(
                minWidth = if (isSelected) 80.dp else 48.dp,
                minHeight = 56.dp
            )
            .clip(RoundedCornerShape(28.dp))
            .background(
                if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                RoundedCornerShape(28.dp)
            )
            .semantics(mergeDescendants = true) {
                contentDescription = label
            }
            .selectable(
                selected = isSelected,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (isSelected) activeColor else inactiveColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) activeColor else inactiveColor
        )
    }
}

@Composable
fun UniversalQuickAddTaskDialog(
    onDismiss: () -> Unit,
    onConfirm: (title: String, description: String, priority: String, dueAtIso: String?, reminderAtIso: String?) -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var priority by rememberSaveable { mutableStateOf("medium") }
    var dueAtIso by rememberSaveable { mutableStateOf<String?>(DateUtils.localEndOfDayIso()) }
    var reminderAtIso by rememberSaveable { mutableStateOf<String?>(null) }

    val dueSubtitle = dueAtIso?.let { value ->
        DateUtils.parseSmartDueDate(value)?.label?.let { "Due $it" } ?: "Scheduled"
    } ?: "No due date"
    val colorScheme = MaterialTheme.colorScheme
    val fieldColors = editorialOutlineFieldColors()
    val priorityOptions = listOf(
        Triple("low", "Low", LocalSecondBrainColors.current.success),
        Triple("medium", "Medium", LocalSecondBrainColors.current.warning),
        Triple("high", "High", MaterialTheme.colorScheme.error)
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .imePadding(),
            shape = RoundedCornerShape(28.dp),
            color = colorScheme.surface,
            contentColor = colorScheme.onSurface,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "New task",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = dueSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Close",
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = { Text("Task name", fontSize = 14.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        colors = fieldColors
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        placeholder = { Text("Note (optional)", fontSize = 13.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        minLines = 1,
                        maxLines = 3,
                        colors = fieldColors
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Priority",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        priorityOptions.forEach { (key, label, dotColor) ->
                            val isSelected = priority == key
                            Surface(
                                onClick = { priority = key },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) colorScheme.primaryContainer else Color.Transparent,
                                contentColor = if (isSelected) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) colorScheme.primary else colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .background(dotColor, CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                ScheduleReminderCard(
                    dueAtIso = dueAtIso,
                    onDueChange = { dueAtIso = it },
                    reminderAtIso = reminderAtIso,
                    onReminderChange = { reminderAtIso = it }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Cancel", color = colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = {
                            if (title.isNotBlank()) {
                                onConfirm(title.trim(), description.trim(), priority, dueAtIso, reminderAtIso)
                            }
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = colorScheme.onPrimary,
                            disabledContainerColor = colorScheme.surfaceVariant,
                            disabledContentColor = colorScheme.onSurfaceVariant
                        )
                    ) {
                        Text("Add task", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
