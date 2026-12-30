package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DocumentAiService
import com.example.data.DocumentExporter
import com.example.data.DocumentInputHelper
import com.example.data.DocumentType
import com.example.data.ExportFormat
import com.example.data.ExtractionMode
import com.example.data.LoadedPage
import com.example.data.ScanRepository
import com.example.data.ScannedDocument
import com.example.data.ScriptMode
import com.example.data.SourceType
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "ScanViewModel"
private const val MAX_BATCH_PAGES = 6

sealed interface HistoryUiState {
    data object Loading : HistoryUiState
    data class Success(val items: List<ScannedDocument>) : HistoryUiState
    data class Error(val message: String) : HistoryUiState
}

sealed interface AnalyzeUiState {
    data object Idle : AnalyzeUiState
    data class Processing(val statusMessage: String) : AnalyzeUiState
    data class Error(val message: String) : AnalyzeUiState
}

data class ScannerConfigState(
    val documentType: DocumentType = DocumentType.INVOICE,
    val scriptMode: ScriptMode = ScriptMode.AUTO,
    val extractionMode: ExtractionMode = ExtractionMode.ALL,
    val customFieldsText: String = "",
    val selectedFieldChips: Set<String> = emptySet(),
    val pages: List<LoadedPage> = emptyList()
)

