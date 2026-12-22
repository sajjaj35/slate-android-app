package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ai.SlateAiService
import com.example.auth.signOut
import com.example.data.SlateRepository
import com.example.viewmodel.SlateViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

private const val ROUTE_WORKBENCH = "workbench"
private const val ROUTE_TOOLS = "tools"
private const val ROUTE_VAULT = "vault"

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TOP_DESTINATIONS = listOf(
    NavDestination(
        route = ROUTE_WORKBENCH,
        labelRes = R.string.nav_workbench,
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
    ),
    NavDestination(
        route = ROUTE_TOOLS,
        labelRes = R.string.nav_tools,
        selectedIcon = Icons.Rounded.Handyman,
        unselectedIcon = Icons.Outlined.Handyman,
    ),
    NavDestination(
        route = ROUTE_VAULT,
        labelRes = R.string.nav_vault,
        selectedIcon = Icons.Rounded.Bookmark,
        unselectedIcon = Icons.Outlined.BookmarkBorder,
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlateAppShell(
    currentUserId: String,
    onSignedOut: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: SlateViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                SlateViewModel(
                    userId = currentUserId,
                    repository = SlateRepository(context.applicationContext),
                    aiService = SlateAiService(),
                )
            }
        }
    )

    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val notesState by viewModel.notesState.collectAsStateWithLifecycle()
    val selectedMode by viewModel.selectedMode.collectAsStateWithLifecycle()
    val generationState by viewModel.generationState.collectAsStateWithLifecycle()
    val attachedImageUri by viewModel.attachedImageUri.collectAsStateWithLifecycle()
    val pendingUserPrompt by viewModel.pendingUserPrompt.collectAsStateWithLifecycle()

    val selectedTool by viewModel.selectedTool.collectAsStateWithLifecycle()
    val toolInput by viewModel.toolInput.collectAsStateWithLifecycle()
    val rewriteTone by viewModel.rewriteTone.collectAsStateWithLifecycle()
    val rewriteFormat by viewModel.rewriteFormat.collectAsStateWithLifecycle()
    val toolRunState by viewModel.toolRunState.collectAsStateWithLifecycle()

    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_WORKBENCH

    val user = remember(currentUserId) { Firebase.auth.currentUser }
    val userInitial = remember(user) {
        (user?.displayName ?: user?.email ?: "S").firstOrNull()?.uppercaseChar()?.toString() ?: "S"
    }
    var accountMenuOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(MaterialTheme.colorScheme.tertiary, CircleShape)
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                            )
                        }
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { accountMenuOpen = true },
                                modifier = Modifier.testTag("account_menu_button"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .background(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = userInitial,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = accountMenuOpen,
                                onDismissRequest = { accountMenuOpen = false },
                            ) {
                                user?.email?.let { email ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = email,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        onClick = {},
                                        enabled = false,
                                    )
                                    HorizontalDivider()
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.sign_out)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Logout,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    onClick = {
                                        accountMenuOpen = false
                                        signOut(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            onSignOutComplete = onSignedOut,
                                        )
                                    },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    windowInsets = WindowInsets.statusBars,
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_${dest.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_${dest.route}"),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_WORKBENCH,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        composable(ROUTE_WORKBENCH) {
                            WorkbenchScreen(
                                sessionsState = sessionsState,
                                activeSessionId = activeSessionId,
                                messagesState = messagesState,
                                selectedMode = selectedMode,
                                generationState = generationState,
                                attachedImageUri = attachedImageUri,
                                pendingUserPrompt = pendingUserPrompt,
                                onSelectMode = viewModel::selectMode,
                                onNewChat = viewModel::startNewChat,
                                onOpenSession = viewModel::openSession,
                                onDeleteSession = viewModel::deleteSession,
                                onAttachImage = viewModel::attachImage,
                                onSendMessage = { text -> viewModel.sendChatMessage(text, context) },
                                onStopGeneration = viewModel::stopGeneration,
                                onDismissError = viewModel::dismissChatError,
                                onSaveToVault = { title, content, source ->
                                    viewModel.saveToVault(title, content, source)
                                },
                                onNotify = viewModel::showMessage,
                            )
                        }
                        composable(ROUTE_TOOLS) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                ToolsScreen(
                                    selectedTool = selectedTool,
                                    input = toolInput,
                                    rewriteTone = rewriteTone,
                                    rewriteFormat = rewriteFormat,
                                    runState = toolRunState,
                                    onSelectTool = viewModel::selectTool,
                                    onInputChange = viewModel::updateToolInput,
                                    onSelectTone = viewModel::selectRewriteTone,
                                    onSelectFormat = viewModel::selectRewriteFormat,
                                    onRunTool = viewModel::runActiveTool,
                                    onSaveToVault = { title, content, source ->
                                        viewModel.saveToVault(title, content, source)
                                    },
                                    onNotify = viewModel::showMessage,
                                )
                            }
                        }
                        composable(ROUTE_VAULT) {
                            VaultScreen(
                                notesState = notesState,
                                onCreateNote = { title, content, tags ->
                                    viewModel.saveToVault(
                                        title = title,
                                        content = content,
                                        source = com.example.data.NoteSource.MANUAL,
                                        tags = tags,
                                    )
                                },
                                onUpdateNote = viewModel::updateNote,
                                onTogglePinned = viewModel::togglePinned,
                                onDeleteNote = viewModel::deleteNote,
                                onNotify = viewModel::showMessage,
                            )
                        }
                    }
                }
            }
        }
    }
}
