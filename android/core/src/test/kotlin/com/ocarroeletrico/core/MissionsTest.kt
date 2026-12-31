package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

/** On the files of ../../test/fixtures, the same ones volta.js and the MCP servers are tested with. */
class MissionsTest {
    private fun fixture(name: String) = File("../../test/fixtures/$name").readText()

    /** It has what the app used to leave out or rename. */
    @Test fun `the list goes through as it is, every place, name and text, and no other`() {
        val json = fixture("missions.json")
        val file = Json.parseToJsonElement(json).jsonObject
        fun words(e: Any?) = when (e) {
            is JsonObject -> Words(e["pt"]!!.jsonPrimitive.content, e["en"]!!.jsonPrimitive.content)
            else -> (e as JsonPrimitive).content.let { Words(it, it) }
        }
        val hints = file["hints"]!!.jsonArray.map(::words)
        val credit = file["credit"]!!.jsonObject.let { Credit(it["name"]!!.jsonPrimitive.content, it["url"]!!.jsonPrimitive.content) }
        val expected = file["places"]!!.jsonArray.map { it.jsonObject }.map { p ->
            fun number(k: String) = p[k]!!.jsonPrimitive.content.toDouble()
            Place(
                p["id"]!!.jsonPrimitive.content, number("lat"), number("lon"), words(p["name"]), "photo" in p, "maybe" in p,
                p["asks"]?.jsonArray.orEmpty().map { it.jsonObject }.map { a ->
                    Ask(
                        a["id"]!!.jsonPrimitive.content, a["text"]!!.jsonArray.map { it.jsonPrimitive.content },
                        a["hints"]?.jsonArray.orEmpty().map { hints[it.jsonPrimitive.content.toInt()] }, credit.takeIf { "lead" in a },
                    )
                },
            )
        }
        assertEquals(5, expected.size)
        assertEquals(expected, readMissions(json))
    }

    @Test fun `another version, or something else, is refused, and an empty list is not`() {
        fun file(place: String, v: String = "1") = """{"v":$v,"hints":[],"places":[$place]}"""
        val good = """{"id":"A","lat":38.7,"lon":-9.1,"name":"X"}"""
        fun asking(more: String) = good.dropLast(1) + ""","asks":[{"id":"A"$more}]}"""
        assertEquals(1, readMissions(file(good)).size)
        assertEquals(listOf("?"), readMissions(file(asking(""","text":["?"]""")))[0].asks[0].text)
        assertEquals(0, readMissions(file("")).size)
        val bad = listOf(
            "[]", "{}", """{"v":1}""", """{"sites":[]}""", """{"v":1,"places":{}}""", file(good, "2"), file("1"),
            file(good.replace("38.7", "null")), file(good.replace("38.7", "99")), file(good.replace("\"X\"", "\"\"")), file(good.replace("\"A\"", "7")),
            file(good.replace("\"X\"", "{\"pt\":\"X\"}")), file(asking("")), file(asking(""","text":[]""")), file(asking(""","text":["?"],"hints":[0]""")),
            file(asking(""","text":["?"],"lead":true""")),
        )
        for (json in bad) assertThrows(json, IllegalArgumentException::class.java) { readMissions(json) }
    }

    @Test fun `the same addresses as volta js`() {
        for ((id, by) in Json.parseToJsonElement(fixture("links.json")).jsonObject) {
            for ((lang, links) in by.jsonObject) {
                val expected = links.jsonObject.let { Links(it["page"]!!.jsonPrimitive.content, it["photo"]!!.jsonPrimitive.content) }
                assertEquals(expected, linksFor(id, lang == "en"))
            }
        }
    }

    @Test fun `each question has its own address`() {
        val base = "https://olhaoposto.ocarroeletrico.com"
        assertEquals(listOf("$base/postos/A#por-confirmar", "$base/locais/HUB-w1#por-confirmar"), answerLinks(listOf("A", "HUB-w1"), english = false))
    }
}
