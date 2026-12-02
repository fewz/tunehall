package app.musicplayer.core.lyrics

import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer

/** Japanese detection and character classes used by [Romanizer]. */
object Romaji {
    /** True if the lyrics have a few kana in them. Kanji alone could be Chinese, so it doesn't count. */
    fun isJapanese(lyrics: Lyrics): Boolean {
        var kana = 0
        for (line in lyrics.lines) {
            for (c in line.text) if (isKana(c) && ++kana >= 3) return true
        }
        return false
    }

    fun isKana(c: Char): Boolean = c in 'ぁ'..'ゖ' || c in 'ァ'..'ヺ'

    fun isKanji(c: Char): Boolean =
        c in '一'..'鿿' || c in '㐀'..'䶿' || c in '豈'..'﫿' || c == '々' || c == '〆'

    /** Characters that are part of Japanese words (sent to the word splitter). */
    internal fun isWordChar(c: Char): Boolean =
        isKana(c) || isKanji(c) || c == 'ー' || c == 'ゝ' || c == 'ゞ' || c == 'ヽ' || c == 'ヾ'
}

/** Kana to Hepburn romaji. Anything that isn't kana is passed through unchanged. */
object KanaRomaji {
    private val mono: Map<Char, String> = buildMap {
        val rows = listOf(
            "アイウエオ" to listOf("a", "i", "u", "e", "o"),
            "カキクケコ" to listOf("ka", "ki", "ku", "ke", "ko"),
            "ガギグゲゴ" to listOf("ga", "gi", "gu", "ge", "go"),
            "サシスセソ" to listOf("sa", "shi", "su", "se", "so"),
            "ザジズゼゾ" to listOf("za", "ji", "zu", "ze", "zo"),
            "タチツテト" to listOf("ta", "chi", "tsu", "te", "to"),
            "ダヂヅデド" to listOf("da", "ji", "zu", "de", "do"),
            "ナニヌネノ" to listOf("na", "ni", "nu", "ne", "no"),
            "ハヒフヘホ" to listOf("ha", "hi", "fu", "he", "ho"),
            "バビブベボ" to listOf("ba", "bi", "bu", "be", "bo"),
            "パピプペポ" to listOf("pa", "pi", "pu", "pe", "po"),
            "マミムメモ" to listOf("ma", "mi", "mu", "me", "mo"),
            "ヤユヨ" to listOf("ya", "yu", "yo"),
            "ラリルレロ" to listOf("ra", "ri", "ru", "re", "ro"),
            "ワヰヱヲン" to listOf("wa", "i", "e", "o", "n"),
            "ァィゥェォ" to listOf("a", "i", "u", "e", "o"),
            "ャュョヮ" to listOf("ya", "yu", "yo", "wa"),
            "ヴヵヶ" to listOf("vu", "ka", "ke"),
        )
        for ((kana, roman) in rows) kana.forEachIndexed { i, c -> put(c, roman[i]) }
    }

    private val digraphs: Map<String, String> = buildMap {
        val yoon = mapOf(
            'キ' to "ky", 'ギ' to "gy", 'ニ' to "ny", 'ヒ' to "hy", 'ビ' to "by", 'ピ' to "py",
            'ミ' to "my", 'リ' to "ry", 'シ' to "sh", 'ジ' to "j", 'チ' to "ch", 'ヂ' to "j",
        )
        for ((c, start) in yoon) {
            put("${c}ャ", start + "a")
            put("${c}ュ", start + "u")
            put("${c}ョ", start + "o")
        }
        // Mostly for loanwords.
        putAll(
            mapOf(
                "シェ" to "she", "ジェ" to "je", "チェ" to "che",
                "ファ" to "fa", "フィ" to "fi", "フェ" to "fe", "フォ" to "fo", "フュ" to "fyu",
                "ティ" to "ti", "ディ" to "di", "トゥ" to "tu", "ドゥ" to "du", "テュ" to "tyu", "デュ" to "dyu",
                "ウィ" to "wi", "ウェ" to "we", "ウォ" to "wo",
                "ヴァ" to "va", "ヴィ" to "vi", "ヴェ" to "ve", "ヴォ" to "vo",
                "ツァ" to "tsa", "ツィ" to "tsi", "ツェ" to "tse", "ツォ" to "tso",
                "イェ" to "ye", "クァ" to "kwa", "グァ" to "gwa",
            ),
        )
    }

    private const val VOWELS = "aeiou"

    fun toRomaji(text: String): String {
        val k = toKatakana(text)
        val out = StringBuilder(k.length * 2)
        var sokuon = false
        var i = 0
        while (i < k.length) {
            val c = k[i]
            when (c) {
                'ッ' -> { sokuon = true; i++; continue }
                'ー' -> {
                    // Long vowel mark: repeat the vowel before it (ラーメン → raamen).
                    out.lastOrNull()?.takeIf { it in VOWELS }?.let(out::append)
                    sokuon = false
                    i++
                    continue
                }
            }
            val syl = syllableAt(k, i)
            if (syl == null) {
                sokuon = false
                out.append(c)
                i++
                continue
            }
            var (roman, len) = syl
            if (c == 'ン') {
                val next = syllableAt(k, i + 1)?.first
                if (next != null && (next[0] in VOWELS || next[0] == 'y')) roman = "n'"
            }
            if (sokuon) {
                // っ doubles the next consonant; っち is written tchi.
                when {
                    roman.startsWith("ch") -> out.append('t')
                    roman[0] !in VOWELS && roman[0] != 'n' -> out.append(roman[0])
                }
                sokuon = false
            }
            out.append(roman)
            i += len
        }
        return out.toString()
    }

