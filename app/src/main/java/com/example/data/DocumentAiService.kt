package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "DocumentAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ExtractionResult(
    val title: String,
    val summary: String,
    val detectedScript: ScriptMode,
    val confidence: ConfidenceLevel,
    val fullText: String,
    val fields: Map<String, String>
)

class DocumentAiService {

    private val extractionSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(
                description = "Titulo breve e identificable del documento en espanol (ej. 'Factura ACME #1042'), maximo 100 caracteres."
            ),
            "summary" to Schema.string(
                description = "Resumen ejecutivo claro en espanol de 1 a 3 oraciones con los datos mas relevantes."
            ),
            "detectedScript" to Schema.enumeration(
                values = listOf("PRINTED", "HANDWRITTEN", "MIXED"),
                description = "Tipo de escritura detectada en el documento."
            ),
            "confidence" to Schema.enumeration(
                values = listOf("ALTA", "MEDIA", "REVISAR"),
                description = "Nivel de legibilidad y confianza del reconocimiento."
            ),
            "fullText" to Schema.string(
                description = "Transcripcion fiel y completa del texto legible del documento, preservando saltos de linea y tablas simples."
            ),
            "fields" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "key" to Schema.string(description = "Nombre del campo extraido en espanol."),
                        "value" to Schema.string(description = "Valor extraido del documento; usa 'No encontrado' si se solicito y no aparece.")
                    )
                ),
                description = "Lista ordenada de campos clave-valor extraidos del documento."
            )
        )
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = extractionSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (never MINIMAL)
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun analyzeDocument(
        bitmaps: List<Bitmap>,
        documentType: DocumentType,
        scriptMode: ScriptMode,
        extractionMode: ExtractionMode,
        requestedFields: String
    ): ExtractionResult {
        require(bitmaps.isNotEmpty()) { "Debes cargar o fotografiar al menos una página." }

        val instruction = buildPrompt(
            documentType = documentType,
            scriptMode = scriptMode,
            extractionMode = extractionMode,
            requestedFields = requestedFields,
            pageCount = bitmaps.size
        )

        val promptContent = content {
            text(instruction)
            bitmaps.forEachIndexed { index, bitmap ->
                text("Página ${index + 1} de ${bitmaps.size}:")
                image(bitmap)
            }
        }

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("El motor de IA devolvió una respuesta vacía.")
        }

        return parseResponse(rawJson, documentType)
    }

    private fun buildPrompt(
        documentType: DocumentType,
        scriptMode: ScriptMode,
        extractionMode: ExtractionMode,
        requestedFields: String,
        pageCount: Int
    ): String {
        val extractionDirectives = if (extractionMode == ExtractionMode.CUSTOM && requestedFields.isNotBlank()) {
            """
            MODO DE EXTRACCIÓN: CAMPOS ESPECÍFICOS.
            El usuario solicitó extraer ÚNICAMENTE la siguiente información (una por cada campo solicitado en el arreglo `fields`):
            $requestedFields
            Si alguno de esos campos no aparece o es completamente ilegible, devuelve "No encontrado" como value.
            Mantén además en `fullText` la transcripción completa legible de referencia.
            """.trimIndent()
        } else {
            """
            MODO DE EXTRACCIÓN: EXTRAER TODO.
            No se restringieron campos específicos. Identifica y extrae TODOS los datos clave, entidades, fechas, montos, folios, direcciones, nombres, tablas/partidas resumidas y observaciones relevantes del documento en el arreglo `fields`.
            En `fullText` transcribe absolutamente todo el texto visible respetando el orden lógico de lectura.
            """.trimIndent()
        }

        return """
            Eres SmartScan286, un sistema empresarial experto en OCR y extracción estructurada de documentos tanto impresos como escritos a mano.
            Analiza las $pageCount página(s) adjuntas y responde estrictamente en español respetando el esquema JSON configurado.

            Tipo de documento indicado por la empresa: ${documentType.displayName} — ${documentType.aiHint}
            Modalidad de escritura: ${scriptMode.displayName} — ${scriptMode.aiInstruction}

            $extractionDirectives

            Reglas de calidad empresarial:
            - No inventes datos que no estén visibles en la imagen; si una palabra manuscrita es dudosa, márcala con (?) y ajusta `confidence` a MEDIA o REVISAR.
            - Normaliza monedas, fechas y cifras sin perder el valor original cuando sea relevante.
            - Si hay varias páginas, consolida la información sin duplicar campos y separa cada página en `fullText` con "--- Página N ---".
            - El campo `title` debe ser conciso (máximo 80 caracteres) y útil para buscarlo en el historial de la empresa.
        """.trimIndent()
    }

    private fun parseResponse(rawJson: String, fallbackType: DocumentType): ExtractionResult {
        val json = JSONObject(rawJson)
        val title = json.optString("title").trim().ifBlank { "${fallbackType.displayName} escaneada" }.take(120)
        val summary = json.optString("summary").trim().take(2000)
        val detectedScript = ScriptMode.fromName(json.optString("detectedScript"))
        val confidence = ConfidenceLevel.fromName(json.optString("confidence"))
        val fullText = json.optString("fullText").take(50000)

        val fieldsMap = LinkedHashMap<String, String>()
        val fieldsArray = json.optJSONArray("fields")
        if (fieldsArray != null) {
            for (i in 0 until fieldsArray.length()) {
                val item = fieldsArray.optJSONObject(i) ?: continue
                val key = item.optString("key").trim().take(80)
                val value = item.optString("value").trim().take(2000)
                if (key.isNotEmpty() && fieldsMap.size < 100) {
                    fieldsMap[key] = value
                }
            }
        }

        return ExtractionResult(
            title = title,
            summary = summary,
            detectedScript = detectedScript,
            confidence = confidence,
            fullText = fullText,
            fields = fieldsMap
        )
    }
}
