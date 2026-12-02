package app.musicplayer.core

import app.musicplayer.core.lyrics.KanaRomaji
import app.musicplayer.core.lyrics.LyricLine
import app.musicplayer.core.lyrics.Lyrics
import app.musicplayer.core.lyrics.Romaji
import app.musicplayer.core.lyrics.Romanizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RomajiTest {
    private fun lyrics(vararg lines: String) = Lyrics(lines.mapIndexed { i, t -> LyricLine(i * 1000L, t) }, synced = true)

    @Test
    fun kanaBasics() {
        assertEquals("arigatou", KanaRomaji.toRomaji("ありがとう"))
        assertEquals("shinkansen", KanaRomaji.toRomaji("シンカンセン"))
        assertEquals("tsuchi", KanaRomaji.toRomaji("つち"))
        assertEquals("fuji", KanaRomaji.toRomaji("ふじ"))
    }

    @Test
    fun kanaDigraphs() {
        assertEquals("kyou", KanaRomaji.toRomaji("きょう"))
        assertEquals("shashin", KanaRomaji.toRomaji("しゃしん"))
        assertEquals("jagaimo", KanaRomaji.toRomaji("じゃがいも"))
        assertEquals("paati", KanaRomaji.toRomaji("パーティ"))
        assertEquals("fan", KanaRomaji.toRomaji("ファン"))
    }

    @Test
    fun smallTsuDoublesConsonant() {
        assertEquals("kitte", KanaRomaji.toRomaji("きって"))
        assertEquals("matchi", KanaRomaji.toRomaji("マッチ"))
        assertEquals("zutto", KanaRomaji.toRomaji("ずっと"))
    }

    @Test
    fun longVowelMarkRepeatsVowel() {
        assertEquals("raamen", KanaRomaji.toRomaji("ラーメン"))
        assertEquals("suupaa", KanaRomaji.toRomaji("スーパー"))
    }

    @Test
    fun nBeforeVowelGetsApostrophe() {
        assertEquals("kin'en", KanaRomaji.toRomaji("きんえん"))
        assertEquals("hon'ya", KanaRomaji.toRomaji("ほんや"))
        assertEquals("sanpo", KanaRomaji.toRomaji("さんぽ"))
    }

    @Test
    fun nonKanaPassesThrough() {
        assertEquals("abc 123", KanaRomaji.toRomaji("abc 123"))
    }

    @Test
    fun detectsJapaneseByKana() {
        assertTrue(Romaji.isJapanese(lyrics("君の名前を呼んだ")))
        assertFalse(Romaji.isJapanese(lyrics("我爱你中国")))
        assertFalse(Romaji.isJapanese(lyrics("Hello world", "")))
    }

    private val romanizer = Romanizer()

    @Test
    fun readsKanjiAndParticles() {
        assertEquals("watashi wa gakusei desu", romanizer.line("私は学生です"))
        assertEquals("kimi no namae o", romanizer.line("君の名前を"))
        assertEquals("toukyou e iku", romanizer.line("東京へ行く"))
    }

    @Test
    fun verbEndingsStayOnTheVerb() {
        assertEquals("tabemashita", romanizer.line("食べました"))
        assertEquals("itte", romanizer.line("行って"))
        assertEquals("aishiteru", romanizer.line("愛してる"))
        assertEquals("waratte itai", romanizer.line("笑っていたい"))
        assertEquals("mitsukerarenakatta", romanizer.line("見つけられなかった"))
    }

    @Test
    fun punctuationAndEnglish() {
        assertEquals("Hello, sekai", romanizer.line("Hello、世界"))
        assertEquals("\"arigatou\"", romanizer.line("「ありがとう」"))
        assertEquals("I love you", romanizer.line("I love you"))
        assertEquals("LOVE ga hoshii", romanizer.line("LOVEが欲しい"))
        assertEquals("sora to umi", romanizer.line("空と　海"))
        assertEquals("onegai, ikanaide!", romanizer.line("お願い、行かないで！"))
        assertEquals("Don't stop hashiridase", romanizer.line("Don't stop 走り出せ"))
    }

    @Test
    fun keepsOneLinePerLine() {
        val out = romanizer.romanize(lyrics("夢を見た", "", "Oh yeah", "また会おう"))
        assertEquals(4, out.size)
        assertEquals("", out[1])
        assertEquals("Oh yeah", out[2])
    }
}
