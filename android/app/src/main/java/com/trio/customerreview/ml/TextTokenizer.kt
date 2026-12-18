package com.trio.customerreview.ml

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tokenizer WordPiece standar BERT.
 *
 * Dipakai hanya lewat paket `ml/` supaya tidak ada dependensi
 * langsung dari UI ke detail tokenisasi.
 *
 * - Konstruktor tidak memuat vocab (lazy) supaya Hilt tidak crash
 *   saat dependency graph dibuat jika vocab hilang.
 * - [isReady] untuk cek kesiapan tanpa exception.
 * - [encode] memuat vocab saat pertama kali dipanggil.
 */
@Singleton
class TextTokenizer
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val vocabFileName = "vocab.txt"
    private val defaultMaxLength = 128

    private val vocab: Map<String, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        loadVocabulary()
    }

    private val unkToken = "[UNK]"
    private val clsToken = "[CLS]"
    private val sepToken = "[SEP]"
    private val padToken = "[PAD]"

    private val unkId: Int by lazy { vocab[unkToken] ?: error("Token [UNK] tidak ditemukan di vocab.txt") }
    private val clsId: Int by lazy { vocab[clsToken] ?: error("Token [CLS] tidak ditemukan di vocab.txt") }
    private val sepId: Int by lazy { vocab[sepToken] ?: error("Token [SEP] tidak ditemukan di vocab.txt") }
    private val padId: Int by lazy { vocab[padToken] ?: error("Token [PAD] tidak ditemukan di vocab.txt") }

    /**
     * Cek apakah tokenizer bisa dimuat (vocab tersedia & valid).
     *
     * Dipakai oleh UI untuk readiness tanpa exception.
     */
    fun isReady(): Boolean = try {
        vocab
        true
    } catch (_: Exception) {
        false
    }

    /**
     * Hasil tokenisasi yang langsung bisa diberikan ke adapter inferensi.
     */
    data class EncodedInput(
        val inputIds: LongArray,
        val attentionMask: LongArray,
        val tokenTypeIds: LongArray,
    )

    /**
     * Tokenisasi satu review menjadi input untuk IndoBERT.
     *
     * @param text Teks yang akan ditokenisasi.
     * @param maxLength Panjang sekuens dari metadata model.
     *   Nilai ini yang menentukan ukuran buffer, bukan angka hardcode.
     */
    fun encode(
        text: String,
        maxLength: Int = defaultMaxLength,
    ): EncodedInput {
        val safeMaxLength = maxLength.coerceAtLeast(MIN_SEQUENCE_LENGTH)

        val normalizedText = normalizeText(text)

        val basicTokens = basicTokenize(normalizedText)

        val wordPieceTokens = mutableListOf<String>()

        for (token in basicTokens) {
            wordPieceTokens.addAll(wordPieceTokenize(token))
        }

        // Sisakan ruang untuk [CLS] dan [SEP]
        val availableTokens = safeMaxLength - 2

        val finalTokens =
            if (wordPieceTokens.size > availableTokens) {
                wordPieceTokens.take(availableTokens)
            } else {
                wordPieceTokens
            }

        val tokenIds = mutableListOf<Long>()

        tokenIds.add(clsId.toLong())

        for (token in finalTokens) {
            tokenIds.add(
                vocab[token]?.toLong() ?: unkId.toLong(),
            )
        }

        tokenIds.add(sepId.toLong())

        val attentionMask = MutableList(tokenIds.size) { 1L }

        while (tokenIds.size < safeMaxLength) {
            tokenIds.add(padId.toLong())
            attentionMask.add(0L)
        }

        // BERT single sentence => semuanya segment 0
        val tokenTypeIds = LongArray(safeMaxLength) { 0L }

        return EncodedInput(
            inputIds = tokenIds.toLongArray(),
            attentionMask = attentionMask.toLongArray(),
            tokenTypeIds = tokenTypeIds,
        )
    }

    /**
     * Load vocab.txt. Format: token pada baris 0, token pada baris 1, dst.
     */
    private fun loadVocabulary(): Map<String, Int> {
        val result = HashMap<String, Int>()

        context.assets
            .open(vocabFileName)
            .bufferedReader(StandardCharsets.UTF_8)
            .useLines { lines ->
                lines.forEachIndexed { index, token ->
                    result[token] = index
                }
            }

        require(result.isNotEmpty()) {
            "vocab.txt kosong atau tidak ditemukan"
        }

        return result
    }

    /**
     * Normalisasi teks dasar. Model IndoBERT memakai tokenizer BERT lowercase.
     */
    private fun normalizeText(text: String): String = text
        .replace('\u0000', ' ')
        .replace('\uFFFD', ' ')
        .lowercase(Locale.ROOT)
        .trim()

    /**
     * Basic tokenization: pisahkan whitespace dan punctuation.
     */
    private fun basicTokenize(text: String): List<String> {
        val tokens = mutableListOf<String>()
        var currentToken = StringBuilder()

        fun flushCurrentToken() {
            if (currentToken.isNotEmpty()) {
                tokens.add(currentToken.toString())
                currentToken = StringBuilder()
            }
        }

        for (char in text) {
            when {
                char.isWhitespace() -> {
                    flushCurrentToken()
                }

                isPunctuation(char) -> {
                    flushCurrentToken()
                    tokens.add(char.toString())
                }

                else -> {
                    currentToken.append(char)
                }
            }
        }

        flushCurrentToken()

        return tokens
    }

    /**
     * WordPiece tokenizer standar BERT.
     */
    private fun wordPieceTokenize(token: String): List<String> {
        if (token.isEmpty()) {
            return emptyList()
        }

        if (vocab.containsKey(token)) {
            return listOf(token)
        }

        val chars = token.toCharArray()
        val subTokens = mutableListOf<String>()

        var start = 0
        var isBad = false

        while (start < chars.size) {
            var end = chars.size
            var currentSubToken: String? = null

            while (start < end) {
                val substring = chars.concatToString(start, end)

                val candidate =
                    if (start > 0) {
                        "##$substring"
                    } else {
                        substring
                    }

                if (vocab.containsKey(candidate)) {
                    currentSubToken = candidate
                    break
                }

                end--
            }

            if (currentSubToken == null) {
                isBad = true
                break
            }

            subTokens.add(currentSubToken)
            start += currentSubToken.length - if (start > 0) 2 else 0
        }

        if (isBad) {
            return listOf(unkToken)
        }

        return subTokens
    }

    private fun isPunctuation(ch: Char): Boolean = !ch.isLetterOrDigit() && !ch.isWhitespace()

    companion object {
        private const val MIN_SEQUENCE_LENGTH = 2
    }
}
