package app.vsmobile.anki

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException

private class FakeTransport(var reply: (String) -> String) : Transport {
    var lastBody: String = ""
    override suspend fun post(url: String, body: String, timeoutMs: Int): String {
        lastBody = body
        return reply(body)
    }
}

class AnkiConnectTest {
    @Test
    fun nonIoTransportExceptionIsUnreachable() = runTest {
        val t = FakeTransport { throw IllegalArgumentException("port out of range") }
        val r = AnkiConnect(t) { "http://x" }.version()
        assertTrue(r.exceptionOrNull() is AnkiError.Unreachable)
    }

    @Test
    fun outOfRangePortUrlIsUnreachableNotThrown() = runTest {
        val r = AnkiConnect(HttpTransport()) { "http://127.0.0.1:87650" }.version()
        assertTrue(r.exceptionOrNull() is AnkiError.Unreachable)
    }

    private fun client(reply: String): Pair<AnkiConnect, FakeTransport> {
        val t = FakeTransport { reply }
        return AnkiConnect(t) { "http://x" } to t
    }

    @Test
    fun versionParsesEnvelope() = runTest {
        val (c, t) = client("""{"result":6,"error":null}""")
        assertEquals(Result.success(6), c.version())
        val req = Json.parseToJsonElement(t.lastBody).jsonObject
        assertEquals("version", req["action"]!!.jsonPrimitive.content)
        assertEquals(6, req["version"]!!.jsonPrimitive.int)
    }

    @Test
    fun versionAcceptsBareValue() = runTest {
        assertEquals(Result.success(6), client("6").first.version())
    }

    @Test
    fun apiErrorIsTyped() = runTest {
        val r = client("""{"result":null,"error":"model was not found: x"}""").first.modelFieldNames("x")
        val e = r.exceptionOrNull() as AnkiError.Api
        assertTrue(e.message!!.contains("model was not found"))
    }

    @Test
    fun plainTextIsProtocolError() = runTest {
        val e = client("AnkiConnect v.6").first.version().exceptionOrNull() as AnkiError.Protocol
        assertTrue(e.message!!.contains("AnkiConnect v.6"))
        assertTrue(client("").first.version().exceptionOrNull() is AnkiError.Protocol)
    }

    @Test
    fun wrongShapeIsProtocolError() = runTest {
        assertTrue(client("""{"result":"x","error":null}""").first.version().exceptionOrNull() is AnkiError.Protocol)
    }

    @Test
    fun ioExceptionIsUnreachable() = runTest {
        val c = AnkiConnect(FakeTransport { throw ConnectException("refused") }) { "http://x" }
        assertTrue(c.version().exceptionOrNull() is AnkiError.Unreachable)
    }

    @Test
    fun addNoteBuildsAnkiConnectShape() = runTest {
        val (c, t) = client("""{"result":1700000000000,"error":null}""")
        val r = c.addNote(
            NewNote(
                deck = "D", model = "M",
                fields = mapOf("Sentence" to "Er <b>kommt</b>."),
                tags = listOf("vocabsieve", "Testbuch"),
                audio = listOf(MediaAttachment("vs_1.mp3", "AAAA", listOf("Sentence audio"))),
            )
        )
        assertEquals(Result.success(1700000000000L), r)
        val note = Json.parseToJsonElement(t.lastBody).jsonObject["params"]!!.jsonObject["note"]!!.jsonObject
        assertEquals("D", note["deckName"]!!.jsonPrimitive.content)
        assertEquals("M", note["modelName"]!!.jsonPrimitive.content)
        assertEquals("Er <b>kommt</b>.", note["fields"]!!.jsonObject["Sentence"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("vocabsieve", "Testbuch"),
            (note["tags"] as JsonArray).map { it.jsonPrimitive.content },
        )
        assertFalse(note["options"]!!.jsonObject["allowDuplicate"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(
            Json.parseToJsonElement("""{"filename":"vs_1.mp3","data":"AAAA","fields":["Sentence audio"]}"""),
            note["audio"]!!.jsonArray[0] as JsonObject,
        )
    }

    @Test
    fun notesInfoParsesFields() = runTest {
        val (c, _) = client("""{"result":[{"noteId":5,"fields":{"Word":{"value":"kommen","order":0}}}],"error":null}""")
        assertEquals(Result.success(listOf(NoteInfo(5, mapOf("Word" to "kommen")))), c.notesInfo(listOf(5)))
    }

    @Test
    fun umlautsRoundTrip() = runTest {
        val (c, _) = client("""{"result":["Übung::Straße"],"error":null}""")
        assertEquals(Result.success(listOf("Übung::Straße")), c.deckNames())
    }

    @Test
    fun notesInfoSkipsDeletedNotesAndParsesModelName() = runTest {
        val (c, _) = client(
            """{"result":[{},null,{"noteId":5,"modelName":"Basic","fields":{"Word":{"value":"kommen","order":0}}},""" +
                """{"noteId":6,"fields":{"Word":{"value":"gehen","order":0}}}],"error":null}""",
        )
        assertEquals(
            Result.success(listOf(NoteInfo(5, mapOf("Word" to "kommen"), "Basic"), NoteInfo(6, mapOf("Word" to "gehen"), ""))),
            c.notesInfo(listOf(4, 5, 6)),
        )
    }

    @Test
    fun notesInfoNullResultIsAProtocolFailure() = runTest {
        val r = client("""{"result":null,"error":null}""").first.notesInfo(listOf(1))
        assertTrue(r.exceptionOrNull() is AnkiError.Protocol)
    }
}