class ScanViewModel(
    private val repository: ScanRepository,
    private val aiService: DocumentAiService,
    private val currentUserId: String
) : ViewModel() {

    val historyState: StateFlow<HistoryUiState> = repository.observeScans(currentUserId)
        .map<List<ScannedDocument>, HistoryUiState> { HistoryUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing scans", rootError)
            emit(HistoryUiState.Error(rootError.message ?: "No se pudo cargar el historial de documentos."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = HistoryUiState.Loading
        )

    private val _scannerConfig = MutableStateFlow(ScannerConfigState())
    val scannerConfig: StateFlow<ScannerConfigState> = _scannerConfig.asStateFlow()

    private val _analyzeState = MutableStateFlow<AnalyzeUiState>(AnalyzeUiState.Idle)
    val analyzeState: StateFlow<AnalyzeUiState> = _analyzeState.asStateFlow()

    private val _activeDocument = MutableStateFlow<ScannedDocument?>(null)
    val activeDocument: StateFlow<ScannedDocument?> = _activeDocument.asStateFlow()

    private val _isBusyExporting = MutableStateFlow(false)
    val isBusyExporting: StateFlow<Boolean> = _isBusyExporting.asStateFlow()

    private val _isSavingEdit = MutableStateFlow(false)
    val isSavingEdit: StateFlow<Boolean> = _isSavingEdit.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun selectDocumentType(type: DocumentType) {
        _scannerConfig.update { current ->
            val validChips = current.selectedFieldChips.filter { it in type.suggestedFields }.toSet()
            current.copy(documentType = type, selectedFieldChips = validChips)
        }
    }

    fun selectScriptMode(mode: ScriptMode) {
        _scannerConfig.update { it.copy(scriptMode = mode) }
    }

    fun selectExtractionMode(mode: ExtractionMode) {
        _scannerConfig.update { it.copy(extractionMode = mode) }
    }

    fun updateCustomFieldsText(text: String) {
        _scannerConfig.update { it.copy(customFieldsText = text.take(1000)) }
    }

    fun toggleSuggestedField(field: String) {
        _scannerConfig.update { current ->
            val updatedChips = if (field in current.selectedFieldChips) {
                current.selectedFieldChips - field
            } else {
                current.selectedFieldChips + field
            }
            val currentLines = current.customFieldsText
                .split(',', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()
            if (field in updatedChips) {
                if (currentLines.none { it.equals(field, ignoreCase = true) }) {
                    currentLines.add(field)
                }
            } else {
                currentLines.removeAll { it.equals(field, ignoreCase = true) }
            }
            current.copy(
                selectedFieldChips = updatedChips,
                customFieldsText = currentLines.joinToString(", ").take(1000)
            )
        }
    }

    fun addImageFromUri(context: Context, uri: Uri, sourceType: SourceType) {
        val currentCount = _scannerConfig.value.pages.size
        if (currentCount >= MAX_BATCH_PAGES) {
            _events.tryEmit("Máximo $MAX_BATCH_PAGES páginas por análisis.")
            return
        }
        viewModelScope.launch {
            try {
                val bitmap = DocumentInputHelper.loadImageBitmap(context, uri)
                _scannerConfig.update { state ->
                    val nextNum = state.pages.size + 1
                    state.copy(
                        pages = state.pages + LoadedPage(
                            id = UUID.randomUUID().toString(),
                            bitmap = bitmap,
                            sourceType = sourceType,
                            label = if (sourceType == SourceType.CAMERA) "Foto $nextNum" else "Img $nextNum"
                        )
                    )
                }
                _analyzeState.value = AnalyzeUiState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load image", e)
                _events.tryEmit(e.localizedMessage ?: "No se pudo cargar la imagen.")
            }
        }
    }

    fun addPdfFromUri(context: Context, uri: Uri) {
        val remaining = MAX_BATCH_PAGES - _scannerConfig.value.pages.size
        if (remaining <= 0) {
            _events.tryEmit("Máximo $MAX_BATCH_PAGES páginas por análisis.")
            return
        }
        viewModelScope.launch {
            try {
                val bitmaps = DocumentInputHelper.loadPdfPages(context, uri).take(remaining)
                _scannerConfig.update { state ->
                    val startIdx = state.pages.size
                    val loaded = bitmaps.mapIndexed { idx, bmp ->
                        LoadedPage(
                            id = UUID.randomUUID().toString(),
                            bitmap = bmp,
                            sourceType = SourceType.PDF,
                            label = "PDF p.${startIdx + idx + 1}"
                        )
                    }
                    state.copy(pages = state.pages + loaded)
                }
                _analyzeState.value = AnalyzeUiState.Idle
                _events.tryEmit("Se cargaron ${bitmaps.size} página(s) del PDF.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load PDF", e)
                _events.tryEmit(e.localizedMessage ?: "No se pudo procesar el archivo PDF.")
            }
        }
    }

    fun removePage(pageId: String) {
        _scannerConfig.update { state ->
            state.copy(pages = state.pages.filterNot { it.id == pageId })
        }
    }

    fun clearPages() {
        _scannerConfig.update { it.copy(pages = emptyList()) }
        _analyzeState.value = AnalyzeUiState.Idle
    }

    fun dismissError() {
        _analyzeState.value = AnalyzeUiState.Idle
    }

    fun analyzeAndSaveCurrentDocument() {
        val config = _scannerConfig.value
        if (config.pages.isEmpty()) {
            _analyzeState.value = AnalyzeUiState.Error("Toma una foto o carga una imagen/PDF para comenzar.")
            return
        }
        if (config.extractionMode == ExtractionMode.CUSTOM && config.customFieldsText.isBlank()) {
            _analyzeState.value = AnalyzeUiState.Error(
                "Indica qué campos deseas extraer o cambia a \"Extraer todo\"."
            )
            return
        }

        viewModelScope.launch {
            _analyzeState.value = AnalyzeUiState.Processing(
                if (config.pages.size == 1) {
                    "Leyendo documento y extrayendo datos…"
                } else {
                    "Analizando ${config.pages.size} páginas y consolidando campos…"
                }
            )
            try {
                val bitmaps = config.pages.map { it.bitmap }
                val primarySource = config.pages.first().sourceType

                val extraction = aiService.analyzeDocument(
                    bitmaps = bitmaps,
                    documentType = config.documentType,
                    scriptMode = config.scriptMode,
                    extractionMode = config.extractionMode,
                    requestedFields = if (config.extractionMode == ExtractionMode.CUSTOM) {
                        config.customFieldsText.trim()
                    } else {
                        ""
                    }
                )

                _analyzeState.value = AnalyzeUiState.Processing("Guardando resultado en la nube…")

                val docToSave = ScannedDocument(
                    userId = currentUserId,
                    title = extraction.title,
                    documentType = config.documentType.name,
                    scriptMode = extraction.detectedScript.name,
                    extractionMode = config.extractionMode.name,
                    requestedFields = if (config.extractionMode == ExtractionMode.CUSTOM) {
                        config.customFieldsText.trim()
                    } else {
                        ""
                    },
                    summary = extraction.summary,
                    fullText = extraction.fullText,
                    extractedFields = extraction.fields,
                    confidenceLabel = extraction.confidence.name,
                    sourceType = primarySource.name,
                    pageCount = config.pages.size.toLong()
                )

                val saveResult = repository.saveScan(docToSave)
                saveResult.fold(
                    onSuccess = { saved ->
                        _analyzeState.value = AnalyzeUiState.Idle
                        _activeDocument.value = saved
                        _scannerConfig.update { it.copy(pages = emptyList()) }
                        _events.tryEmit("Documento analizado y guardado en tu cuenta.")
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Analysis succeeded but cloud save failed", error)
                        _analyzeState.value = AnalyzeUiState.Idle
                        _activeDocument.value = docToSave
                        _events.tryEmit(
                            "Análisis listo, pero no se pudo guardar en la nube: ${error.localizedMessage ?: "Error desconocido"}"
                        )
                    }
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI analysis timed out after fallback", e)
                _analyzeState.value = AnalyzeUiState.Error(
                    "El análisis tardó demasiado. Intenta con una foto más nítida o menos páginas."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI analysis failed", e)
                _analyzeState.value = AnalyzeUiState.Error(
                    e.localizedMessage ?: "No se pudo analizar el documento. Inténtalo nuevamente."
                )
            }
        }
    }

    fun openDocument(doc: ScannedDocument) {
        _activeDocument.value = doc
    }

    fun closeDocument() {
        _activeDocument.value = null
    }

    fun updateActiveDocument(
        title: String,
        documentType: DocumentType,
        summary: String,
        fullText: String,
        extractedFields: Map<String, String>
    ) {
        val current = _activeDocument.value ?: return
        if (current.id.isBlank()) {
            _activeDocument.value = current.copy(
                title = title,
                documentType = documentType.name,
                summary = summary,
                fullText = fullText,
                extractedFields = extractedFields
            )
            _events.tryEmit("Cambios aplicados localmente.")
            return
        }
        viewModelScope.launch {
            _isSavingEdit.value = true
            val result = repository.updateScan(
                scanId = current.id,
                title = title,
                documentType = documentType,
                summary = summary,
                fullText = fullText,
                extractedFields = extractedFields
            )
            _isSavingEdit.value = false
            result.fold(
                onSuccess = {
                    _activeDocument.value = current.copy(
                        title = title.trim().ifBlank { documentType.displayName }.take(120),
                        documentType = documentType.name,
                        summary = summary.trim().take(2000),
                        fullText = fullText.take(50000),
                        extractedFields = extractedFields
                    )
                    _events.tryEmit("Documento actualizado correctamente.")
                },
                onFailure = { error ->
                    _events.tryEmit(error.localizedMessage ?: "No se pudo guardar la edición.")
                }
            )
        }
    }

    fun deleteDocument(doc: ScannedDocument) {
        if (doc.id.isBlank()) {
            if (_activeDocument.value?.id == doc.id) {
                _activeDocument.value = null
            }
            return
        }
        viewModelScope.launch {
            val result = repository.deleteScan(doc.id)
            result.fold(
                onSuccess = {
                    if (_activeDocument.value?.id == doc.id) {
                        _activeDocument.value = null
                    }
                    _events.tryEmit("Documento eliminado.")
                },
                onFailure = { error ->
                    _events.tryEmit(error.localizedMessage ?: "No se pudo eliminar el documento.")
                }
            )
        }
    }

    fun exportDocument(
        context: Context,
        doc: ScannedDocument,
        format: ExportFormat,
        saveToDownloads: Boolean
    ) {
        viewModelScope.launch {
            _isBusyExporting.value = true
            try {
                val file = DocumentExporter.generateExportFile(context, doc, format)
                if (saveToDownloads) {
                    val savedPath = DocumentExporter.saveToDownloads(context, file, format)
                    _events.tryEmit("${format.label} guardado en $savedPath")
                } else {
                    DocumentExporter.shareExportFile(context, file, format)
                    _events.tryEmit("Archivo ${format.label} listo para compartir.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export failed for ${format.label}", e)
                _events.tryEmit("Error al exportar ${format.label}: ${e.localizedMessage ?: "Intenta nuevamente"}")
            } finally {
                _isBusyExporting.value = false
            }
        }
    }
}
