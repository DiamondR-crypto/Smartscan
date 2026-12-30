package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DocumentExporter {

    private val dateFormatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("es", "MX"))

    fun buildPrettyJson(doc: ScannedDocument): String {
        val root = JSONObject()
        root.put("plataforma", "SmartScan286")
        root.put("id", doc.id)
        root.put("titulo", doc.title)
        root.put("tipo_documento", doc.parsedDocumentType.displayName)
        root.put("modalidad_escritura", doc.parsedScriptMode.displayName)
        root.put("modo_extraccion", doc.parsedExtractionMode.displayName)
        if (doc.requestedFields.isNotBlank()) {
            root.put("campos_solicitados", doc.requestedFields)
        }
        root.put("confianza", doc.parsedConfidence.displayName)
        root.put("origen", doc.parsedSourceType.displayName)
        root.put("paginas", doc.pageCount)
        root.put("fecha_escaneo", formatDate(doc))
        root.put("resumen", doc.summary)

        val fieldsObj = JSONObject()
        doc.extractedFields.forEach { (k, v) -> fieldsObj.put(k, v) }
        root.put("datos_extraidos", fieldsObj)
        root.put("texto_completo", doc.fullText)
        return root.toString(2)
    }

    fun buildCsv(doc: ScannedDocument): String {
        val sb = StringBuilder()
        // UTF-8 BOM for clean accent rendering in Microsoft Excel
        sb.append('\uFEFF')
        sb.append("Sección,Campo,Valor\n")
        appendCsvRow(sb, "Metadatos", "Título", doc.title)
        appendCsvRow(sb, "Metadatos", "Tipo de documento", doc.parsedDocumentType.displayName)
        appendCsvRow(sb, "Metadatos", "Escritura detectada", doc.parsedScriptMode.displayName)
        appendCsvRow(sb, "Metadatos", "Modo de extracción", doc.parsedExtractionMode.displayName)
        appendCsvRow(sb, "Metadatos", "Confianza", doc.parsedConfidence.displayName)
        appendCsvRow(sb, "Metadatos", "Origen", doc.parsedSourceType.displayName)
        appendCsvRow(sb, "Metadatos", "Páginas", doc.pageCount.toString())
        appendCsvRow(sb, "Metadatos", "Fecha", formatDate(doc))
        if (doc.requestedFields.isNotBlank()) {
            appendCsvRow(sb, "Metadatos", "Campos solicitados", doc.requestedFields)
        }
        appendCsvRow(sb, "Resumen", "Resumen ejecutivo", doc.summary)
        doc.extractedFields.forEach { (key, value) ->
            appendCsvRow(sb, "Datos extraídos", key, value)
        }
        appendCsvRow(sb, "Transcripción", "Texto completo", doc.fullText)
        return sb.toString()
    }

    private fun appendCsvRow(sb: StringBuilder, section: String, key: String, value: String) {
        sb.append(escapeCsv(section)).append(',')
            .append(escapeCsv(key)).append(',')
            .append(escapeCsv(value)).append('\n')
    }

    private fun escapeCsv(raw: String): String {
        val cleaned = raw.replace("\r\n", "\n").replace("\r", "\n")
        return if (cleaned.contains(',') || cleaned.contains('"') || cleaned.contains('\n')) {
            "\"${cleaned.replace("\"", "\"\"")}\""
        } else {
            cleaned
        }
    }

    suspend fun generateExportFile(
        context: Context,
        doc: ScannedDocument,
        format: ExportFormat
    ): File = withContext(Dispatchers.IO) {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val baseName = sanitizeFileName(doc.title).ifBlank { "smartscan286_documento" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val file = File(exportsDir, "${baseName}_$stamp.${format.extension}")

        when (format) {
            ExportFormat.JSON -> {
                file.writeText(buildPrettyJson(doc), Charsets.UTF_8)
            }
            ExportFormat.CSV -> {
                file.writeText(buildCsv(doc), Charsets.UTF_8)
            }
            ExportFormat.PNG -> {
                val bitmap = renderReportBitmap(doc)
                try {
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            ExportFormat.PDF -> {
                writeExecutivePdf(doc, file)
            }
        }
        file
    }

    fun shareExportFile(context: Context, file: File, format: ExportFormat) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "SmartScan286 - ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Compartir ${format.label}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    suspend fun saveToDownloads(
        context: Context,
        file: File,
        format: ExportFormat
    ): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, format.mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SmartScan286")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("No se pudo crear el archivo en Descargas.")
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("No se pudo escribir el archivo en Descargas.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Descargas/SmartScan286/${file.name}"
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "SmartScan286"
            ).apply { mkdirs() }
            val dest = File(dir, file.name)
            file.copyTo(dest, overwrite = true)
            dest.absolutePath
        }
    }

    private fun renderReportBitmap(doc: ScannedDocument): Bitmap {
        val width = 1080
        val pad = 64
        val contentWidth = width - pad * 2

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B8D4FF")
            textSize = 20f
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F2A5E")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val keyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 20f
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 20f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 16f
        }

        val summaryLayout = buildStaticLayout(
            doc.summary.ifBlank { "Sin resumen disponible." },
            bodyPaint,
            contentWidth - 48
        )
        val fieldLayouts = doc.extractedFields.entries.map { (k, v) ->
            val kLayout = buildStaticLayout(k, keyPaint, (contentWidth * 0.34f).toInt())
            val vLayout = buildStaticLayout(v.ifBlank { "—" }, valuePaint, (contentWidth * 0.58f).toInt())
            Triple(kLayout, vLayout, maxOf(kLayout.height, vLayout.height) + 28)
        }

        val transcriptText = if (doc.fullText.length > 1400) {
            doc.fullText.take(1400) + "\n[… Texto truncado en PNG. Usa PDF, JSON o CSV para el contenido completo …]"
        } else {
            doc.fullText.ifBlank { "Sin texto transcrito." }
        }
        val transcriptLayout = buildStaticLayout(transcriptText, bodyPaint, contentWidth - 48)

        val headerHeight = 230
        val metaBarHeight = 76
        val summaryCardHeight = summaryLayout.height + 90
        val fieldsTableHeight = if (fieldLayouts.isEmpty()) 90 else fieldLayouts.sumOf { it.third } + 74
        val transcriptHeight = transcriptLayout.height + 90
        val totalHeight = (headerHeight + metaBarHeight + summaryCardHeight + fieldsTableHeight + transcriptHeight + 170)
            .coerceAtLeast(1080)

        val bitmap = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#F4F6FA"))

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Navy header banner
        bgPaint.color = Color.parseColor("#0F2A5E")
        canvas.drawRect(0f, 0f, width.toFloat(), headerHeight.toFloat(), bgPaint)

        // Teal scan accent stripe
        bgPaint.color = Color.parseColor("#26D0BE")
        canvas.drawRect(0f, (headerHeight - 8).toFloat(), width.toFloat(), headerHeight.toFloat(), bgPaint)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#26D0BE")
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("SMARTSCAN286 · REPORTE DOCUMENTAL", pad.toFloat(), 72f, brandPaint)

        val titleLayout = buildStaticLayout(doc.title, titlePaint, contentWidth)
        canvas.save()
        canvas.translate(pad.toFloat(), 96f)
        titleLayout.draw(canvas)
        canvas.restore()

        canvas.drawText(
            "${doc.parsedDocumentType.displayName}  •  ${doc.parsedScriptMode.displayName}  •  ${formatDate(doc)}",
            pad.toFloat(),
            (headerHeight - 30).toFloat(),
            subtitlePaint
        )

        var y = headerHeight + 28f

        // Metadata strip
        val metaRect = RectF(pad.toFloat(), y, (width - pad).toFloat(), y + metaBarHeight - 16f)
        bgPaint.color = Color.WHITE
        canvas.drawRoundRect(metaRect, 16f, 16f, bgPaint)
        val metaTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F2A5E")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(
            "Origen: ${doc.parsedSourceType.displayName}   |   Páginas: ${doc.pageCount}   |   Confianza: ${doc.parsedConfidence.displayName}   |   Campos: ${doc.extractedFields.size}",
            (pad + 24).toFloat(),
            y + 38f,
            metaTextPaint
        )
        y += metaBarHeight + 16f

        // Summary card
        val sumRect = RectF(pad.toFloat(), y, (width - pad).toFloat(), y + summaryCardHeight - 16f)
        bgPaint.color = Color.WHITE
        canvas.drawRoundRect(sumRect, 16f, 16f, bgPaint)
        canvas.drawText("Resumen ejecutivo", (pad + 24).toFloat(), y + 38f, sectionPaint)
        canvas.save()
        canvas.translate((pad + 24).toFloat(), y + 54f)
        summaryLayout.draw(canvas)
        canvas.restore()
        y += summaryCardHeight + 16f

        // Fields table card
        val fieldsRect = RectF(pad.toFloat(), y, (width - pad).toFloat(), y + fieldsTableHeight - 16f)
        bgPaint.color = Color.WHITE
        canvas.drawRoundRect(fieldsRect, 16f, 16f, bgPaint)
        canvas.drawText("Datos estructurados extraídos", (pad + 24).toFloat(), y + 38f, sectionPaint)
        var fy = y + 58f
        val linePaint = Paint().apply {
            color = Color.parseColor("#E2E8F0")
            strokeWidth = 2f
        }
        if (fieldLayouts.isEmpty()) {
            canvas.drawText("No se registraron campos estructurados.", (pad + 24).toFloat(), fy + 22f, bodyPaint)
        } else {
            fieldLayouts.forEachIndexed { idx, (kLayout, vLayout, rowH) ->
                if (idx % 2 == 1) {
                    bgPaint.color = Color.parseColor("#F8FAFC")
                    canvas.drawRect((pad + 12).toFloat(), fy, (width - pad - 12).toFloat(), fy + rowH, bgPaint)
                }
                canvas.save()
                canvas.translate((pad + 24).toFloat(), fy + 14f)
                kLayout.draw(canvas)
                canvas.restore()

                canvas.save()
                canvas.translate((pad + 24 + contentWidth * 0.37f), fy + 14f)
                vLayout.draw(canvas)
                canvas.restore()

                fy += rowH
                if (idx < fieldLayouts.lastIndex) {
                    canvas.drawLine((pad + 24).toFloat(), fy, (width - pad - 24).toFloat(), fy, linePaint)
                }
            }
        }
        y += fieldsTableHeight + 16f

        // Transcript card
        val transRect = RectF(pad.toFloat(), y, (width - pad).toFloat(), y + transcriptHeight - 16f)
        bgPaint.color = Color.WHITE
        canvas.drawRoundRect(transRect, 16f, 16f, bgPaint)
        canvas.drawText("Transcripción", (pad + 24).toFloat(), y + 38f, sectionPaint)
        canvas.save()
        canvas.translate((pad + 24).toFloat(), y + 54f)
        transcriptLayout.draw(canvas)
        canvas.restore()

        canvas.drawText(
            "Generado por SmartScan286 • ${formatDate(doc)}",
            pad.toFloat(),
            (totalHeight - 34).toFloat(),
            footerPaint
        )

        return bitmap
    }

    private fun writeExecutivePdf(doc: ScannedDocument, file: File) {
        val pageWidth = 595 // A4 points
        val pageHeight = 842
        val margin = 42
        val contentWidth = pageWidth - margin * 2
        val footerLimit = pageHeight - 48

        val pdf = PdfDocument()
        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            strokeWidth = 1f
        }
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#26D0BE")
            textSize = 10f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C7DBFF")
            textSize = 10f
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F2A5E")
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val keyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.5f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8.5f
        }

        fun drawFooter() {
            canvas.drawLine(margin.toFloat(), (pageHeight - 36).toFloat(), (pageWidth - margin).toFloat(), (pageHeight - 36).toFloat(), borderPaint)
            canvas.drawText("SmartScan286 · Reporte Empresarial", margin.toFloat(), (pageHeight - 22).toFloat(), footerPaint)
            canvas.drawText("Página $pageNum", (pageWidth - margin - 46).toFloat(), (pageHeight - 22).toFloat(), footerPaint)
        }

        fun nextPage(): Float {
            drawFooter()
            pdf.finishPage(page)
            pageNum += 1
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            return margin.toFloat()
        }

        // First page header banner
        bgPaint.color = Color.parseColor("#0F2A5E")
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 112f, bgPaint)
        bgPaint.color = Color.parseColor("#26D0BE")
        canvas.drawRect(0f, 108f, pageWidth.toFloat(), 112f, bgPaint)
        canvas.drawText("SMARTSCAN286 · REPORTE EMPRESARIAL", margin.toFloat(), 36f, brandPaint)

        val titleLayout = buildStaticLayout(doc.title, titlePaint, contentWidth)
        canvas.save()
        canvas.translate(margin.toFloat(), 46f)
        titleLayout.draw(canvas)
        canvas.restore()

        canvas.drawText(
            "${doc.parsedDocumentType.displayName}  •  ${doc.parsedScriptMode.displayName}  •  Confianza: ${doc.parsedConfidence.displayName}  •  ${formatDate(doc)}",
            margin.toFloat(),
            96f,
            subPaint
        )

        var y = 132f

        // Metadata box
        bgPaint.color = Color.parseColor("#F1F5F9")
        canvas.drawRoundRect(RectF(margin.toFloat(), y, (pageWidth - margin).toFloat(), y + 32f), 6f, 6f, bgPaint)
        canvas.drawText(
            "Origen: ${doc.parsedSourceType.displayName}   |   Modo: ${doc.parsedExtractionMode.displayName}   |   Páginas: ${doc.pageCount}   |   Campos: ${doc.extractedFields.size}",
            (margin + 12).toFloat(),
            y + 20f,
            keyPaint
        )
        y += 48f

        // Summary
        canvas.drawText("RESUMEN EJECUTIVO", margin.toFloat(), y, sectionPaint)
        y += 10f
        val sumLayout = buildStaticLayout(doc.summary.ifBlank { "Sin resumen disponible." }, valPaint, contentWidth - 16)
        if (y + sumLayout.height + 24 > footerLimit) y = nextPage()
        bgPaint.color = Color.parseColor("#F8FAFC")
        canvas.drawRoundRect(RectF(margin.toFloat(), y, (pageWidth - margin).toFloat(), y + sumLayout.height + 16f), 6f, 6f, bgPaint)
        canvas.save()
        canvas.translate((margin + 8).toFloat(), y + 8f)
        sumLayout.draw(canvas)
        canvas.restore()
        y += sumLayout.height + 34f

        // Extracted fields table
        canvas.drawText("DATOS EXTRAÍDOS", margin.toFloat(), y, sectionPaint)
        y += 10f
        if (doc.extractedFields.isEmpty()) {
            canvas.drawText("No se encontraron campos estructurados.", margin.toFloat(), y + 12f, valPaint)
            y += 28f
        } else {
            val keyColWidth = (contentWidth * 0.34f).toInt()
            val valColWidth = contentWidth - keyColWidth - 20
            doc.extractedFields.entries.forEachIndexed { idx, (k, v) ->
                val kL = buildStaticLayout(k, keyPaint, keyColWidth - 12)
                val vL = buildStaticLayout(v.ifBlank { "—" }, valPaint, valColWidth - 12)
                val rowH = maxOf(kL.height, vL.height) + 14
                if (y + rowH > footerLimit) {
                    y = nextPage()
                }
                if (idx % 2 == 0) {
                    bgPaint.color = Color.parseColor("#F8FAFC")
                    canvas.drawRect(margin.toFloat(), y, (pageWidth - margin).toFloat(), y + rowH, bgPaint)
                }
                canvas.save()
                canvas.translate((margin + 8).toFloat(), y + 7f)
                kL.draw(canvas)
                canvas.restore()

                canvas.save()
                canvas.translate((margin + keyColWidth + 12).toFloat(), y + 7f)
                vL.draw(canvas)
                canvas.restore()

                y += rowH
                canvas.drawLine(margin.toFloat(), y, (pageWidth - margin).toFloat(), y, borderPaint)
            }
            y += 22f
        }

        // Full transcript paginated
        if (y + 36 > footerLimit) y = nextPage()
        canvas.drawText("TRANSCRIPCIÓN COMPLETA", margin.toFloat(), y, sectionPaint)
        y += 14f
        val paragraphs = doc.fullText.ifBlank { "Sin texto transcrito." }.split('\n')
        for (para in paragraphs) {
            val pLayout = buildStaticLayout(para.ifEmpty { " " }, valPaint, contentWidth)
            if (y + pLayout.height > footerLimit) {
                y = nextPage()
            }
            canvas.save()
            canvas.translate(margin.toFloat(), y)
            pLayout.draw(canvas)
            canvas.restore()
            y += pLayout.height + 3f
        }

        drawFooter()
        pdf.finishPage(page)

        FileOutputStream(file).use { out ->
            pdf.writeTo(out)
        }
        pdf.close()
    }

    private fun buildStaticLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        val safeWidth = width.coerceAtLeast(100)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.15f)
            .setIncludePad(false)
            .build()
    }

    private fun sanitizeFileName(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)

    fun formatDate(doc: ScannedDocument): String {
        val date = doc.createdAt?.toDate() ?: doc.updatedAt?.toDate() ?: Date()
        return dateFormatter.format(date)
    }
}
