package com.example.domain.model

import java.math.BigDecimal
import java.math.RoundingMode

data class InvoiceLineInput(
    val productName: String,
    val packSize: String,
    val hsnCode: String,
    val batchNo: String,
    val expiryText: String,
    val quantity: Int,
    val mrpPaise: Long,
    val discountBps: Int,
    val sgstBps: Int,
    val cgstBps: Int
)

data class ComputedInvoiceLine(
    val serialNo: Int,
    val productName: String,
    val packSize: String,
    val hsnCode: String,
    val batchNo: String,
    val expiryText: String,
    val quantity: Int,
    val mrpPaise: Long,
    val discountBps: Int,
    val sgstBps: Int,
    val cgstBps: Int,
    val grossPaise: Long,
    val discountPaise: Long,
    val netAmountPaise: Long,
    val taxablePaise: Long,
    val sgstPaise: Long,
    val cgstPaise: Long
)

data class GstSlabSummary(
    val sgstBps: Int,
    val cgstBps: Int,
    val taxablePaise: Long,
    val sgstPaise: Long,
    val cgstPaise: Long
)

data class ComputedInvoice(
    val lines: List<ComputedInvoiceLine>,
    val subTotalPaise: Long,
    val discountTotalPaise: Long,
    val exactNetTotalPaise: Long,
    val taxableTotalPaise: Long,
    val sgstTotalPaise: Long,
    val cgstTotalPaise: Long,
    val roundOffPaise: Long,
    val grandTotalPaise: Long,
    val amountInWords: String,
    val gstSlabs: List<GstSlabSummary>
)

/**
 * Exact GST-inclusive MRP invoice engine verified against Happy Pharmacy invoice A023930:
 * - Gross = Qty * MRP
 * - Discount = roundHalfUp(Gross * discountBps / 10000)
 * - Net Amount (GST-inclusive) = Gross - Discount
 * - Taxable Value = Net / (1 + (SGST + CGST) / 10000)
 * - SGST = roundHalfUp(Taxable * sgstBps / 10000), CGST = roundHalfUp(Taxable * cgstBps / 10000)
 * - Grand Total = nearest Rupee (multiple of 100 paise) of sum(Net Amount)
 * - Round Off = Grand Total - sum(Net Amount)
 *
 * Uses BigDecimal with RoundingMode.HALF_UP — zero floating-point arithmetic.
 */
object InvoiceCalculator {

    private val TEN_THOUSAND = BigDecimal(10_000)
    private val ONE_HUNDRED = BigDecimal(100)

