package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DocumentExporter
import com.example.data.DocumentType
import com.example.data.ExportFormat
import com.example.data.ScannedDocument
import com.example.ui.components.StatusPill
import com.example.ui.components.accentColor
import com.example.ui.components.badgeColor
import com.example.ui.components.icon
import com.example.ui.theme.JetBrainsMono

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultDetailScreen(
    document: ScannedDocument,
    isBusyExporting: Boolean,
    isSavingEdit: Boolean,
    onBack: () -> Unit,
    onExport: (ExportFormat, Boolean) -> Unit,
    onSaveEdit: (String, DocumentType, String, String, Map<String, String>) -> Unit,
    onDelete: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var exportSheetFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(false) }

    var editTitle by remember(document) { mutableStateOf(document.title) }
    var editSummary by remember(document) { mutableStateOf(document.summary) }
    var editFullText by remember(document) { mutableStateOf(document.fullText) }
    val editFields = remember(document) {
        mutableStateListOf<Pair<String, String>>().apply {
            document.extractedFields.forEach { (k, v) -> add(k to v) }
        }
    }

    val tabs = listOf("Campos", "Resumen", "Texto", "JSON")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (isEditing) isEditing = false else onBack()
                        },
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver"
                        )
                    }
                },
                title = {
                    Text(
                        text = if (isEditing) "Editar documento" else document.parsedDocumentType.displayName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                actions = {
                    if (isEditing) {
                        IconButton(
                            enabled = !isSavingEdit,
                            onClick = {
                                val map = LinkedHashMap<String, String>()
                                editFields.forEach { (k, v) ->
                                    if (k.trim().isNotEmpty()) map[k.trim()] = v.trim()
                                }
                                onSaveEdit(
                                    editTitle,
                                    document.parsedDocumentType,
                                    editSummary,
                                    editFullText,
                                    map
                                )
                                isEditing = false
                            },
                            modifier = Modifier.testTag("detail_save_edit_button")
                        ) {
                            if (isSavingEdit) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Guardar cambios",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = { isEditing = true },
                            modifier = Modifier.testTag("detail_edit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Editar datos"
                            )
                        }
                        IconButton(
                            onClick = { showDeleteDialog = true },
                            modifier = Modifier.testTag("detail_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Eliminar documento",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isBusyExporting) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }

                // Header Metadata Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isEditing) {
                            OutlinedTextField(
                                value = editTitle,
                                onValueChange = { editTitle = it.take(120) },
                                label = { Text("Título del documento") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = document.parsedDocumentType.icon(),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = document.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${DocumentExporter.formatDate(document)} • ${document.parsedSourceType.displayName} • ${document.pageCount} pág.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                text = document.parsedScriptMode.displayName,
                                color = MaterialTheme.colorScheme.primary
                            )
                            StatusPill(
                                text = "Confianza: ${document.parsedConfidence.displayName}",
                                color = document.parsedConfidence.badgeColor()
                            )
                            StatusPill(
                                text = "${document.extractedFields.size} campos",
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                // Export Bar (JSON, CSV, PNG, PDF)
                if (!isEditing) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Exportar reporte empresarial",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportFormat.entries.forEach { format ->
                                val accent = format.accentColor()
                                Surface(
                                    onClick = { exportSheetFormat = format },
                                    enabled = !isBusyExporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(68.dp)
                                        .testTag("export_${format.extension}_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    color = accent.copy(alpha = 0.1f),
                                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = format.icon(),
                                            contentDescription = "Exportar en ${format.label}",
                                            tint = accent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = format.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = accent
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Tabbed Content Inspector
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                ) {
                    tabs.forEachIndexed { idx, label ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        )
                    }
                }

                when (selectedTab) {
                    0 -> FieldsTabContent(
                        fields = if (isEditing) editFields else document.extractedFields.entries.map { it.key to it.value },
                        isEditing = isEditing,
                        onUpdatePair = { idx, pair -> editFields[idx] = pair },
                        onAddPair = { editFields.add("" to "") },
                        onRemovePair = { idx -> editFields.removeAt(idx) },
                        onCopy = { label, value ->
                            clipboard.setText(AnnotatedString(value))
                            onShowMessage("\"$label\" copiado al portapapeles.")
                        }
                    )
                    1 -> SummaryTabContent(
                        document = document,
                        isEditing = isEditing,
                        editSummary = editSummary,
                        onEditSummaryChange = { editSummary = it.take(2000) }
                    )
                    2 -> TranscriptTabContent(
                        fullText = if (isEditing) editFullText else document.fullText,
                        isEditing = isEditing,
                        onEditChange = { editFullText = it.take(50000) },
                        onCopyAll = {
                            clipboard.setText(AnnotatedString(document.fullText))
                            onShowMessage("Texto completo copiado.")
                        }
                    )
                    3 -> JsonPreviewTabContent(
                        jsonText = remember(document) { DocumentExporter.buildPrettyJson(document) },
                        onCopyJson = { json ->
                            clipboard.setText(AnnotatedString(json))
                            onShowMessage("JSON copiado al portapapeles.")
                        }
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    // Export Action Bottom Sheet (Share vs Save to Downloads)
    val formatForSheet = exportSheetFormat
    if (formatForSheet != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { exportSheetFormat = null },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(formatForSheet.accentColor().copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = formatForSheet.icon(),
                            contentDescription = null,
                            tint = formatForSheet.accentColor()
                        )
                    }
                    Column {
                        Text(
                            text = "Exportar como ${formatForSheet.label}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = when (formatForSheet) {
                                ExportFormat.JSON -> "Datos estructurados listos para integraciones API o ERP."
                                ExportFormat.CSV -> "Tabla compatible con Excel y Google Sheets (UTF-8)."
                                ExportFormat.PNG -> "Imagen de alta resolución del reporte ejecutivo."
                                ExportFormat.PDF -> "Documento A4 profesional con tabla y transcripción."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        val fmt = formatForSheet
                        exportSheetFormat = null
                        onExport(fmt, false)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("export_action_share"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(imageVector = Icons.Outlined.Share, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Compartir archivo ${formatForSheet.label}")
                }

                OutlinedButton(
                    onClick = {
                        val fmt = formatForSheet
                        exportSheetFormat = null
                        onExport(fmt, true)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("export_action_download"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(imageVector = Icons.Outlined.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Guardar en Descargas")
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Eliminar documento") },
            text = { Text("Se eliminará \"${document.title}\" permanentemente de tu historial en la nube.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    }
                ) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun FieldsTabContent(
    fields: List<Pair<String, String>>,
    isEditing: Boolean,
    onUpdatePair: (Int, Pair<String, String>) -> Unit,
    onAddPair: () -> Unit,
    onRemovePair: (Int) -> Unit,
    onCopy: (String, String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        if (fields.isEmpty() && !isEditing) {
            Text(
                text = "No se extrajeron campos clave-valor específicos. Revisa la pestaña \"Texto\".",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(18.dp)
            )
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                fields.forEachIndexed { idx, (key, value) ->
                    if (isEditing) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = key,
                                    onValueChange = { onUpdatePair(idx, it.take(80) to value) },
                                    label = { Text("Campo") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                IconButton(onClick = { onRemovePair(idx) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Eliminar campo",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = value,
                                onValueChange = { onUpdatePair(idx, key to it.take(2000)) },
                                label = { Text("Valor") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                SelectionContainer {
                                    Text(
                                        text = value.ifBlank { "—" },
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            IconButton(onClick = { onCopy(key, value) }) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Copiar $key",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (idx < fields.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                if (isEditing && fields.size < 100) {
                    TextButton(
                        onClick = onAddPair,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    ) {
                        Icon(imageVector = Icons.Outlined.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Añadir campo")
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryTabContent(
    document: ScannedDocument,
    isEditing: Boolean,
    editSummary: String,
    onEditSummaryChange: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Resumen ejecutivo",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            if (isEditing) {
                OutlinedTextField(
                    value = editSummary,
                    onValueChange = onEditSummaryChange,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            } else {
                SelectionContainer {
                    Text(
                        text = document.summary.ifBlank { "Sin resumen generado." },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (document.requestedFields.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Campos solicitados",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = document.requestedFields,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun TranscriptTabContent(
    fullText: String,
    isEditing: Boolean,
    onEditChange: (String) -> Unit,
    onCopyAll: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Transcripción completa",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (!isEditing) {
                    TextButton(onClick = onCopyAll) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copiar")
                    }
                }
            }
            if (isEditing) {
                OutlinedTextField(
                    value = fullText,
                    onValueChange = onEditChange,
                    minLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            } else {
                SelectionContainer {
                    Text(
                        text = fullText.ifBlank { "Sin texto legible." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun JsonPreviewTabContent(
    jsonText: String,
    onCopyJson: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Vista previa JSON",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF26D0BE)
                )
                TextButton(onClick = { onCopyJson(jsonText) }) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        tint = Color(0xFF93C5FD),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copiar JSON", color = Color(0xFF93C5FD))
                }
            }
            SelectionContainer {
                Text(
                    text = jsonText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        color = Color(0xFFE2E8F0)
                    )
                )
            }
        }
    }
}
