package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.model.InputAmountParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputAmountParserTest {
    @Test
    fun recognizesVietnameseVoiceAmounts() {
        assertEquals(50_000L, InputAmountParser.fromSpeech("Ăn sáng 50 nghìn"))
        assertEquals(50_000L, InputAmountParser.fromSpeech("Cà phê 50k"))
        assertEquals(1_500_000L, InputAmountParser.fromSpeech("Trả tiền nhà 1,5 triệu"))
        assertEquals(50_000L, InputAmountParser.fromSpeech("50000"))
        assertEquals(50_000L, InputAmountParser.fromSpeech("Mua cà phê 50000."))
        assertEquals(50_000L, InputAmountParser.fromSpeech("Tiền điện 50.000 đồng"))
    }

    @Test
    fun ignoresReferenceNumbersAndAmbiguousSpeech() {
        assertNull(InputAmountParser.fromSpeech("Mã hóa đơn 50000"))
        assertNull(InputAmountParser.fromSpeech("Mua hàng mã hóa đơn 50000"))
        assertNull(InputAmountParser.fromSpeech("Thanh toán ngày 29/11/2026"))
        assertNull(InputAmountParser.fromSpeech("50k hoặc 65k"))
        assertNull(InputAmountParser.fromSpeech("-50k"))
        assertNull(InputAmountParser.fromSpeech("999999999999999999999 triệu"))
    }

    @Test
    fun prefersPaymentDueToReceiptSubtotalsAndChange() {
        val receipt = """
            HÓA ĐƠN 85201
            Ngày 29/11/2026
            Tạm tính: 100.000
            Thành tiền: 110.000
            Tổng thanh toán (VNĐ): 115.000
            Tiền khách đưa: 200.000
            Tiền thừa: 85.000
        """.trimIndent()

        assertEquals(115_000L, InputAmountParser.fromReceipt(receipt))
    }

    @Test
    fun readsReceiptTotalOnSameOrFollowingLine() {
        assertEquals(55_000L, InputAmountParser.fromReceipt("TỔNG CỘNG\n55 000 ₫"))
        assertEquals(48_000L, InputAmountParser.fromReceipt("AMOUNT DUE: VND 48,000.00"))
        assertEquals(75_000L, InputAmountParser.fromReceipt("Thành tiền: 75.000đ"))
        assertEquals(75_000L, InputAmountParser.fromReceipt("Tổng: 75000"))
    }

    @Test
    fun doesNotUseUnlabeledOrConflictingReceiptNumbers() {
        assertNull(InputAmountParser.fromReceipt("Hóa đơn 68500\nTổng số lượng: 2\nThuế: 10.000"))
        assertNull(InputAmountParser.fromReceipt("Tổng cộng: 100.000\nTổng cộng: 120.000"))
        assertNull(InputAmountParser.fromReceipt("TOTAL: 29/11/2026"))
        assertNull(InputAmountParser.fromReceipt("TOTAL: 1000.25"))
    }
}