    fun calculate(inputs: List<InvoiceLineInput>): ComputedInvoice {
        val computedLines = inputs.mapIndexed { index, input ->
            require(input.quantity > 0) { "Quantity must be positive" }
            require(input.mrpPaise >= 0L) { "MRP cannot be negative" }
            require(input.discountBps in 0..10_000) { "Discount must be between 0% and 100%" }
            require(input.sgstBps >= 0 && input.cgstBps >= 0) { "GST rates cannot be negative" }

            val grossPaise = input.quantity.toLong() * input.mrpPaise
            val grossBd = BigDecimal.valueOf(grossPaise)

            val discountPaise = grossBd
                .multiply(BigDecimal.valueOf(input.discountBps.toLong()))
                .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
                .longValueExact()

            val netAmountPaise = grossPaise - discountPaise
            val totalTaxBps = input.sgstBps + input.cgstBps

            val (taxablePaise, sgstPaise, cgstPaise) = if (totalTaxBps == 0 || netAmountPaise == 0L) {
                Triple(netAmountPaise, 0L, 0L)
            } else {
                val netBd = BigDecimal.valueOf(netAmountPaise)
                val divisor = BigDecimal.ONE.add(
                    BigDecimal.valueOf(totalTaxBps.toLong()).divide(TEN_THOUSAND, 6, RoundingMode.HALF_UP)
                )
                val exactTaxable = netBd.divide(divisor, 4, RoundingMode.HALF_UP)
                val sgst = exactTaxable
                    .multiply(BigDecimal.valueOf(input.sgstBps.toLong()))
                    .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
                    .longValueExact()
                val cgst = exactTaxable
                    .multiply(BigDecimal.valueOf(input.cgstBps.toLong()))
                    .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
                    .longValueExact()
                // Keep exact accounting identity: taxable + sgst + cgst == netAmount
                val taxable = netAmountPaise - sgst - cgst
                Triple(taxable, sgst, cgst)
            }

            ComputedInvoiceLine(
                serialNo = index + 1,
                productName = input.productName.trim(),
                packSize = input.packSize.trim(),
                hsnCode = input.hsnCode.trim(),
                batchNo = input.batchNo.trim(),
                expiryText = input.expiryText.trim(),
                quantity = input.quantity,
                mrpPaise = input.mrpPaise,
                discountBps = input.discountBps,
                sgstBps = input.sgstBps,
                cgstBps = input.cgstBps,
                grossPaise = grossPaise,
                discountPaise = discountPaise,
                netAmountPaise = netAmountPaise,
                taxablePaise = taxablePaise,
                sgstPaise = sgstPaise,
                cgstPaise = cgstPaise
            )
        }

        val subTotalPaise = computedLines.sumOf { it.grossPaise }
        val discountTotalPaise = computedLines.sumOf { it.discountPaise }
        val exactNetTotalPaise = computedLines.sumOf { it.netAmountPaise }
        val taxableTotalPaise = computedLines.sumOf { it.taxablePaise }
        val sgstTotalPaise = computedLines.sumOf { it.sgstPaise }
        val cgstTotalPaise = computedLines.sumOf { it.cgstPaise }

        val grandTotalRupees = BigDecimal.valueOf(exactNetTotalPaise)
            .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP)
            .longValueExact()
        val grandTotalPaise = grandTotalRupees * 100L
        val roundOffPaise = grandTotalPaise - exactNetTotalPaise

        val gstSlabs = computedLines
            .filter { it.sgstBps > 0 || it.cgstBps > 0 }
            .groupBy { it.sgstBps to it.cgstBps }
            .entries
            .sortedBy { it.key.first + it.key.second }
            .map { (rates, groupLines) ->
                GstSlabSummary(
                    sgstBps = rates.first,
                    cgstBps = rates.second,
                    taxablePaise = groupLines.sumOf { it.taxablePaise },
                    sgstPaise = groupLines.sumOf { it.sgstPaise },
                    cgstPaise = groupLines.sumOf { it.cgstPaise }
                )
            }

        return ComputedInvoice(
            lines = computedLines,
            subTotalPaise = subTotalPaise,
            discountTotalPaise = discountTotalPaise,
            exactNetTotalPaise = exactNetTotalPaise,
            taxableTotalPaise = taxableTotalPaise,
            sgstTotalPaise = sgstTotalPaise,
            cgstTotalPaise = cgstTotalPaise,
            roundOffPaise = roundOffPaise,
            grandTotalPaise = grandTotalPaise,
            amountInWords = Money.toIndianRupeesWords(grandTotalPaise),
            gstSlabs = gstSlabs
        )
    }

    /** Formats the invoice GST strip exactly like Happy Pharmacy's bill. */
    fun formatGstSummaryLine(slabs: List<GstSlabSummary>, greeting: String): String {
        if (slabs.isEmpty()) return "** $greeting **"
        val parts = slabs.joinToString("; ") { slab ->
            val taxable = Money.formatPlainDecimal(slab.taxablePaise)
            val sRate = Money.formatBpsCompact(slab.sgstBps)
            val cRate = Money.formatBpsCompact(slab.cgstBps)
            val sAmt = Money.formatPlainDecimal(slab.sgstPaise)
            val cAmt = Money.formatPlainDecimal(slab.cgstPaise)
            "GST $taxable*$sRate+$cRate%=${sAmt}SGST+${cAmt}CGST"
        }
        return "$parts, ** $greeting **"
    }
}
