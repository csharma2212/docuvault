package com.docuvault.app.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.docuvault.app.domain.model.DashboardUiState
import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.DuplicateEntry
import com.docuvault.app.domain.search.DocumentFileTypeFilter
import com.docuvault.app.domain.search.DocumentSearchEngine
import com.docuvault.app.domain.search.DocumentSortOption
import com.docuvault.app.ui.components.BatchProcessingBanner
import com.docuvault.app.ui.components.DocumentCard
import com.docuvault.app.ui.components.DuplicateCard
import com.docuvault.app.ui.components.MetricRow
import com.docuvault.app.ui.theme.DocuVaultColors
import com.docuvault.app.ui.theme.DocuVaultTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: DocuVaultViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isPickerMode = intent?.action == Intent.ACTION_GET_CONTENT

        setContent {
            DocuVaultTheme {
                DocuVaultApp(
                    viewModel = viewModel,
                    initialTab = if (isPickerMode) 3 else 0,
                    isPickerMode = isPickerMode,
                    onOpenAllFilesSettings = { openAllFilesAccessSettings() },
                    onOpenAiStudioKeyPage = { openAiStudioKeyPage() },
                    onOpenDocument = { doc, filePathOverride -> openFileInSupportedApp(doc, filePathOverride) },
                    onConfirmPickerSelection = { selectedDocs ->
                        if (selectedDocs.isEmpty()) {
                            viewModel.showToast("Select at least one document.")
                        } else if (isPickerMode) {
                            returnSelectedDocumentsToCaller(selectedDocs)
                        } else {
                            attachFilesViaAppChooser(selectedDocs)
                        }
                    }
                )
            }
        }
    }

    private fun collectDocumentFiles(selectedDocs: List<DocumentEntity>): List<File> {
        val files = mutableListOf<File>()
        for (doc in selectedDocs) {
            val front = File(doc.currentPath)
            if (front.exists()) files.add(front)
            val backPath = doc.backPath
            if (!backPath.isNullOrBlank()) {
                val back = File(backPath)
                if (back.exists()) files.add(back)
            }
        }
        return files
    }

    private fun returnSelectedDocumentsToCaller(selectedDocs: List<DocumentEntity>) {
        val uris = collectDocumentFiles(selectedDocs).map { file ->
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        }
        if (uris.isEmpty()) {
            viewModel.showToast("Selected file(s) not found on storage.")
            return
        }
        val result = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.size == 1) {
                data = uris.first()
            } else {
                val clip = ClipData.newUri(contentResolver, "DocuVault", uris.first())
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                clipData = clip
            }
        }
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun attachFilesViaAppChooser(selectedDocs: List<DocumentEntity>) {
        val files = collectDocumentFiles(selectedDocs)
        val uris = ArrayList<Uri>(files.size)
        for (file in files) {
            uris.add(FileProvider.getUriForFile(this, "${packageName}.fileprovider", file))
        }
        if (uris.isEmpty()) {
            viewModel.showToast("Selected file(s) not found on storage.")
            return
        }

        val shareIntent = if (uris.size == 1) {
            val file = files.first()
            val ext = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        try {
            startActivity(Intent.createChooser(shareIntent, "Attach ${uris.size} file(s) to app"))
        } catch (_: ActivityNotFoundException) {
            viewModel.showToast("No app available to attach selected files.")
        }
    }

    private fun openFileInSupportedApp(doc: DocumentEntity, filePathOverride: String? = null) {
        val targetPath = filePathOverride ?: doc.currentPath
        val file = File(targetPath)
        if (!file.exists()) {
            viewModel.showToast("File not found on storage.")
            return
        }
        val contentUri = FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            file
        )
        val ext = file.extension.lowercase()
        val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "pdf" -> "application/pdf"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "txt", "csv" -> "text/plain"
                "json" -> "application/json"
                else -> "*/*"
            }
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(viewIntent, "Open ${doc.currentName}"))
        } catch (_: ActivityNotFoundException) {
            viewModel.showToast("No installed app supports .$ext files.")
        }
    }

    private fun openAiStudioKeyPage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
        startActivity(intent)
    }

    private fun openAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocuVaultApp(
    viewModel: DocuVaultViewModel,
    initialTab: Int = 0,
    isPickerMode: Boolean = false,
    onOpenAllFilesSettings: () -> Unit,
    onOpenAiStudioKeyPage: () -> Unit,
    onOpenDocument: (DocumentEntity, String?) -> Unit,
    onConfirmPickerSelection: (List<DocumentEntity>) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val hasStoragePermission by viewModel.hasStoragePermission.collectAsState()
    val hasApiKey by viewModel.hasApiKey.collectAsState()
    val crawlerLogs by viewModel.crawlerLogs.collectAsState()
    val crawledFilesCount by viewModel.crawledFilesCount.collectAsState()
    val duplicates by viewModel.duplicates.collectAsState()
    val processingChoiceRequired by viewModel.processingChoiceRequired.collectAsState()
    val selectedPickerIds by viewModel.selectedPickerIds.collectAsState()
    val toastMsg by viewModel.toastMessage.collectAsState()

    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var promptedOnce by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showResetWarningDialog by remember { mutableStateOf(false) }
    var apiProcessingRequested by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = androidx.compose.ui.platform.LocalContext.current

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val requestPermissions: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            onOpenAllFilesSettings()
        } else {
            legacyPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    // Re-check storage permissions whenever the user returns to the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Prompt for required permissions automatically on first launch if not granted
    LaunchedEffect(hasStoragePermission) {
        if (!hasStoragePermission && !promptedOnce) {
            promptedOnce = true
            requestPermissions()
        } else if (hasStoragePermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    val docs = when (val s = uiState) {
        is DashboardUiState.Idle -> s.documents
        is DashboardUiState.ProcessingBatch -> s.documents
        is DashboardUiState.Error -> emptyList()
    }
    val renamedCount = docs.count { it.isRenamed }
    val selectedCount = selectedPickerIds.size
    val isProcessing = uiState is DashboardUiState.ProcessingBatch

    val tabTitles = listOf("DocuVault", "Crawler Feed", "Duplicates", "Document Picker")

    Scaffold(
        containerColor = DocuVaultColors.BgApp,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DocuVaultColors.Surface1),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = tabTitles[selectedTab],
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = DocuVaultColors.TextMain
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(DocuVaultColors.AccentGreen.copy(alpha = 0.15f))
                                .border(1.dp, DocuVaultColors.AccentGreen.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Local + API",
                                fontSize = 10.sp,
                                color = DocuVaultColors.AccentGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = if (hasStoragePermission) DocuVaultColors.TextMain else DocuVaultColors.AccentAmber
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = DocuVaultColors.Surface1) {
                val items = listOf(
                    "Organized ($renamedCount)" to Icons.Default.Folder,
                    "Crawler ($crawledFilesCount)" to Icons.Default.Bolt,
                    "Duplicates (${duplicates.size})" to Icons.Default.ContentCopy,
                    "Picker ($selectedCount)" to Icons.Default.AttachFile
                )
                items.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        enabled = !isProcessing,
                        onClick = { selectedTab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = {
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (!hasStoragePermission) {
                Spacer(modifier = Modifier.height(12.dp))
                PermissionRequiredBanner(onGrantClick = requestPermissions)
            }

            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> OrganizedTab(
                        uiState = uiState,
                        crawledFilesCount = crawledFilesCount,
                        hasPermission = hasStoragePermission,
                        onOpenFile = onOpenDocument,
                        onUndo = { viewModel.undoRename(it) },
                        onChooseProcessing = { viewModel.requestProcessingChoice() }
                    )
                    1 -> CrawlerTab(
                        logs = crawlerLogs,
                        crawledCount = crawledFilesCount,
                        onTriggerBackgroundScan = { viewModel.enqueueBackgroundDeltaWorker() }
                    )
                    2 -> DuplicatesTab(
                        duplicates = duplicates,
                        onDelete = { viewModel.deleteDuplicate(it) }
                    )
                    3 -> PickerTab(
                        documents = docs,
                        selectedIds = selectedPickerIds,
                        isPickerMode = isPickerMode,
                        onToggleSelect = { viewModel.togglePickerSelection(it) },
                        onConfirmSelection = {
                            val chosen = docs.filter { it.id in selectedPickerIds }
                            onConfirmPickerSelection(chosen)
                        }
                    )
                }
            }
        }
    }

    if (showSettingsDialog) {
        SettingsDialog(
            hasApiKey = hasApiKey,
            hasStoragePermission = hasStoragePermission,
            isProcessing = isProcessing,
            apiProcessingRequested = apiProcessingRequested,
            onDismiss = {
                showSettingsDialog = false
                apiProcessingRequested = false
            },
            onGetFreeKeyClick = onOpenAiStudioKeyPage,
            onSaveApiKey = {
                if (viewModel.saveApiKey(it)) {
                    showSettingsDialog = false
                    if (apiProcessingRequested) {
                        apiProcessingRequested = false
                        viewModel.startProcessing(useApiProcessing = true)
                    }
                }
            },
            onClearApiKey = { viewModel.clearApiKey() },
            onRequestStoragePermission = {
                showSettingsDialog = false
                requestPermissions()
            },
            onRequestClearAppData = {
                showSettingsDialog = false
                showResetWarningDialog = true
            }
        )
    }

    if (processingChoiceRequired) {
        val pendingCount = when (val state = uiState) {
            is DashboardUiState.Idle -> state.pendingDocuments.size
            is DashboardUiState.ProcessingBatch -> state.pendingDocuments.size
            is DashboardUiState.Error -> 0
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissProcessingChoice() },
            containerColor = DocuVaultColors.Surface1,
            title = { Text("Documents Collected", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "$pendingCount document(s) are ready. Choose how DocuVault should process and rename them.",
                    color = DocuVaultColors.TextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissProcessingChoice()
                        viewModel.startProcessing(useApiProcessing = false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DocuVaultColors.Primary)
                ) {
                    Text("Process Locally", color = Color(0xFF030712))
                }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        viewModel.dismissProcessingChoice()
                        if (hasApiKey) {
                            viewModel.startProcessing(useApiProcessing = true)
                        } else {
                            apiProcessingRequested = true
                            showSettingsDialog = true
                        }
                    }) {
                        Text("Use API", color = DocuVaultColors.Primary)
                    }
                    TextButton(onClick = { viewModel.dismissProcessingChoice() }) {
                        Text("Later", color = DocuVaultColors.TextMuted)
                    }
                }
            }
        )
    }

    if (showResetWarningDialog) {
        AlertDialog(
            onDismissRequest = { showResetWarningDialog = false },
            containerColor = DocuVaultColors.Surface1,
            title = { Text("Clear App Stored Data?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Warning: This will delete DocuVault's stored scan history, processed map, invalid-file list, and cache, then re-run crawling and organizing.",
                    color = DocuVaultColors.TextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetWarningDialog = false
                    viewModel.clearAppStoredDataAndRescan()
                }) {
                    Text("Delete & Re-run", color = DocuVaultColors.AccentRose, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetWarningDialog = false }) {
                    Text("Cancel", color = DocuVaultColors.TextMuted)
                }
            }
        )
    }
}

