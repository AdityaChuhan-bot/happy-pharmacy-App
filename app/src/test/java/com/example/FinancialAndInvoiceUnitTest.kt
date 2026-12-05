package com.example

import com.example.domain.billing.QrCodeGenerator
import com.example.domain.model.InvoiceCalculator
import com.example.domain.model.InvoiceLineInput
import com.example.domain.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinancialAndInvoiceUnitTest {

    @Test
    fun `money parses and formats integer paise without floating point drift`() {
        assertEquals(123750L, Money.parseRupeesToPaise("1237.50"))
        assertEquals(105200L, Money.parseRupeesToPaise("1,052"))
        assertEquals(50L, Money.parseRupeesToPaise("0.5"))
        assertNull(Money.parseRupeesToPaise("12.345"))
        assertNull(Money.parseRupeesToPaise("-10"))

        assertEquals("₹1,052.00", Money.formatRupees(105200L))
        assertEquals("₹12,34,567.89", Money.formatRupees(123456789L))
        assertEquals("Rs. One Thousand and Fifty Two only", Money.toIndianRupeesWords(105200L))
        assertEquals("Rs. One Lakh Twenty Three Thousand Four Hundred and Fifty Six only", Money.toIndianRupeesWords(12345600L))
    }

    @Test
    fun `invoice calculator matches uploaded Happy Pharmacy invoice A023930 down to the paisa`() {
        val computed = InvoiceCalculator.calculate(
            listOf(
                InvoiceLineInput(
                    productName = "DIRON 500 INJ",
                    packSize = "10ML",
                    hsnCode = "300490",
                    batchNo = "2325239A",
                    expiryText = "8/27",
                    quantity = 1,
                    mrpPaise = 123750L,
                    discountBps = 1500,
                    sgstBps = 250,
                    cgstBps = 250
                )
            )
        )

        val line = computed.lines.single()
        assertEquals(123750L, computed.subTotalPaise)       // 1237.50
        assertEquals(18563L, computed.discountTotalPaise)    // 185.63
        assertEquals(105187L, line.netAmountPaise)           // 1051.87
        assertEquals(100179L, computed.taxableTotalPaise)    // 1001.79
        assertEquals(2504L, computed.sgstTotalPaise)         // 25.04
        assertEquals(2504L, computed.cgstTotalPaise)         // 25.04
        assertEquals(13L, computed.roundOffPaise)            // 0.13
        assertEquals(105200L, computed.grandTotalPaise)      // 1052.00
        assertEquals("Rs. One Thousand and Fifty Two only", computed.amountInWords)

        val gstLine = InvoiceCalculator.formatGstSummaryLine(computed.gstSlabs, "GET WELL SOON")
        assertEquals("GST 1001.79*2.5+2.5%=25.04SGST+25.04CGST, ** GET WELL SOON **", gstLine)
    }

    @Test
    fun `qr code generator encodes UPI payment URI into valid square matrix`() {
        val uri = "upi://pay?pa=8595323537@upi&pn=HAPPY+PHARMACY&am=1052.00&cu=INR&tn=Invoice+A023930"
        val qr = QrCodeGenerator.encode(uri)
        assertTrue(qr.size >= 29)
        assertTrue(qr.get(0, 0))
        assertFalse(qr.get(1, 1))
        assertTrue(qr.get(3, 3))
    }
}
