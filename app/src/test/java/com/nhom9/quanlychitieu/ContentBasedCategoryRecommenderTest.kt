package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.data.DebugSampleTransactions
import com.nhom9.quanlychitieu.model.ContentBasedCategoryRecommender
import com.nhom9.quanlychitieu.model.ContentBasedCategoryRecommender.Query
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.model.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentBasedCategoryRecommenderTest {

    private val recommender = ContentBasedCategoryRecommender.fromTransactions(
        MockTransactionDataset.trainingTransactions(),
        MockTransactionDataset.zone
    )

    @Test
    fun recommendsExpenseCategoryFromVietnameseNoteWithoutDiacritics() {
        val result = recommender.recommend(
            Query(
                type = TransactionType.EXPENSE,
                note = "ca phe sua da buoi sang",
                amount = 45_000L,
                occurredAt = MockTransactionDataset.at(2026, 11, 29, 8, 10)
            )
        )

        assertNotNull(result)
        assertEquals("Ăn uống", result!!.category)
        assertTrue("Expected cosine > 0.25, was ${result.confidence}", result.confidence > 0.25)
        val runnerUpScore = result.ranked.getOrNull(1)?.score ?: 0.0
        assertTrue(result.confidence > runnerUpScore)
        assertTrue(
            "Expected 'ca phe' in matchedFeatures=${result.matchedFeatures}",
            result.matchedFeatures.any { it.contains("ca phe") }
        )
    }

    @Test
    fun recommendsIncomeCategoryIndependentlyOfExpenseHistory() {
        val result = recommender.recommend(
            Query(
                type = TransactionType.INCOME,
                note = "Thưởng hiệu suất dự án cuối năm",
                amount = 5_000_000L,
                occurredAt = MockTransactionDataset.at(2026, 11, 29, 16, 0)
            )
        )

        assertNotNull(result)
        assertEquals("Thưởng", result!!.category)
        assertEquals("Techcombank", result.suggestedWalletId)
    }

    @Test
    fun suggestsMostFrequentWalletForMatchedCategoryAndKeywords() {
        val fuelResult = recommender.recommend(
            Query(
                type = TransactionType.EXPENSE,
                note = "Đổ xăng xe máy",
                amount = 70_000L
            )
        )
        val billResult = recommender.recommend(
            Query(
                type = TransactionType.EXPENSE,
                note = "Đóng tiền điện EVN",
                amount = 600_000L
            )
        )

        assertEquals("Di chuyển", fuelResult?.category)
        assertEquals("Tiền mặt", fuelResult?.suggestedWalletId)
        assertEquals("Hóa đơn", billResult?.category)
        assertEquals("Techcombank", billResult?.suggestedWalletId)
    }

    @Test
    fun ignoresTransfersEmptyHistoryAndUnknownQueries() {
        assertNull(
            recommender.recommend(
                Query(TransactionType.TRANSFER, "Nạp tiền vào ví MoMo", 500_000L)
            )
        )
        assertNull(
            ContentBasedCategoryRecommender.empty().recommend(
                Query(TransactionType.EXPENSE, "Cà phê sáng", 40_000L)
            )
        )
        assertNull(
            recommender.recommend(
                Query(TransactionType.EXPENSE, "xyzabc khong ton tai")
            )
        )
    }

    @Test
    fun evaluatesPrecisionAt1AndPrecisionAt3OnMockHoldoutDataset() {
        val holdouts = MockTransactionDataset.holdoutCases()
        var top1Hits = 0
        var top3Hits = 0

        for (case in holdouts) {
            val prediction = recommender.recommend(
                Query(
                    type = case.type,
                    note = case.note,
                    amount = case.amount,
                    occurredAt = case.occurredAt
                ),
                minConfidence = 0.05,
                topK = 3
            )
            assertNotNull("Expected prediction for '${case.note}'", prediction)
            if (prediction!!.category == case.expectedCategory) {
                top1Hits++
            }
            if (prediction.ranked.any { it.category == case.expectedCategory }) {
                top3Hits++
            }
            if (case.expectedWallet != null && prediction.category == case.expectedCategory) {
                assertEquals(
                    "Unexpected wallet suggestion for '${case.note}'",
                    case.expectedWallet,
                    prediction.suggestedWalletId
                )
            }
        }

        val precisionAt1 = top1Hits.toDouble() / holdouts.size
        val precisionAt3 = top3Hits.toDouble() / holdouts.size
        assertTrue("Precision@1 was $precisionAt1 ($top1Hits/${holdouts.size})", precisionAt1 >= 0.85)
        assertTrue("Precision@3 was $precisionAt3 ($top3Hits/${holdouts.size})", precisionAt3 >= 0.95)
    }

    @Test
    fun debugSampleTransactionsBuildCleanlyAndSupportUnaccentedQueries() {
        val wallets = listOf(
            Wallet(id = "cash", name = "Tiền mặt"),
            Wallet(id = "bank", name = "Ngân hàng"),
            Wallet(id = "momo", name = "Ví MoMo")
        )
        val samples = DebugSampleTransactions.build(wallets, zone = MockTransactionDataset.zone)
        assertEquals(43, samples.size)

        val debugRecommender = ContentBasedCategoryRecommender.fromTransactions(samples, MockTransactionDataset.zone)
        assertEquals("Di chuyển", debugRecommender.recommend(Query(TransactionType.EXPENSE, "do xang xe may"))?.category)
        assertEquals("Hóa đơn", debugRecommender.recommend(Query(TransactionType.EXPENSE, "dong tien dien"))?.category)
        assertEquals("Giải trí", debugRecommender.recommend(Query(TransactionType.EXPENSE, "xem phim cgv"))?.category)
    }

    @Test
    fun recommendsCategoryFromAmountEvenWithoutNote() {
        val rent = recommender.recommend(
            Query(TransactionType.EXPENSE, note = "", amount = 4_200_000L),
            minConfidence = ContentBasedCategoryRecommender.AMOUNT_ONLY_MIN_CONFIDENCE
        )
        val spotify = recommender.recommend(
            Query(TransactionType.EXPENSE, note = "", amount = 59_000L),
            minConfidence = ContentBasedCategoryRecommender.AMOUNT_ONLY_MIN_CONFIDENCE
        )
        val salary = recommender.recommend(
            Query(TransactionType.INCOME, note = "", amount = 22_000_000L),
            minConfidence = ContentBasedCategoryRecommender.AMOUNT_ONLY_MIN_CONFIDENCE
        )
        val morningCoffee = recommender.recommend(
            Query(
                type = TransactionType.EXPENSE,
                note = "",
                amount = 45_000L,
                occurredAt = MockTransactionDataset.at(2026, 11, 29, 8, 15)
            ),
            minConfidence = ContentBasedCategoryRecommender.AMOUNT_ONLY_MIN_CONFIDENCE
        )

        assertEquals("Hóa đơn", rent?.category)
        assertTrue(rent?.matchedFeatures?.any { it.contains("4.200.000") } == true)
        assertEquals("Giải trí", spotify?.category)
        assertEquals("Lương", salary?.category)
        assertEquals("Ăn uống", morningCoffee?.category)
    }
}
