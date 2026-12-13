package app.vsmobile.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseDeinflectTest {
    private fun has(word: String, form: String) {
        val c = deinflectJapanese(word)
        assertTrue("$word -> $c should contain $form", form in c)
    }

    @Test fun briefExamples() {
        has("食べた", "食べる")
        has("行かない", "行く")
        has("高かった", "高い")
        has("しました", "する")
        has("食べました", "食べる")
    }

    @Test fun originalComesFirstAndCandidatesAreDistinct() {
        val c = deinflectJapanese("食べました")
        assertEquals("食べました", c.first())
        assertEquals(c.distinct(), c)
        assertEquals(listOf("猫"), deinflectJapanese("猫"))
        assertEquals(listOf(""), deinflectJapanese(""))
    }

    @Test fun ichidanEndings() {
        for (e in listOf("た", "て", "ない", "ます", "ました", "ません", "たい", "れる", "られる", "させる", "れば", "よう")) {
            has("食べ$e", "食べる")
        }
    }

    @Test fun godanEndings() {
        has("書いた", "書く"); has("書いて", "書く"); has("書かない", "書く"); has("書きます", "書く")
        has("書きました", "書く"); has("書きません", "書く"); has("書きたい", "書く"); has("書かれる", "書く")
        has("書かせる", "書く"); has("書けば", "書く"); has("書こう", "書く")
        has("泳いだ", "泳ぐ"); has("話した", "話す"); has("待った", "待つ"); has("死んだ", "死ぬ")
        has("遊んで", "遊ぶ"); has("読んだ", "読む"); has("帰った", "帰る"); has("買った", "買う")
        has("買わない", "買う"); has("行った", "行く"); has("行って", "行く")
    }

    @Test fun adjectiveEndings() {
        has("高くない", "高い"); has("高くて", "高い"); has("高く", "高い"); has("高さ", "高い")
    }

    @Test fun suruAndKuruIrregulars() {
        for (w in listOf("した", "して", "しない", "します", "しません", "したい", "される", "させる", "すれば", "しよう")) has(w, "する")
        has("勉強しました", "勉強する")
        for (w in listOf("きた", "きて", "こない", "きます", "きました", "こられる", "こさせる", "くれば", "こよう")) has(w, "くる")
        has("来ました", "来る")
    }
}
