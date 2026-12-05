package com.example.domain.billing

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.LedgerTransactionEntity
import com.example.domain.model.AccountCategory
import com.example.domain.model.GstSlabSummary
import com.example.domain.model.InvoiceCalculator
import com.example.domain.model.Money
import com.example.domain.model.TransactionType
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder

/**
 * Generates print-ready A4 PDFs reproducing the exact Happy Pharmacy invoice layout
 * (reference: AJAY_CHAUHAN / A023930) as well as Customer/Supplier account statements.
 */
object InvoicePdfRenderer {

    private const val PAGE_WIDTH = 595   // A4 width at 72 dpi
    private const val PAGE_HEIGHT = 842  // A4 height at 72 dpi

    fun buildUpiPaymentUri(
        settings: BusinessSettingsEntity,
        grandTotalPaise: Long,
        invoiceNumber: String
    ): String? {
        val upiId = settings.upiId.trim()
        if (!settings.showPaymentQr || upiId.isEmpty()) return null
        val payee = URLEncoder.encode(settings.upiPayeeName.ifBlank { settings.businessName }, "UTF-8")
        val note = URLEncoder.encode("Invoice $invoiceNumber", "UTF-8")
        return if (settings.dynamicQrAmount && grandTotalPaise > 0L) {
            val amount = Money.formatPlainDecimal(grandTotalPaise)
            "upi://pay?pa=$upiId&pn=$payee&am=$amount&cu=INR&tn=$note"
        } else {
            "upi://pay?pa=$upiId&pn=$payee&cu=INR&tn=$note"
        }
    }

    fun renderInvoicePdf(
        context: Context,
        invoiceWithItems: InvoiceWithItems,
        settings: BusinessSettingsEntity
    ): File {
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val safeNo = invoiceWithItems.invoice.invoiceNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "HappyPharmacy_Invoice_$safeNo.pdf")

        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page = document.startPage(pageInfo)
        drawHappyPharmacyInvoice(page.canvas, invoiceWithItems, settings)
        document.finishPage(page)