    private fun syllableAt(k: String, i: Int): Pair<String, Int>? {
        if (i >= k.length) return null
        if (i + 1 < k.length) digraphs[k.substring(i, i + 2)]?.let { return it to 2 }
        return mono[k[i]]?.let { it to 1 }
    }

    private fun toKatakana(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c in 'ぁ'..'ゖ') c + 0x60 else c)
        return sb.toString()
    }
}

/**
 * Turns Japanese lyric lines into romaji, one output line per input line.
 * Uses Kuromoji to split words and read kanji; its dictionary loads (about a second) on first use.
 */
class Romanizer {
    private val tokenizer by lazy { Tokenizer() }

    fun romanize(lyrics: Lyrics): List<String> = lyrics.lines.map { line(it.text) }

    /** One line. Lines with no Japanese in them come back unchanged. */
    fun line(text: String): String {
        if (text.none(Romaji::isWordChar)) return text
        val pieces = ArrayList<Piece>()
        var i = 0
        while (i < text.length) {
            val jp = Romaji.isWordChar(text[i])
            var j = i + 1
            while (j < text.length && Romaji.isWordChar(text[j]) == jp) j++
            val run = text.substring(i, j)
            if (jp) japanese(run).forEach { pieces.add(Piece(it)) } else other(run, pieces)
            i = j
        }
        val out = StringBuilder()
        for ((n, p) in pieces.withIndex()) {
            if (n > 0) {
                val prev = pieces[n - 1]
                val spaced = out.lastOrNull()?.isWhitespace() == true || p.text.firstOrNull()?.isWhitespace() == true
                if (!spaced && !prev.glueRight && !p.glueLeft) out.append(' ')
            }
            out.append(p.text)
        }
        return out.toString().replace(spaces, " ").trim()
    }

    /** Romaji words for a run of Japanese characters. */
    private fun japanese(run: String): List<String> {
        val words = ArrayList<StringBuilder>()
        var glueNext = false
        var prev: Token? = null
        for (t in tokenizer.tokenize(run)) {
            val kana = kanaFor(t)
            val last = words.lastOrNull()
            if (last != null && (glueNext || attaches(t, prev) || last.endsWith('ッ') || last.endsWith('っ'))) {
                last.append(kana)
            } else {
                words.add(StringBuilder(kana))
            }
            glueNext = t.partOfSpeechLevel1 == "接頭詞"
            prev = t
        }
        return words.map { KanaRomaji.toRomaji(it.toString()) }
    }

    private fun kanaFor(t: Token): String {
        if (t.partOfSpeechLevel1 == "助詞") {
            when (t.surface) {
                "は" -> return "ワ"
                "へ" -> return "エ"
                "を" -> return "オ"
            }
        }
        val reading = t.reading
        return if (reading.isNullOrEmpty() || reading == "*") t.surface else reading
    }

    /** Whether a token is written joined to the word before it (verb endings, suffixes). */
    private fun attaches(t: Token, prev: Token?): Boolean = when (t.partOfSpeechLevel1) {
        // Verb/adjective endings join (tabemashita); the copula after a noun doesn't (gakusei desu).
        "助動詞" -> prev?.partOfSpeechLevel1 != "名詞"
        "助詞" -> t.partOfSpeechLevel2 == "接続助詞" && t.surface in joinedParticles
        // Suffix verbs (られる) and spoken contractions of ている / てしまう (aishiteru, itchau).
        "動詞" -> t.partOfSpeechLevel2 == "接尾" ||
            (t.partOfSpeechLevel2 == "非自立" && t.surface.firstOrNull() in contractionStarts)
        "形容詞" -> t.partOfSpeechLevel2 == "接尾"
        "名詞" -> t.partOfSpeechLevel2 == "接尾"
        else -> false
    }

    /** Non-Japanese text: kept as is, with Japanese punctuation and full-width letters made plain. */
    private fun other(run: String, into: MutableList<Piece>) {
        val sb = StringBuilder()
        for (c in run) {
            sb.append(
                when (c) {
                    '、', '，' -> ","
                    '。', '．' -> "."
                    '「', '」', '『', '』' -> "\""
                    '【' -> "["
                    '】' -> "]"
                    '・' -> " "
                    '〜', '～' -> "~"
                    '　' -> " "
                    in '！'..'～' -> (c - 0xFEE0).toString()
                    else -> c.toString()
                },
            )
        }
        into.add(Piece(sb.toString(), glueLeft = run.first() in closing, glueRight = run.last() in opening))
    }

    private data class Piece(val text: String, val glueLeft: Boolean = false, val glueRight: Boolean = false)

    private companion object {
        val joinedParticles = setOf("て", "で", "ば", "たり", "だり", "ちゃ", "じゃ")
        val contractionStarts = setOf('て', 'で', 'ち', 'じ')
        const val opening = "「『（(【[“‘"
        const val closing = "」』）)】]”’、。，．！？!?,.:;…〜～"
        val spaces = Regex(" {2,}")
    }
}