@Composable
private fun SettingsDialog(
    hasApiKey: Boolean,
    hasStoragePermission: Boolean,
    isProcessing: Boolean,
    apiProcessingRequested: Boolean,
    onDismiss: () -> Unit,
    onGetFreeKeyClick: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestClearAppData: () -> Unit
) {
    var apiKeyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DocuVaultColors.Surface1,
        title = {
            Text("Settings", color = Color.White, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (hasApiKey) {
                        "Google AI Studio API Key (Configured)"
                    } else if (apiProcessingRequested) {
                        "Enter a Google AI Studio API key to start API-assisted processing"
                    } else {
                        "Google AI Studio API Key (Used when you choose API-assisted processing)"
                    },
                    color = if (hasApiKey) DocuVaultColors.AccentGreen else DocuVaultColors.Primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    placeholder = { Text("Paste AIza... API key", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle key visibility",
                                tint = DocuVaultColors.TextMuted
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onGetFreeKeyClick,
                        border = BorderStroke(1.dp, DocuVaultColors.Primary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Get Free Key", color = DocuVaultColors.Primary, fontSize = 11.sp)
                    }
                    Button(
                        onClick = { onSaveApiKey(apiKeyInput) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DocuVaultColors.Primary,
                            contentColor = Color(0xFF030712)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (apiProcessingRequested) "Save & Start" else "Save Key",
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
                if (hasApiKey) {
                    TextButton(onClick = onClearApiKey) {
                        Text("Remove Saved API Key", color = DocuVaultColors.AccentAmber, fontSize = 11.sp)
                    }
                }

                OutlinedButton(
                    onClick = onRequestStoragePermission,
                    border = BorderStroke(1.dp, if (hasStoragePermission) DocuVaultColors.AccentGreen else DocuVaultColors.AccentAmber),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (hasStoragePermission) "Storage Access Granted" else "Grant Storage Access",
                        color = if (hasStoragePermission) DocuVaultColors.AccentGreen else DocuVaultColors.AccentAmber,
                        fontSize = 12.sp
                    )
                }

                OutlinedButton(
                    onClick = onRequestClearAppData,
                    enabled = !isProcessing,
                    border = BorderStroke(1.dp, DocuVaultColors.AccentRose),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "Delete App Stored Data",
                        tint = DocuVaultColors.AccentRose
                    )
                    Text(
                        text = "  Clear App Stored Data",
                        color = DocuVaultColors.AccentRose,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = DocuVaultColors.TextMuted)
            }
        }
    )
}

@Composable
private fun PermissionRequiredBanner(onGrantClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DocuVaultColors.AccentAmber.copy(alpha = 0.12f))
            .border(1.dp, DocuVaultColors.AccentAmber.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Storage Permission Required",
                color = DocuVaultColors.AccentAmber,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Grant All Files Access so DocuVault can collect documents, detect duplicates, and process files when you choose.",
                color = DocuVaultColors.TextMain,
                fontSize = 11.sp
            )
            Button(
                onClick = onGrantClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DocuVaultColors.AccentAmber,
                    contentColor = Color(0xFF030712)
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Grant Storage Permission", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }

}

@Composable
private fun OrganizedTab(
    uiState: DashboardUiState,
    crawledFilesCount: Int,
    hasPermission: Boolean,
    onOpenFile: (DocumentEntity, String?) -> Unit,
    onUndo: (String) -> Unit,
    onChooseProcessing: () -> Unit
) {
    val docs = when (uiState) {
        is DashboardUiState.Idle -> uiState.documents
        is DashboardUiState.ProcessingBatch -> uiState.documents
        is DashboardUiState.Error -> emptyList()
    }
    val pendingDocs = when (uiState) {
        is DashboardUiState.Idle -> uiState.pendingDocuments
        is DashboardUiState.ProcessingBatch -> uiState.pendingDocuments
        is DashboardUiState.Error -> emptyList()
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<DocumentCategory?>(null) }
    var selectedFileType by remember { mutableStateOf(DocumentFileTypeFilter.ALL) }
    var selectedSortOption by remember { mutableStateOf(DocumentSortOption.RELEVANCE) }

    val filteredDocs = remember(docs, searchQuery, selectedCategory, selectedFileType, selectedSortOption) {
        DocumentSearchEngine.filterAndSearch(
            documents = docs,
            query = searchQuery,
            categoryFilter = selectedCategory,
            fileTypeFilter = selectedFileType,
            sortOption = selectedSortOption
        )
    }
    val filteredPending = remember(pendingDocs, searchQuery, selectedCategory, selectedFileType, selectedSortOption) {
        DocumentSearchEngine.filterAndSearch(
            documents = pendingDocs,
            query = searchQuery,
            categoryFilter = selectedCategory,
            fileTypeFilter = selectedFileType,
            sortOption = selectedSortOption
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            when (uiState) {
                is DashboardUiState.Idle -> MetricRow(
                    totalFiles = crawledFilesCount,
                    renamedFiles = docs.count { it.isRenamed },
                    pendingFiles = pendingDocs.size
                )
                is DashboardUiState.ProcessingBatch -> MetricRow(
                    totalFiles = crawledFilesCount,
                    renamedFiles = docs.count { it.isRenamed },
                    pendingFiles = uiState.progress.pendingCount
                )
                is DashboardUiState.Error -> Text(uiState.message, color = DocuVaultColors.AccentRose)
            }
        }

        if (uiState is DashboardUiState.ProcessingBatch) {
            item {
                BatchProcessingBanner(progress = uiState.progress)
            }
        }

        if (uiState is DashboardUiState.Idle && (docs.isNotEmpty() || pendingDocs.isNotEmpty())) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text("Search any terms in filename or summary...", fontSize = 12.sp)
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = DocuVaultColors.Primary
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear search",
                                    tint = DocuVaultColors.TextMuted
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                var typeExpanded by remember { mutableStateOf(false) }
                var categoryExpanded by remember { mutableStateOf(false) }
                var sortExpanded by remember { mutableStateOf(false) }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { typeExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selectedFileType != DocumentFileTypeFilter.ALL) DocuVaultColors.Primary else DocuVaultColors.Border
                            )
                        ) {
                            Text(
                                text = selectedFileType.label,
                                fontSize = 11.sp,
                                color = if (selectedFileType != DocumentFileTypeFilter.ALL) DocuVaultColors.Primary else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Filter by file type",
                                tint = DocuVaultColors.TextMuted
                            )
                        }
                        DropdownMenu(
                            expanded = typeExpanded,
                            onDismissRequest = { typeExpanded = false }
                        ) {
                            DocumentFileTypeFilter.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label, fontSize = 12.sp) },
                                    onClick = {
                                        selectedFileType = option
                                        typeExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { categoryExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selectedCategory != null) DocuVaultColors.AccentGreen else DocuVaultColors.Border
                            )
                        ) {
                            Text(
                                text = selectedCategory?.displayName ?: "Category",
                                fontSize = 11.sp,
                                color = if (selectedCategory != null) DocuVaultColors.AccentGreen else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Filter by category",
                                tint = DocuVaultColors.TextMuted
                            )
                        }
                        DropdownMenu(
                            expanded = categoryExpanded,
                            onDismissRequest = { categoryExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All Categories", fontSize = 12.sp) },
                                onClick = {
                                    selectedCategory = null
                                    categoryExpanded = false
                                }
                            )
                            DocumentCategory.entries.forEach { category ->
                                DropdownMenuItem(
                                    text = { Text(category.displayName, fontSize = 12.sp) },
                                    onClick = {
                                        selectedCategory = category
                                        categoryExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { sortExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selectedSortOption != DocumentSortOption.RELEVANCE) DocuVaultColors.AccentPurple else DocuVaultColors.Border
                            )
                        ) {
                            Text(
                                text = if (selectedSortOption == DocumentSortOption.RELEVANCE) "Sort" else selectedSortOption.label,
                                fontSize = 11.sp,
                                color = if (selectedSortOption != DocumentSortOption.RELEVANCE) DocuVaultColors.AccentPurple else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Sort documents",
                                tint = DocuVaultColors.TextMuted
                            )
                        }
                        DropdownMenu(
                            expanded = sortExpanded,
                            onDismissRequest = { sortExpanded = false }
                        ) {
                            DocumentSortOption.entries.forEach { sortOpt ->
                                DropdownMenuItem(
                                    text = { Text(sortOpt.label, fontSize = 12.sp) },
                                    onClick = {
                                        selectedSortOption = sortOpt
                                        sortExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (docs.isNotEmpty() && filteredDocs.isEmpty() && (selectedCategory != null || selectedFileType != DocumentFileTypeFilter.ALL || searchQuery.isNotBlank())) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DocuVaultColors.Surface1)
                        .border(1.dp, DocuVaultColors.Border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "No processed files match the active filter.",
                        color = DocuVaultColors.TextMuted,
                        fontSize = 12.sp
                    )
                    TextButton(
                        onClick = {
                            searchQuery = ""
                            selectedCategory = null
                            selectedFileType = DocumentFileTypeFilter.ALL
                            selectedSortOption = DocumentSortOption.RELEVANCE
                        }
                    ) {
                        Text("Clear", color = DocuVaultColors.Primary, fontSize = 12.sp)
                    }
                }
            }
        }

        if (docs.isEmpty() && pendingDocs.isEmpty() && uiState !is DashboardUiState.ProcessingBatch) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DocuVaultColors.Surface1)
                        .border(1.dp, DocuVaultColors.Border, RoundedCornerShape(14.dp))
                        .padding(18.dp)
                ) {
                    Text(
                        text = if (hasPermission) {
                            "No documents collected yet. The crawler will collect supported files and ask how you want to process them."
                        } else {
                            "Waiting for storage permission to begin document collection."
                        },
                        color = DocuVaultColors.TextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        if (filteredDocs.isNotEmpty()) {
            item {
                Text(
                    text = "Renamed Files (${filteredDocs.size})",
                    color = DocuVaultColors.AccentGreen,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            items(filteredDocs, key = { it.id }) { doc ->
                DocumentCard(doc = doc, onOpenFile = onOpenFile, onUndo = onUndo)
            }
        }

        if (filteredPending.isNotEmpty()) {
            item {
                Text(
                    text = "Waiting to Process (${filteredPending.size})",
                    color = DocuVaultColors.AccentAmber,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            item {
                OutlinedButton(
                    onClick = onChooseProcessing,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, DocuVaultColors.Primary)
                ) {
                    Text("Choose Processing Method", color = DocuVaultColors.Primary)
                }
            }
            items(filteredPending, key = { "pending_${it.id}" }) { doc ->
                DocumentCard(doc = doc, onOpenFile = onOpenFile, onUndo = onUndo)
            }
        }
    }

}

@Composable
private fun CrawlerTab(
    logs: List<String>,
    crawledCount: Int,
    onTriggerBackgroundScan: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Live Delta Storage Crawler ($crawledCount files found)",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = DocuVaultColors.Primary
        )
        Text(
            text = "Continuously collects supported files and detects exact duplicates. Processing and renaming start only after you choose local or API-assisted processing.",
            fontSize = 12.sp,
            color = DocuVaultColors.TextMuted
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF050811))
                .border(1.dp, DocuVaultColors.Border, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(logs) { line ->
                Text(
                    text = line,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = DocuVaultColors.TextMuted
                )
            }
        }

        Button(
            onClick = onTriggerBackgroundScan,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = DocuVaultColors.Surface2)
        ) {
            Text("▶ Trigger Background WorkManager Scan", color = Color.White)
        }
    }

}