        FileOutputStream(file).use { out ->
            document.writeTo(out)
        }
        document.close()
        return file
    }

    fun drawHappyPharmacyInvoice(
        canvas: Canvas,
        invoiceWithItems: InvoiceWithItems,
        settings: BusinessSettingsEntity
    ) {
        val invoice = invoiceWithItems.invoice
        val items = invoiceWithItems.items.sortedBy { it.serialNo }

        val left = 20f
        val right = PAGE_WIDTH - 20f
        val width = right - left

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.85f
        }
        val headerTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D6F4F5") // Matches cyan/teal table header tint in sample invoice
            style = Paint.Style.FILL
        }
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B2A7A")
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 12f
        }
        val brandSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B2A7A")
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            textSize = 8.4f
        }
        val blackBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 9.2f
        }
        val blackNormal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 8.3f
        }
        val serifBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 9.5f
        }
        val serifNormal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            textSize = 8.5f
        }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 7.4f
        }
        val tableCellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 7.7f
        }
        val invoiceTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 14.5f
            textAlign = Paint.Align.CENTER
        }

        // Top section: Pharmacy Info (Left) | Scan & Pay QR (Center) | Patient Info (Right)
        val topY = 26f
        val topSectionBottom = 94f
        canvas.drawRect(left, topY, right, topSectionBottom, borderPaint)

        // Left Pharmacy Identity
        canvas.drawText(settings.businessName, left + 6f, topY + 14f, brandPaint)
        canvas.drawText(settings.addressLine1, left + 6f, topY + 27f, brandSubPaint)
        canvas.drawText(settings.addressLine2, left + 6f, topY + 39f, brandSubPaint)
        canvas.drawText("Phone : ${settings.phone}", left + 6f, topY + 53f, brandSubPaint)

        // Center Scan & Pay QR Code
        val upiUri = buildUpiPaymentUri(settings, invoice.grandTotalPaise, invoice.invoiceNumber)
        val qrSize = 62f
        val qrLeft = left + width * 0.43f - qrSize / 2f
        val qrTop = topY + 3f
        val scanLabelPaint = Paint(blackNormal).apply {
            textSize = 6.3f
            textAlign = Paint.Align.CENTER
        }
        if (upiUri != null) {
            canvas.drawText("Scan & Pay", qrLeft + qrSize / 2f, topY - 2f, scanLabelPaint)
            drawQrCode(canvas, upiUri, RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize))
        }

        // Right Patient & Doctor Info
        val patientX = left + width * 0.54f
        canvas.drawText("Patient Name : ${invoice.patientName.uppercase()}", patientX, topY + 14f, serifBold)
        canvas.drawText("Patient Address : ${invoice.patientAddress.uppercase()}", patientX, topY + 28f, serifNormal)
        canvas.drawText("Dr Name : ${invoice.doctorName}", patientX, topY + 42f, serifNormal)
        canvas.drawText("Dr Reg No. : ${invoice.doctorRegNo}", patientX, topY + 55f, serifNormal)

        // Second Band: GSTIN + D.L.No (Left) | INVOICE (Center) | Invoice No & Date (Right)
        val bandTop = topSectionBottom
        val bandBottom = bandTop + 30f
        canvas.drawRect(left, bandTop, right, bandBottom, borderPaint)

        canvas.drawText("GSTIN : ${settings.gstin}", left + 6f, bandTop + 12f, brandSubPaint)
        canvas.drawText("D.L.No. : ${settings.drugLicenceNo}", left + 6f, bandTop + 23f, brandSubPaint)
        val centerTitle = when {
            invoice.status == com.example.domain.model.InvoiceStatus.CANCELLED -> "CANCELLED INVOICE"
            invoice.isProvisional || invoice.status == com.example.domain.model.InvoiceStatus.PROVISIONAL -> "PROVISIONAL DRAFT"
            else -> "INVOICE"
        }
        if (invoice.status == com.example.domain.model.InvoiceStatus.CANCELLED) {
            invoiceTitlePaint.color = Color.parseColor("#C8372D")
            invoiceTitlePaint.textSize = 11.5f
        } else if (invoice.isProvisional || invoice.status == com.example.domain.model.InvoiceStatus.PROVISIONAL) {
            invoiceTitlePaint.color = Color.parseColor("#B45309")
            invoiceTitlePaint.textSize = 11.5f
        }
        canvas.drawText(centerTitle, left + width / 2f, bandTop + 21f, invoiceTitlePaint)

        val invMetaX = left + width * 0.67f
        val invValX = left + width * 0.79f
        canvas.drawText("Invoice No.  :", invMetaX, bandTop + 12f, blackNormal)
        canvas.drawText(invoice.invoiceNumber, invValX, bandTop + 12f, blackBold)
        canvas.drawText("Date            :", invMetaX, bandTop + 23f, blackNormal)
        canvas.drawText(Money.formatDateDdMmYyyy(invoice.invoiceDateMs), invValX, bandTop + 23f, blackNormal)

        if (invoice.isProvisional || invoice.status == com.example.domain.model.InvoiceStatus.PROVISIONAL) {
            val draftBannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#B45309")
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = 7.4f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                "PROVISIONAL DRAFT — PENDING OFFICIAL BILL NUMBER FROM DESKTOP",
                left + width / 2f,
                topY - 8f,
                draftBannerPaint
            )
        } else if (invoice.status == com.example.domain.model.InvoiceStatus.CANCELLED) {
            val cancelBannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#C8372D")
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = 7.8f
                textAlign = Paint.Align.CENTER
            }
            val reasonSuffix = invoice.cancellationReason?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            canvas.drawText(
                "CANCELLED INVOICE (DO NOT REUSE BILL NUMBER)$reasonSuffix",
                left + width / 2f,
                topY - 8f,
                cancelBannerPaint
            )
        }

        // 12-Column Item Table matching exact Happy Pharmacy proportions
        // Columns: SN | PRODUCT NAME | PACK | HSN | BATCH | EXP | QTY | MRP | DISC | SGST | CGST | AMT
        val colFractions = floatArrayOf(
            0.036f, // SN
            0.274f, // PRODUCT NAME
            0.068f, // PACK
            0.066f, // HSN
            0.098f, // BATCH
            0.048f, // EXP
            0.056f, // QTY
            0.088f, // MRP
            0.066f, // DISC
            0.048f, // SGST
            0.048f, // CGST
            0.104f  // AMT
        )
        val colHeaders = arrayOf(
            "SN", "PRODUCT NAME", "PACK", "HSN", "BATCH", "EXP",
            "QTY", "MRP", "DISC", "SGST", "CGST", "AMT"
        )
        val colX = FloatArray(colFractions.size + 1)
        colX[0] = left
        for (i in colFractions.indices) {
            colX[i + 1] = colX[i] + width * colFractions[i]
        }

        val tableHeaderTop = bandBottom
        val tableHeaderBottom = tableHeaderTop + 16f
        canvas.drawRect(left, tableHeaderTop, right, tableHeaderBottom, headerTintPaint)
        canvas.drawRect(left, tableHeaderTop, right, tableHeaderBottom, borderPaint)

        for (i in colHeaders.indices) {
            val cellLeft = colX[i]
            val cellRight = colX[i + 1]
            if (i > 0) canvas.drawLine(cellLeft, tableHeaderTop, cellLeft, tableHeaderBottom, borderPaint)
            val alignRight = i >= 6
            tableHeaderPaint.textAlign = if (alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
            val tx = if (alignRight) cellRight - 3f else cellLeft + 3f
            canvas.drawText(colHeaders[i], tx, tableHeaderTop + 11.2f, tableHeaderPaint)
        }

        // Table Body Area (minimum height matching half-A4 pharmacy bill proportion)
        val rowHeight = 14.5f
        val minBodyHeight = 162f
        val computedBodyHeight = maxOf(minBodyHeight, items.size * rowHeight + 14f)
        val tableBodyBottom = minOf(tableHeaderBottom + computedBodyHeight, PAGE_HEIGHT - 165f)
        canvas.drawRect(left, tableHeaderBottom, right, tableBodyBottom, borderPaint)

        // Vertical column separators
        for (i in 1 until colHeaders.size) {
            canvas.drawLine(colX[i], tableHeaderBottom, colX[i], tableBodyBottom, borderPaint)
        }

        // Draw item rows
        var curY = tableHeaderBottom + 12f
        items.forEach { item ->
            if (curY < tableBodyBottom - 4f) {
                val values = arrayOf(
                    "${item.serialNo}.",
                    item.productName.uppercase(),
                    item.packSize.uppercase(),
                    item.hsnCode,
                    item.batchNo.uppercase(),
                    item.expiryText,
                    item.quantity.toString(),
                    Money.formatPlainDecimal(item.mrpPaise),
                    Money.formatBps(item.discountBps),
                    Money.formatBps(item.sgstBps),
                    Money.formatBps(item.cgstBps),
                    Money.formatPlainDecimal(item.netAmountPaise)
                )
                for (i in values.indices) {
                    val alignRight = i >= 6
                    tableCellPaint.textAlign = if (alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
                    val maxWidth = (colX[i + 1] - colX[i]) - 5f
                    val fitted = ellipsizeText(values[i], tableCellPaint, maxWidth)
                    val tx = if (alignRight) colX[i + 1] - 3f else colX[i] + 3f
                    canvas.drawText(fitted, tx, curY, tableCellPaint)
                }
                curY += rowHeight
            }
        }

        // Footer Section: Left (GST strip + Terms + Remark + Words) | Right (Totals Box)
        val footerTop = tableBodyBottom
        val totalsLeft = left + width * 0.725f
        val gstStripBottom = footerTop + 16f
        val footerBottom = footerTop + 116f

        canvas.drawRect(left, footerTop, right, footerBottom, borderPaint)
        canvas.drawLine(totalsLeft, footerTop, totalsLeft, footerBottom, borderPaint)
        canvas.drawLine(left, gstStripBottom, totalsLeft, gstStripBottom, borderPaint)

        // GST Summary Strip
        val slabs = items
            .filter { it.sgstBps > 0 || it.cgstBps > 0 }
            .groupBy { it.sgstBps to it.cgstBps }
            .entries
            .sortedBy { it.key.first + it.key.second }
            .map { (rates, group) ->
                GstSlabSummary(
                    sgstBps = rates.first,
                    cgstBps = rates.second,
                    taxablePaise = group.sumOf { it.taxablePaise },
                    sgstPaise = group.sumOf { it.sgstPaise },
                    cgstPaise = group.sumOf { it.cgstPaise }
                )
            }
        val gstLine = InvoiceCalculator.formatGstSummaryLine(slabs, settings.footerGreeting)
        val gstTextPaint = Paint(blackNormal).apply { textSize = 7.6f }
        canvas.drawText(
            ellipsizeText(gstLine, gstTextPaint, totalsLeft - left - 10f),
            left + 5f,
            footerTop + 11.5f,
            gstTextPaint
        )

        // Terms & Conditions (Left)
        val termsTitlePaint = Paint(blackBold).apply {
            textSize = 8.4f
            isUnderlineText = true
        }
        canvas.drawText("Terms & Conditions", left + 5f, gstStripBottom + 13f, termsTitlePaint)
        var termsY = gstStripBottom + 24f
        val termsPaint = Paint(blackNormal).apply { textSize = 7.4f }
        settings.termsText.lines().take(4).forEach { line ->
            canvas.drawText(line.trim(), left + 5f, termsY, termsPaint)
            termsY += 10.5f
        }
        canvas.drawText("Remark : ${invoice.remark}", left + 5f, termsY + 5f, termsPaint)

        // Amount in Words at Bottom Left
        canvas.drawText(
            ellipsizeText(invoice.amountInWords, blackNormal, totalsLeft - left - 12f),
            left + 5f,
            footerBottom - 6f,
            blackNormal
        )

        // Authorised Signatory Block (Center-right inside left footer)
        val sigX = left + width * 0.50f
        canvas.drawText("For ${settings.businessName}", sigX, gstStripBottom + 44f, blackNormal)
        canvas.drawText("Authorised Signatory", sigX + 10f, footerBottom - 13f, blackNormal)

        // Right Totals Column: SUB TOTAL, DISCOUNT, ROUND OFF, GRAND TOTAL
        val rightValPaint = Paint(blackBold).apply {
            textAlign = Paint.Align.RIGHT
            textSize = 8.6f
        }
        val labelX = totalsLeft + 8f
        val valX = right - 6f
        canvas.drawText("SUB TOTAL", labelX, footerTop + 13f, blackBold)
        canvas.drawText(Money.formatPlainDecimal(invoice.subTotalPaise), valX, footerTop + 13f, rightValPaint)

        canvas.drawText("DISCOUNT", labelX, footerTop + 26f, blackBold)
        canvas.drawText(Money.formatPlainDecimal(invoice.discountTotalPaise), valX, footerTop + 26f, rightValPaint)

        canvas.drawText("ROUND OFF", labelX, footerTop + 39f, blackBold)
        canvas.drawText(Money.formatPlainDecimal(invoice.roundOffPaise), valX, footerTop + 39f, rightValPaint)

        val grandRowTop = footerBottom - 24f
        canvas.drawLine(totalsLeft, grandRowTop, right, grandRowTop, borderPaint)
        val grandLabelPaint = Paint(blackNormal).apply { textSize = 10.5f }
        val grandValPaint = Paint(blackBold).apply {
            textAlign = Paint.Align.RIGHT
            textSize = 11.2f
        }
        canvas.drawText("GRAND TOTAL", labelX, footerBottom - 8f, grandLabelPaint)
        canvas.drawText(Money.formatPlainDecimal(invoice.grandTotalPaise), valX, footerBottom - 8f, grandValPaint)
    }

    fun renderAccountStatementPdf(
        context: Context,
        account: AccountEntity,
        transactions: List<LedgerTransactionEntity>,
        settings: BusinessSettingsEntity
    ): File {
        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val safeName = account.name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
        val file = File(dir, "Statement_${safeName}.pdf")

        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page = document.startPage(pageInfo)
        val canvas = page.canvas

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A56C4")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 15f
        }
        val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 9.5f
        }
        val normalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 8.5f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.8f
        }

        val left = 28f
        val right = PAGE_WIDTH - 28f
        var y = 38f

        canvas.drawText(settings.businessName, left, y, titlePaint)
        y += 14f
        canvas.drawText("${settings.addressLine1}, ${settings.addressLine2}", left, y, normalPaint)
        y += 12f
        canvas.drawText("GSTIN: ${settings.gstin}   |   Phone: ${settings.phone}", left, y, normalPaint)
        y += 14f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 18f

        val typeLabel = if (account.category == AccountCategory.CUSTOMER) "CUSTOMER STATEMENT" else "SUPPLIER STATEMENT"
        canvas.drawText(typeLabel, left, y, boldPaint)
        canvas.drawText("Generated: ${Money.formatDateDdMmYyyy(System.currentTimeMillis())}", right - 130f, y, normalPaint)
        y += 16f
        canvas.drawText("Account: ${account.name}  (${account.phone})", left, y, boldPaint)
        y += 14f
        canvas.drawText("Current Balance: ${Money.formatRupees(account.balancePaise)}", left, y, boldPaint)
        y += 18f

        // Table Header
        val headerBg = Paint().apply { color = Color.parseColor("#EFF6FF") }
        canvas.drawRect(left, y - 12f, right, y + 6f, headerBg)
        canvas.drawText("Date", left + 4f, y, boldPaint)
        canvas.drawText("Type", left + 75f, y, boldPaint)
        canvas.drawText("Mode / Note", left + 160f, y, boldPaint)
        val amtPaint = Paint(boldPaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("Amount", right - 6f, y, amtPaint)
        y += 16f

        val rowAmtPaint = Paint(normalPaint).apply { textAlign = Paint.Align.RIGHT }
        transactions.take(36).forEach { tx ->
            if (y > PAGE_HEIGHT - 45f) return@forEach
            val kind = when (tx.type) {
                TransactionType.CUSTOMER_CREDIT -> "Credit"
                TransactionType.CUSTOMER_PAYMENT -> "Payment"
                TransactionType.SUPPLIER_CREDIT -> "Purchase"
                TransactionType.SUPPLIER_PAYMENT -> "Paid"
                TransactionType.REVERSAL -> "Reversal"
            }
            val note = buildString {
                append(tx.paymentMethod.label)
                if (tx.description.isNotBlank()) append(" - ${tx.description}")
                if (tx.isReversed) append(" [REVERSED]")
            }
            canvas.drawText(Money.formatDateDdMmYyyy(tx.transactionDateMs), left + 4f, y, normalPaint)
            canvas.drawText(kind, left + 75f, y, normalPaint)
            canvas.drawText(ellipsizeText(note, normalPaint, 240f), left + 160f, y, normalPaint)
            canvas.drawText(Money.formatRupees(tx.signedDeltaPaise, showPlus = true), right - 6f, y, rowAmtPaint)
            y += 14f
            canvas.drawLine(left, y - 4f, right, y - 4f, linePaint)
            y += 3f
        }

        document.finishPage(page)
        FileOutputStream(file).use { out -> document.writeTo(out) }
        document.close()
        return file
    }

    fun sharePdf(context: Context, pdfFile: File, title: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun printPdf(context: Context, pdfFile: File, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(pdfFile.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                try {
                    FileInputStream(pdfFile).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    private fun drawQrCode(canvas: Canvas, content: String, bounds: RectF) {
        val matrix = runCatching { QrCodeGenerator.encode(content) }.getOrNull() ?: return
        val quietZone = 2
        val totalModules = matrix.size + quietZone * 2
        val moduleSize = bounds.width() / totalModules
        val bgPaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val fgPaint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        canvas.drawRect(bounds, bgPaint)
        for (y in 0 until matrix.size) {
            for (x in 0 until matrix.size) {
                if (matrix.get(x, y)) {
                    val left = bounds.left + (x + quietZone) * moduleSize
                    val top = bounds.top + (y + quietZone) * moduleSize
                    canvas.drawRect(left, top, left + moduleSize, top + moduleSize, fgPaint)
                }
            }
        }
    }

    private fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
