package com.nhom9.quanlychitieu.model

import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Content-based recommender using TF-IDF item profiles, per-category averaged profiles,
 * and cosine similarity to suggest a transaction category (and common wallet) from a user's
 * own transaction history without requiring cross-user data.
 */
class ContentBasedCategoryRecommender private constructor(
    private val modelsByType: Map<TransactionType, TypeModel>,
    private val zone: TimeZone
) {
    data class Query(
        val type: TransactionType,
        val note: String,
        val amount: Long? = null,
        val occurredAt: Long? = null,
        val sourceWallet: String? = null
    )

    data class CategoryScore(
        val category: String,
        val score: Double,
        val matchedFeatures: List<String>,
        val sampleCount: Int
    )

    data class Recommendation(
        val category: String,
        val confidence: Double,
        val matchedFeatures: List<String>,
        val suggestedWalletId: String?,
        val ranked: List<CategoryScore>
    )

    private data class CategoryProfile(
        val category: String,
        val vector: Map<String, Double>,
        val norm: Double,
        val sampleCount: Int,
        val topWalletId: String?,
        val walletCountsByFeature: Map<String, Map<String, Int>>
    )

    private data class ProfileSpace(
        val idf: Map<String, Double>,
        val profiles: List<CategoryProfile>
    )

    private data class TypeModel(
        val fullSpace: ProfileSpace,
        val contextSpace: ProfileSpace?
    )

    fun recommend(
        query: Query,
        minConfidence: Double = DEFAULT_MIN_CONFIDENCE,
        topK: Int = DEFAULT_TOP_K
    ): Recommendation? {
        if (query.type == TransactionType.TRANSFER) return null
        val model = modelsByType[query.type] ?: return null

        val hasNoteTokens = tokenize(query.note).isNotEmpty()
        val space = if (hasNoteTokens) model.fullSpace else (model.contextSpace ?: return null)
        if (space.profiles.isEmpty()) return null

        val queryRaw = if (hasNoteTokens) {
            extractFeatures(
                note = query.note,
                amount = query.amount,
                occurredAt = query.occurredAt,
                sourceWallet = query.sourceWallet,
                zone = zone
            )
        } else {
            extractContextFeatures(
                amount = query.amount,
                occurredAt = query.occurredAt,
                sourceWallet = query.sourceWallet,
                zone = zone
            )
        }
        if (queryRaw.isEmpty()) return null

        val queryVector = toTfIdfVector(queryRaw, space.idf)
        val queryNorm = l2Norm(queryVector)
        if (queryNorm <= 0.0) return null

        val scored = space.profiles.mapNotNull { profile ->
            if (profile.norm <= 0.0) return@mapNotNull null
            val contributions = mutableListOf<Pair<String, Double>>()
            var dot = 0.0
            for ((feature, qWeight) in queryVector) {
                val pWeight = profile.vector[feature] ?: continue
                val prod = pWeight * qWeight
                if (prod > 0.0) {
                    dot += prod
                    contributions += feature to prod
                }
            }
            if (dot <= 0.0) return@mapNotNull null
            val cosine = (dot / (profile.norm * queryNorm)).coerceIn(0.0, 1.0)
            val matched = contributions
                .sortedByDescending { it.second }
                .map { formatFeatureLabel(it.first) }
                .distinct()
                .take(3)
            CategoryScore(profile.category, cosine, matched, profile.sampleCount)
        }.sortedWith(
            compareByDescending<CategoryScore> { it.score }
                .thenByDescending { it.sampleCount }
                .thenBy { it.category }
        )

        val best = scored.firstOrNull() ?: return null
        if (best.score < minConfidence) return null

        val bestProfile = space.profiles.first { it.category == best.category }
        val suggestedWalletId = pickSuggestedWallet(bestProfile, queryRaw.keys)

        return Recommendation(
            category = best.category,
            confidence = best.score,
            matchedFeatures = best.matchedFeatures,
            suggestedWalletId = suggestedWalletId,
            ranked = scored.take(topK.coerceAtLeast(1))
        )
    }

    private fun pickSuggestedWallet(
        profile: CategoryProfile,
        queryFeatures: Set<String>
    ): String? {
        val textFeatures = queryFeatures.filter { it.startsWith(PREFIX_TOKEN) }
        if (textFeatures.isNotEmpty()) {
            val walletVotes = mutableMapOf<String, Int>()
            for (feature in textFeatures) {
                val counts = profile.walletCountsByFeature[feature] ?: continue
                for ((walletId, count) in counts) {
                    walletVotes[walletId] = (walletVotes[walletId] ?: 0) + count
                }
            }
            walletVotes.maxByOrNull { it.value }?.key?.let { return it }
        }
        return profile.topWalletId
    }

    companion object {
        const val DEFAULT_MIN_CONFIDENCE = 0.12
        const val AMOUNT_ONLY_MIN_CONFIDENCE = 0.18
        const val DEFAULT_TOP_K = 3

        private const val PREFIX_TOKEN = "tok:"
        private const val PREFIX_TIME = "ctx_time:"
        private const val PREFIX_AMOUNT = "ctx_amt:"
        private const val PREFIX_EXACT_AMOUNT = "ctx_amt_exact:"
        private const val PREFIX_WALLET = "ctx_wallet:"

        private val marksRegex = Regex("\\p{M}+")
        private val separatorRegex = Regex("[^a-z0-9]+")
        private val pureDigitsRegex = Regex("[0-9]+")

        private val stopWords = setOf(
            "va", "cua", "cho", "la", "nay", "kia", "do", "bi", "duoc", "voi", "tai",
            "o", "tu", "den", "trong", "ngoai", "the", "and", "for", "with", "at", "in"
        )

        fun empty(zone: TimeZone = TimeZone.getDefault()): ContentBasedCategoryRecommender =
            ContentBasedCategoryRecommender(emptyMap(), zone)

        fun fromTransactions(
            transactions: List<SavedTransaction>,
            zone: TimeZone = TimeZone.getDefault()
        ): ContentBasedCategoryRecommender {
            val models = mutableMapOf<TransactionType, TypeModel>()
            for (type in listOf(TransactionType.EXPENSE, TransactionType.INCOME)) {
                val rows = transactions.filter {
                    it.type == type && it.category.isNotBlank()
                }
                if (rows.isEmpty()) continue
                buildTypeModel(rows, zone)?.let { models[type] = it }
            }
            return ContentBasedCategoryRecommender(models, zone)
        }

        private fun buildTypeModel(
            rows: List<SavedTransaction>,
            zone: TimeZone
        ): TypeModel? {
            val fullItems = rows.mapNotNull { row ->
                val features = extractFeatures(
                    note = row.note,
                    amount = row.amount,
                    occurredAt = row.occurredAt,
                    sourceWallet = row.sourceWallet,
                    zone = zone
                )
                if (features.isEmpty()) null else row to features
            }
            val fullSpace = buildProfileSpace(fullItems) ?: return null

            val contextItems = rows.mapNotNull { row ->
                val features = extractContextFeatures(
                    amount = row.amount,
                    occurredAt = row.occurredAt,
                    sourceWallet = row.sourceWallet,
                    zone = zone
                )
                if (features.isEmpty()) null else row to features
            }
            val contextSpace = buildProfileSpace(contextItems)
            return TypeModel(fullSpace, contextSpace)
        }

        private fun buildProfileSpace(
            itemFeatures: List<Pair<SavedTransaction, Map<String, Double>>>
        ): ProfileSpace? {
            if (itemFeatures.isEmpty()) return null

            val totalDocs = itemFeatures.size.toDouble()
            val docFreq = mutableMapOf<String, Int>()
            for ((_, features) in itemFeatures) {
                for (feature in features.keys) {
                    docFreq[feature] = (docFreq[feature] ?: 0) + 1
                }
            }
            val idf = docFreq.mapValues { (_, df) ->
                ln((totalDocs + 1.0) / (df + 1.0)) + 1.0
            }

            val grouped = itemFeatures.groupBy { it.first.category.trim() }
            val profiles = grouped.mapNotNull { (category, group) ->
                val sumVector = mutableMapOf<String, Double>()
                val walletCounts = mutableMapOf<String, Int>()
                val walletCountsByFeature = mutableMapOf<String, MutableMap<String, Int>>()

                for ((tx, raw) in group) {
                    val unitItem = normalizeL2(toTfIdfVector(raw, idf))
                    for ((feature, weight) in unitItem) {
                        sumVector[feature] = (sumVector[feature] ?: 0.0) + weight
                    }
                    if (tx.sourceWallet.isNotBlank()) {
                        walletCounts[tx.sourceWallet] = (walletCounts[tx.sourceWallet] ?: 0) + 1
                        for (feature in raw.keys) {
                            if (feature.startsWith(PREFIX_TOKEN)) {
                                val map = walletCountsByFeature.getOrPut(feature) { mutableMapOf() }
                                map[tx.sourceWallet] = (map[tx.sourceWallet] ?: 0) + 1
                            }
                        }
                    }
                }

                val count = group.size.toDouble()
                val meanVector = sumVector.mapValues { (_, total) -> total / count }
                val norm = l2Norm(meanVector)
                if (norm <= 0.0) return@mapNotNull null

                CategoryProfile(
                    category = category,
                    vector = meanVector,
                    norm = norm,
                    sampleCount = group.size,
                    topWalletId = walletCounts.maxByOrNull { it.value }?.key,
                    walletCountsByFeature = walletCountsByFeature
                )
            }
            return if (profiles.isEmpty()) null else ProfileSpace(idf, profiles)
        }

        internal fun extractFeatures(
            note: String,
            amount: Long?,
            occurredAt: Long?,
            sourceWallet: String?,
            zone: TimeZone = TimeZone.getDefault()
        ): Map<String, Double> {
            val features = mutableMapOf<String, Double>()
            val tokens = tokenize(note)
            for (token in tokens) {
                val key = "$PREFIX_TOKEN$token"
                features[key] = (features[key] ?: 0.0) + 1.0
            }
            for (i in 0 until tokens.size - 1) {
                val bigram = "${PREFIX_TOKEN}${tokens[i]}_${tokens[i + 1]}"
                features[bigram] = (features[bigram] ?: 0.0) + 1.2
            }
            features.putAll(extractContextFeatures(amount, occurredAt, sourceWallet, zone))
            return features
        }

        internal fun extractContextFeatures(
            amount: Long?,
            occurredAt: Long?,
            sourceWallet: String?,
            zone: TimeZone = TimeZone.getDefault()
        ): Map<String, Double> {
            val features = mutableMapOf<String, Double>()
            if (occurredAt != null && occurredAt > 0L) {
                val cal = Calendar.getInstance(zone).apply { timeInMillis = occurredAt }
                val timeBucket = when (cal.get(Calendar.HOUR_OF_DAY)) {
                    in 5..10 -> "morning"
                    in 11..13 -> "noon"
                    in 14..17 -> "afternoon"
                    in 18..21 -> "evening"
                    else -> "night"
                }
                features["$PREFIX_TIME$timeBucket"] = 0.35
            }

            if (amount != null && amount > 0L) {
                val amountBucket = when {
                    amount < 30_000L -> "under_30k"
                    amount < 70_000L -> "30k_70k"
                    amount < 150_000L -> "70k_150k"
                    amount < 300_000L -> "150k_300k"
                    amount < 700_000L -> "300k_700k"
                    amount < 2_000_000L -> "700k_2m"
                    amount < 10_000_000L -> "2m_10m"
                    else -> "over_10m"
                }
                features["$PREFIX_AMOUNT$amountBucket"] = 0.50
                features["$PREFIX_EXACT_AMOUNT$amount"] = 0.75
            }

            if (!sourceWallet.isNullOrBlank()) {
                features["$PREFIX_WALLET$sourceWallet"] = 0.25
            }
            return features
        }

        internal fun tokenize(text: String): List<String> {
            val normalized = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .replace(marksRegex, "")
                .replace('đ', 'd')
            return normalized.split(separatorRegex)
                .map { it.trim() }
                .filter { token ->
                    token.length >= 2 &&
                        !pureDigitsRegex.matches(token) &&
                        token !in stopWords
                }
        }

        private fun toTfIdfVector(
            tf: Map<String, Double>,
            idf: Map<String, Double>
        ): Map<String, Double> {
            val result = mutableMapOf<String, Double>()
            for ((feature, freq) in tf) {
                val idfWeight = idf[feature] ?: continue
                val value = freq * idfWeight
                if (value > 0.0) result[feature] = value
            }
            return result
        }

        private fun l2Norm(vector: Map<String, Double>): Double {
            var sumSq = 0.0
            for (value in vector.values) {
                sumSq += value * value
            }
            return sqrt(sumSq)
        }

        private fun normalizeL2(vector: Map<String, Double>): Map<String, Double> {
            val norm = l2Norm(vector)
            if (norm <= 0.0) return emptyMap()
            return vector.mapValues { (_, value) -> value / norm }
        }

        private fun formatFeatureLabel(feature: String): String = when {
            feature.startsWith(PREFIX_TOKEN) ->
                feature.removePrefix(PREFIX_TOKEN).replace('_', ' ')
            feature.startsWith(PREFIX_TIME) -> when (feature.removePrefix(PREFIX_TIME)) {
                "morning" -> "buổi sáng"
                "noon" -> "buổi trưa"
                "afternoon" -> "buổi chiều"
                "evening" -> "buổi tối"
                else -> "ban đêm"
            }
            feature.startsWith(PREFIX_EXACT_AMOUNT) -> {
                val raw = feature.removePrefix(PREFIX_EXACT_AMOUNT).toLongOrNull()
                if (raw != null) "${VndAmount.format(raw)}đ" else feature
            }
            feature.startsWith(PREFIX_AMOUNT) -> when (feature.removePrefix(PREFIX_AMOUNT)) {
                "under_30k" -> "< 30k"
                "30k_70k" -> "30k–70k"
                "70k_150k" -> "70k–150k"
                "150k_300k" -> "150k–300k"
                "300k_700k" -> "300k–700k"
                "700k_2m" -> "700k–2tr"
                "2m_10m" -> "2tr–10tr"
                else -> ">= 10tr"
            }
            feature.startsWith(PREFIX_WALLET) ->
                "ví ${feature.removePrefix(PREFIX_WALLET)}"
            else -> feature
        }
    }
}
