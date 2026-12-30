package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.example.R
import com.example.data.DocumentAiService
import com.example.data.ScanRepository
import com.example.security.signOutUser
import com.example.ui.components.SmartScanBrandMark
import com.example.viewmodel.HistoryUiState
import com.example.viewmodel.ScanViewModel
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScaffold(
    user: FirebaseUser,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: ScanViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ScanViewModel(
                    repository = ScanRepository(db),
                    aiService = DocumentAiService(),
                    currentUserId = user.uid
                )
            }
        }
    )

    val scannerConfig by viewModel.scannerConfig.collectAsStateWithLifecycle()
    val analyzeState by viewModel.analyzeState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val activeDocument by viewModel.activeDocument.collectAsStateWithLifecycle()
    val isBusyExporting by viewModel.isBusyExporting.collectAsStateWithLifecycle()
    val isSavingEdit by viewModel.isSavingEdit.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAccountSheet by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val totalScans = (historyState as? HistoryUiState.Success)?.items?.size ?: 0

    // If a scanned document is open, render the full Detail & Export hub (with BackHandler)
    val openDoc = activeDocument
    if (openDoc != null) {
        Box(modifier = Modifier.fillMaxSize()) {
            ResultDetailScreen(
                document = openDoc,
                isBusyExporting = isBusyExporting,
                isSavingEdit = isSavingEdit,
                onBack = { viewModel.closeDocument() },
                onExport = { format, saveToDownloads ->
                    viewModel.exportDocument(context, openDoc, format, saveToDownloads)
                },
                onSaveEdit = { title, type, summary, fullText, fields ->
                    viewModel.updateActiveDocument(title, type, summary, fullText, fields)
                },
                onDelete = { viewModel.deleteDocument(openDoc) },
                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
            )
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = { SmartScanBrandMark() },
                    actions = {
                        IconButton(
                            onClick = { showAccountSheet = true },
                            modifier = Modifier.testTag("account_menu_button")
                        ) {
                            if (user.photoUrl != null) {
                                AsyncImage(
                                    model = user.photoUrl,
                                    contentDescription = "Cuenta de ${user.displayName ?: user.email}",
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = (user.displayName ?: user.email ?: "U").take(1).uppercase(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            modifier = Modifier.testTag("nav_scan_tab"),
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 0) Icons.Rounded.DocumentScanner else Icons.Outlined.DocumentScanner,
                                    contentDescription = "Escanear"
                                )
                            },
                            label = { Text("Escanear") }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            modifier = Modifier.testTag("nav_history_tab"),
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 1) Icons.Rounded.History else Icons.Outlined.History,
                                    contentDescription = "Historial"
                                )
                            },
                            label = { Text("Historial") }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationRailItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 0) Icons.Rounded.DocumentScanner else Icons.Outlined.DocumentScanner,
                                    contentDescription = "Escanear"
                                )
                            },
                            label = { Text("Escanear") }
                        )
                        NavigationRailItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 1) Icons.Rounded.History else Icons.Outlined.History,
                                    contentDescription = "Historial"
                                )
                            },
                            label = { Text("Historial") }
                        )
                    }
                }

                AnimatedContent(
                    targetState = selectedTab,
                    label = "mainTabContent",
                    modifier = Modifier.weight(1f)
                ) { tab ->
                    when (tab) {
                        0 -> ScannerScreen(
                            config = scannerConfig,
                            analyzeState = analyzeState,
                            onSelectDocumentType = viewModel::selectDocumentType,
                            onSelectScriptMode = viewModel::selectScriptMode,
                            onSelectExtractionMode = viewModel::selectExtractionMode,
                            onUpdateCustomFields = viewModel::updateCustomFieldsText,
                            onToggleSuggestedField = viewModel::toggleSuggestedField,
                            onAddImageUri = { uri, src -> viewModel.addImageFromUri(context, uri, src) },
                            onAddPdfUri = { uri -> viewModel.addPdfFromUri(context, uri) },
                            onRemovePage = viewModel::removePage,
                            onClearPages = viewModel::clearPages,
                            onAnalyze = viewModel::analyzeAndSaveCurrentDocument,
                            onDismissError = viewModel::dismissError,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        )
                        else -> HistoryScreen(
                            historyState = historyState,
                            onOpenDocument = viewModel::openDocument,
                            onDeleteDocument = viewModel::deleteDocument,
                            onStartNewScan = { selectedTab = 0 }
                        )
                    }
                }
            }
        }
    }

    if (showAccountSheet) {
        AccountSheet(
            user = user,
            totalScans = totalScans,
            onDismiss = { showAccountSheet = false },
            onSignOut = {
                signOutUser(
                    credentialManager = credentialManager,
                    scope = scope,
                    onSignOutComplete = onSignedOut
                )
            }
        )
    }
}
