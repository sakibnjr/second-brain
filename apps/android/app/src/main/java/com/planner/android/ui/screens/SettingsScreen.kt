package com.planner.android.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.planner.android.data.dao.MutationQueueDao
import com.planner.android.notifications.ReminderScheduler
import com.planner.android.sync.LocalAuthServer
import com.planner.android.sync.SupabaseClient
import com.planner.android.sync.SyncWorker
import com.planner.android.ui.utils.DateUtils
import com.planner.android.ui.theme.AppThemeMode
import com.planner.android.ui.theme.LocalSecondBrainColors
import com.planner.android.ui.theme.editorialOutlineFieldColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    supabaseClient: SupabaseClient,
    mutationQueueDao: MutationQueueDao,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onOpenFocus: () -> Unit = {},
    listState: LazyListState = rememberLazyListState()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val userProfile by supabaseClient.userProfile.collectAsState()
    val syncStatus by supabaseClient.syncStatus.collectAsState()
    val pendingSyncCount by mutationQueueDao.getPendingCountFlow().collectAsState(initial = 0)

    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showEmailForm by rememberSaveable { mutableStateOf(false) }
    var isSignUpMode by rememberSaveable { mutableStateOf(false) }
    var emailInput by rememberSaveable { mutableStateOf("") }
    // Do not persist passwords in Android saved instance state.
    var passwordInput by remember { mutableStateOf("") }
    var isAuthLoading by remember { mutableStateOf(false) }
    var authFeedback by rememberSaveable { mutableStateOf<String?>(null) }
    var isAuthError by rememberSaveable { mutableStateOf(false) }
    var notificationsAllowed by remember {
        mutableStateOf(ReminderScheduler.hasNotificationPermission(context))
    }
    var exactAlarmsAllowed by remember {
        mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context))
    }
    var notificationPermissionRequested by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        notificationsAllowed = ReminderScheduler.hasNotificationPermission(context)
    }

    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsAllowed = ReminderScheduler.hasNotificationPermission(context)
                exactAlarmsAllowed = ReminderScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
        }
    }

    val isSyncing = syncStatus.state == "syncing"
    val pendingSyncLabel = if (pendingSyncCount == 1) "1 change" else "$pendingSyncCount changes"
    val pendingActionSummary = if (pendingSyncCount == 0) {
        "No pending changes"
    } else {
        "$pendingSyncLabel pending"
    }
    val localSyncSummary = if (pendingSyncCount == 0) {
        "No local changes waiting"
    } else {
        "$pendingSyncLabel saved locally"
    }
    val lastSyncLabel = syncStatus.lastSyncTime?.let { DateUtils.formatIsoTimestamp(it) }
    val syncStatusColor = when {
        isSyncing -> LocalSecondBrainColors.current.warning
        !userProfile.isLoggedIn -> MaterialTheme.colorScheme.onSurfaceVariant
        syncStatus.state == "offline" -> MaterialTheme.colorScheme.onSurfaceVariant
        syncStatus.state == "error" -> MaterialTheme.colorScheme.error
        pendingSyncCount > 0 -> LocalSecondBrainColors.current.warning
        syncStatus.state == "synced" -> LocalSecondBrainColors.current.success
        else -> MaterialTheme.colorScheme.primary
    }
    val syncDescription = when {
        isSyncing -> syncStatus.message
        !userProfile.isLoggedIn -> "Changes are saved locally on your phone"
        syncStatus.state == "offline" || syncStatus.state == "error" -> syncStatus.message
        pendingSyncCount > 0 -> "$pendingSyncLabel waiting to sync"
        syncStatus.state == "synced" -> syncStatus.message
        lastSyncLabel != null -> "Cloud connected · Last sync $lastSyncLabel"
        else -> syncStatus.message
    }
    val syncActionDescription = when {
        isSyncing -> syncStatus.message
        !userProfile.isLoggedIn -> "Sign in to sync · $localSyncSummary"
        syncStatus.state == "offline" || syncStatus.state == "error" ->
            "$pendingActionSummary · Tap to retry"
        pendingSyncCount > 0 -> "$pendingActionSummary · Tap to sync now"
        lastSyncLabel != null -> "No pending changes · Last sync $lastSyncLabel"
        else -> "No pending changes · Tap to sync now"
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 84.dp)
    ) {
        item {
            SettingsSection(title = "Appearance") {
                SettingsRow(
                    icon = Icons.Default.DarkMode,
                    title = "App theme",
                    subtitle = themeMode.description(),
                    onClick = { showThemeDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Timer,
                    title = "Focus timers & widget",
                    subtitle = "Custom Pomodoro durations and home-screen controls",
                    onClick = onOpenFocus
                )
            }
        }

        item {
            SettingsSection(title = "Account") {
                if (userProfile.isLoggedIn) {
                    SettingsRow(
                        icon = Icons.Default.AccountCircle,
                        title = userProfile.name ?: "Connected account",
                        subtitle = userProfile.email ?: "Active account",
                        trailing = {
                            Text(
                                text = "CONNECTED",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = LocalSecondBrainColors.current.success
                            )
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Logout,
                        title = "Sign out",
                        subtitle = "Return to local-only mode",
                        iconTint = MaterialTheme.colorScheme.error,
                        titleColor = MaterialTheme.colorScheme.error,
                        onClick = {
                            scope.launch {
                                supabaseClient.signOut()
                                authFeedback = "Signed out. Vault is currently in local mode."
                                isAuthError = false
                            }
                        }
                    )
                } else {
                    SettingsRow(
                        icon = Icons.Default.AccountCircle,
                        title = "Local Vault",
                        subtitle = "Your data is stored on this phone"
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Login,
                        title = "Sign in with Google",
                        subtitle = "Sync across desktop and phone",
                        onClick = {
                            LocalAuthServer.start(context)
                            val url = supabaseClient.getGoogleOAuthUrl()
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                            )
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Email,
                        title = "Email & password",
                        subtitle = if (showEmailForm) "Hide sign-in form" else "Sign in or create an account",
                        onClick = { showEmailForm = !showEmailForm },
                        trailing = {
                            Icon(
                                if (showEmailForm) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )

                    if (showEmailForm) {
                        SettingsDivider()
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !isSignUpMode,
                                    onClick = { isSignUpMode = false },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("Sign In") }
                                )
                                FilterChip(
                                    selected = isSignUpMode,
                                    onClick = { isSignUpMode = true },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("Create Account") }
                                )
                            }
                            OutlinedTextField(
                                value = emailInput,
                                onValueChange = { emailInput = it },
                                label = { Text("Email address") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = editorialOutlineFieldColors()
                            )
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                label = { Text("Password") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = editorialOutlineFieldColors()
                            )
                            Button(
                                onClick = {
                                    if (emailInput.isBlank() || passwordInput.isBlank()) return@Button
                                    isAuthLoading = true
                                    authFeedback = null
                                    scope.launch {
                                        val result = if (isSignUpMode) {
                                            supabaseClient.signUpWithEmail(emailInput, passwordInput)
                                        } else {
                                            supabaseClient.signInWithEmail(emailInput, passwordInput)
                                        }
                                        isAuthLoading = false
                                        result.onSuccess {
                                            authFeedback = "Signed in and synced with Supabase!"
                                            isAuthError = false
                                            passwordInput = ""
                                            SyncWorker.enqueueImmediateSync(context)
                                        }.onFailure { error ->
                                            authFeedback = error.message ?: "Authentication failed"
                                            isAuthError = true
                                        }
                                    }
                                },
                                enabled = !isAuthLoading && emailInput.isNotBlank() && passwordInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(
                                    if (isAuthLoading) "Connecting..."
                                    else if (isSignUpMode) "Register & Sync"
                                    else "Sign In & Sync"
                                )
                            }
                        }
                    }
                }

                if (authFeedback != null) {
                    SettingsDivider()
                    Text(
                        text = authFeedback ?: "",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isAuthError) MaterialTheme.colorScheme.error else LocalSecondBrainColors.current.success
                    )
                }
            }
        }

        item {
            SettingsSection(title = "Sync & Storage") {
                SettingsRow(
                    icon = Icons.Default.CloudSync,
                    title = "Cloud synchronization",
                    subtitle = syncDescription,
                    iconTint = syncStatusColor,
                    trailing = {
                        Icon(
                            when {
                                isSyncing -> Icons.Default.Sync
                                !userProfile.isLoggedIn -> Icons.Default.CloudQueue
                                syncStatus.state == "offline" -> Icons.Default.CloudQueue
                                syncStatus.state == "error" -> Icons.Default.WarningAmber
                                pendingSyncCount > 0 -> Icons.Default.Sync
                                syncStatus.state == "synced" -> Icons.Default.CheckCircle
                                else -> Icons.Default.CloudSync
                            },
                            contentDescription = null,
                            tint = syncStatusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Sync,
                    title = when {
                        isSyncing -> "Syncing..."
                        !userProfile.isLoggedIn -> "Sign in to sync"
                        else -> "Sync now"
                    },
                    subtitle = syncActionDescription,
                    enabled = !isSyncing,
                    onClick = {
                        if (!isSyncing) {
                            if (userProfile.isLoggedIn) {
                                scope.launch { supabaseClient.syncNow() }
                            } else {
                                showEmailForm = true
                                authFeedback = "Sign in or create an account to sync your local changes."
                                isAuthError = false
                            }
                        }
                    },
                    trailing = if (isSyncing) {
                        {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        }

        item {
            SettingsSection(title = "Notifications") {
                SettingsRow(
                    icon = Icons.Default.NotificationsActive,
                    title = "Task reminders",
                    subtitle = if (notificationsAllowed) "Notifications allowed" else "Notifications not allowed",
                    iconTint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !notificationsAllowed && !notificationPermissionRequested
                        ) {
                            notificationPermissionRequested = true
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            ReminderScheduler.openNotificationSettings(context)
                        }
                    },
                    trailing = {
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Alarm,
                    title = "Exact alarms",
                    subtitle = if (exactAlarmsAllowed) "Exact alerts allowed" else "Exact alerts not allowed",
                    iconTint = MaterialTheme.colorScheme.primary,
                    onClick = { ReminderScheduler.openExactAlarmSettings(context) },
                    trailing = {
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Notifications,
                    title = "Send test notification",
                    subtitle = "Check that reminders are working",
                    onClick = {
                        notificationsAllowed = ReminderScheduler.hasNotificationPermission(context)
                        exactAlarmsAllowed = ReminderScheduler.canScheduleExactAlarms(context)
                        if (!notificationsAllowed) {
                            ReminderScheduler.openNotificationSettings(context)
                        } else {
                            ReminderScheduler.showNotification(
                                context = context,
                                title = "Second Brain Reminder",
                                body = "Native task reminders and alarms are active!"
                            )
                        }
                    }
                )
            }
        }

        item {
            SettingsSection(title = "About") {
                SettingsRow(
                    icon = Icons.Default.Info,
                    title = "Second Brain",
                    subtitle = "Offline-first tasks, notes and learning"
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.NewReleases,
                    title = "Version",
                    trailing = {
                        Text(
                            text = "1.2.0",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        }

        item {
            Text(
                text = "Second Brain · Never lose a thought.",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("App theme") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppThemeMode.values().forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {
                                    contentDescription = mode.label()
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .selectable(
                                    selected = themeMode == mode,
                                    onClick = {
                                        onThemeModeChange(mode)
                                        showThemeDialog = false
                                    },
                                    role = Role.RadioButton
                                )
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = themeMode == mode,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = mode.label(),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (themeMode == mode) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    text = mode.description(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title.uppercase(),
            modifier = Modifier.padding(horizontal = 4.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null
) {
    val actionModifier = onClick?.let { action ->
        Modifier.clickable(enabled = enabled) { action() }
    } ?: Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(actionModifier)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = iconTint.copy(alpha = if (enabled) 0.12f else 0.06f),
            shape = CircleShape,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint.copy(alpha = if (enabled) 1f else 0.45f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) titleColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null || onClick != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Box(contentAlignment = Alignment.CenterEnd) {
                if (trailing != null) {
                    trailing()
                } else {
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 70.dp, end = 18.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

private fun AppThemeMode.label(): String = when (this) {
    AppThemeMode.SYSTEM -> "System"
    AppThemeMode.LIGHT -> "Light"
    AppThemeMode.DARK -> "Dark"
}

private fun AppThemeMode.description(): String = when (this) {
    AppThemeMode.SYSTEM -> "Following your phone's theme"
    AppThemeMode.LIGHT -> "Always using light theme"
    AppThemeMode.DARK -> "Always using dark theme"
}
