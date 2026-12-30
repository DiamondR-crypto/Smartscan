package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.RequestQuote
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ConfidenceLevel
import com.example.data.DocumentType
import com.example.data.ExportFormat
import com.example.ui.theme.AmberInk
import com.example.ui.theme.FormatCsvGreen
import com.example.ui.theme.FormatJsonBlue
import com.example.ui.theme.FormatPdfCrimson
import com.example.ui.theme.FormatPngIndigo
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealGlow
import com.example.ui.theme.WarningAmber

fun DocumentType.icon(): ImageVector = when (this) {
    DocumentType.INVOICE -> Icons.Outlined.RequestQuote
    DocumentType.RECEIPT -> Icons.Outlined.ReceiptLong
    DocumentType.CONTRACT -> Icons.Outlined.Gavel
    DocumentType.ID_CARD -> Icons.Outlined.Badge
    DocumentType.HANDWRITTEN_NOTE -> Icons.Outlined.Draw
    DocumentType.FORM -> Icons.Outlined.Assignment
    DocumentType.PURCHASE_ORDER -> Icons.Outlined.ShoppingCart
    DocumentType.BANK_STATEMENT -> Icons.Outlined.AccountBalance
    DocumentType.OTHER -> Icons.Outlined.Description
}

fun ExportFormat.icon(): ImageVector = when (this) {
    ExportFormat.JSON -> Icons.Outlined.Code
    ExportFormat.CSV -> Icons.Outlined.TableChart
    ExportFormat.PNG -> Icons.Outlined.Image
    ExportFormat.PDF -> Icons.Outlined.PictureAsPdf
}

fun ExportFormat.accentColor(): Color = when (this) {
    ExportFormat.JSON -> FormatJsonBlue
    ExportFormat.CSV -> FormatCsvGreen
    ExportFormat.PNG -> FormatPngIndigo
    ExportFormat.PDF -> FormatPdfCrimson
}

fun ConfidenceLevel.badgeColor(): Color = when (this) {
    ConfidenceLevel.ALTA -> SuccessGreen
    ConfidenceLevel.MEDIA -> AmberInk
    ConfidenceLevel.REVISAR -> WarningAmber
}

@Composable
fun SmartScanBrandMark(
    modifier: Modifier = Modifier,
    darkSurface: Boolean = false
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (darkSurface) TealGlow.copy(alpha = 0.18f) else MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.DocumentScanner,
                contentDescription = "Logotipo de SmartScan286",
                tint = if (darkSurface) TealGlow else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "SmartScan",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "286",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (darkSurface) TealGlow else MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = color
        )
    }
}