@Composable
private fun DuplicatesTab(
    duplicates: List<DuplicateEntry>,
    onDelete: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DocuVaultColors.AccentAmber.copy(alpha = 0.1f))
                    .border(1.dp, DocuVaultColors.AccentAmber.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Column {
                    Text(
                        text = "${duplicates.size} Exact Duplicates Detected",
                        color = DocuVaultColors.AccentAmber,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Exact SHA-256 matches. Delete Copy removes only the duplicate file from device storage.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 11.sp
                    )
                }
            }
        }
        items(duplicates, key = { it.id }) { dup ->
            DuplicateCard(entry = dup, onDelete = onDelete)
        }
    }

}

@Composable
private fun PickerTab(
    documents: List<DocumentEntity>,
    selectedIds: Set<String>,
    isPickerMode: Boolean,
    onToggleSelect: (String) -> Unit,
    onConfirmSelection: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(documents, query) {
        if (query.isBlank()) documents
        else documents.filter {
            it.currentName.contains(query, ignoreCase = true) ||
                it.subType.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DocuVaultColors.Surface1)
                .border(1.dp, DocuVaultColors.Primary, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Text(
                text = if (isPickerMode) {
                    "ACTION_GET_CONTENT · Tap documents to select (${selectedIds.size} selected)"
                } else {
                    "Document Picker · Tap documents to select (${selectedIds.size} selected)"
                },
                color = DocuVaultColors.Primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search doctor, clinic, ID, category...", fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filtered, key = { it.id }) { doc ->
                val isSelected = doc.id in selectedIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSelected) DocuVaultColors.Primary.copy(alpha = 0.14f)
                            else DocuVaultColors.Surface1
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) DocuVaultColors.Primary else DocuVaultColors.Border,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onToggleSelect(doc.id) }
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = doc.currentName,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${doc.subType} · ${if (isSelected) "Selected" else "Tap to select"}",
                            color = if (isSelected) DocuVaultColors.AccentGreen else DocuVaultColors.Primary,
                            fontSize = 11.sp
                        )
                    }
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selected",
                            tint = DocuVaultColors.AccentGreen
                        )
                    }
                }
            }
        }

        Button(
            onClick = onConfirmSelection,
            enabled = selectedIds.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = DocuVaultColors.Primary,
                contentColor = Color(0xFF030712)
            )
        ) {
            Text(
                text = "Attach Selected (${selectedIds.size})",
                fontWeight = FontWeight.Bold
            )
        }
    }

}
