package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class DocumentType(
    val displayName: String,
    val shortName: String,
    val suggestedFields: List<String>,
    val aiHint: String
) {
    INVOICE(
        displayName = "Factura",
        shortName = "Factura",
        suggestedFields = listOf("Proveedor", "RFC / Tax ID", "Folio", "Fecha", "Subtotal", "IVA / Impuestos", "Total", "Moneda", "Conceptos"),
        aiHint = "Factura comercial o fiscal con emisor, receptor, partidas, impuestos y monto total."
    ),
    RECEIPT(
        displayName = "Recibo / Ticket",
        shortName = "Recibo",
        suggestedFields = listOf("Comercio", "Fecha", "Hora", "Artículos", "Subtotal", "Impuesto", "Total", "Método de pago"),
        aiHint = "Ticket o recibo de pago de compra o servicio."
    ),
    CONTRACT(
        displayName = "Contrato",
        shortName = "Contrato",
        suggestedFields = listOf("Partes involucradas", "Fecha de firma", "Vigencia", "Objeto", "Monto / Honorarios", "Penalizaciones", "Firmas"),
        aiHint = "Contrato legal o acuerdo comercial con cláusulas, partes y firmas."
    ),
    ID_CARD(
        displayName = "Identificación",
        shortName = "ID",
        suggestedFields = listOf("Nombre completo", "Número de documento", "Fecha de nacimiento", "Vigencia", "Dirección", "CURP / DNI"),
        aiHint = "Credencial o documento oficial de identidad."
    ),
    HANDWRITTEN_NOTE(
        displayName = "Nota Manuscrita",
        shortName = "Manuscrito",
        suggestedFields = listOf("Título / Tema", "Fecha", "Autor", "Acuerdos", "Pendientes", "Fechas límite", "Montos mencionados"),
        aiHint = "Documento escrito a mano, minuta, apunte de campo o lista manuscrita."
    ),
    FORM(
        displayName = "Formulario",
        shortName = "Formulario",
        suggestedFields = listOf("Nombre del solicitante", "Empresa", "Teléfono", "Correo", "Fecha", "Folio", "Observaciones"),
        aiHint = "Formulario empresarial impreso, llenado a mano o mixto."
    ),
    PURCHASE_ORDER(
        displayName = "Orden de Compra",
        shortName = "Orden",
        suggestedFields = listOf("Número de OC", "Proveedor", "Cliente", "Fecha de emisión", "Fecha de entrega", "Artículos", "Total", "Condiciones"),
        aiHint = "Orden de compra o cotización empresarial."
    ),
    BANK_STATEMENT(
        displayName = "Estado de Cuenta",
        shortName = "Estado cta.",
        suggestedFields = listOf("Banco", "Titular", "Cuenta / CLABE", "Periodo", "Saldo inicial", "Saldo final", "Total cargos", "Total abonos"),
        aiHint = "Estado de cuenta bancario o financiero con resumen y movimientos."
    ),
    OTHER(
        displayName = "Otro Documento",
        shortName = "Otro",
        suggestedFields = listOf("Título", "Fecha", "Emisor", "Destinatario", "Referencia", "Montos", "Notas clave"),
        aiHint = "Documento empresarial general impreso o manuscrito."
    );

    companion object {
        fun fromName(raw: String?): DocumentType =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

enum class ScriptMode(val displayName: String, val aiInstruction: String) {
    AUTO("Auto", "Detecta automáticamente si el texto es impreso, manuscrito o mixto."),
    PRINTED("Impreso", "El documento contiene principalmente texto impreso o digital."),
    HANDWRITTEN("Manuscrito", "El documento contiene escritura a mano; presta máxima atención a cursiva, tachaduras y caligrafía irregular."),
    MIXED("Mixto", "Combina campos impresos con anotaciones, cifras o firmas escritas a mano.");

    companion object {
        fun fromName(raw: String?): ScriptMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class ExtractionMode(val displayName: String) {
    ALL("Extraer todo"),
    CUSTOM("Campos específicos");

    companion object {
        fun fromName(raw: String?): ExtractionMode =
            entries.firstOrNull { it.name == raw } ?: ALL
    }
}

enum class SourceType(val displayName: String) {
    CAMERA("Cámara"),
    GALLERY("Galería"),
    PDF("PDF Digital");

    companion object {
        fun fromName(raw: String?): SourceType =
            entries.firstOrNull { it.name == raw } ?: GALLERY
    }
}

enum class ConfidenceLevel(val displayName: String) {
    ALTA("Alta"),
    MEDIA("Media"),
    REVISAR("Revisar");

    companion object {
        fun fromName(raw: String?): ConfidenceLevel =
            entries.firstOrNull { it.name == raw } ?: MEDIA
    }
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    JSON("json", "application/json", "JSON"),
    CSV("csv", "text/csv", "CSV"),
    PNG("png", "image/png", "PNG"),
    PDF("pdf", "application/pdf", "PDF")
}

@Keep
@IgnoreExtraProperties
data class ScannedDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val documentType: String = DocumentType.OTHER.name,
    val scriptMode: String = ScriptMode.AUTO.name,
    val extractionMode: String = ExtractionMode.ALL.name,
    val requestedFields: String = "",
    val summary: String = "",
    val fullText: String = "",
    val extractedFields: Map<String, String> = emptyMap(),
    val confidenceLabel: String = ConfidenceLevel.MEDIA.name,
    val sourceType: String = SourceType.CAMERA.name,
    val pageCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedDocumentType: DocumentType
        get() = DocumentType.fromName(documentType)

    val parsedScriptMode: ScriptMode
        get() = ScriptMode.fromName(scriptMode)

    val parsedExtractionMode: ExtractionMode
        get() = ExtractionMode.fromName(extractionMode)

    val parsedSourceType: SourceType
        get() = SourceType.fromName(sourceType)

    val parsedConfidence: ConfidenceLevel
        get() = ConfidenceLevel.fromName(confidenceLabel)
}
