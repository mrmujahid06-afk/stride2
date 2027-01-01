package com.stride.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object DocumentJson {

    fun encode(doc: Document): String = buildJsonArray {
        doc.blocks.forEach { b ->
            add(
                when (b) {
                    is TextBlock -> buildJsonObject {
                        put("type", "text")
                        put("id", b.id)
                        put("kind", b.kind.name)
                        put("text", b.text)
                        put("checked", b.checked)
                        put("spans", buildJsonArray {
                            b.spans.forEach { s ->
                                add(buildJsonObject {
                                    put("s", s.start); put("e", s.end)
                                    put("k", s.kind.name); put("v", s.value)
                                })
                            }
                        })
                    }
                    is ImageBlock -> buildJsonObject {
                        put("type", "image")
                        put("id", b.id)
                        put("file", b.file)
                        put("aspect", b.sourceAspect)
                        put("width", b.widthFraction)
                        put("align", b.align.name)
                        put("rotation", b.rotation)
                        put("cl", b.crop.left); put("ct", b.crop.top)
                        put("cr", b.crop.right); put("cb", b.crop.bottom)
                        b.customAspect?.let { put("custom", it) }
                    }
                }
            )
        }
    }.toString()

    /** Throws IllegalArgumentException on malformed input so callers never silently lose a note. */
    fun decode(json: String): Document = Document(
        Json.parseToJsonElement(json).jsonArray.map { element ->
            val o = element.jsonObject
            when (o.str("type")) {
                "text" -> TextBlock(
                    id = o.str("id"),
                    kind = TextKind.valueOf(o.str("kind")),
                    text = o.str("text"),
                    checked = o.prim("checked")?.booleanOrNull ?: false,
                    spans = o["spans"]?.jsonArray?.map {
                        val s = it.jsonObject
                        Span(s.int("s"), s.int("e"), SpanKind.valueOf(s.str("k")), s.prim("v")?.longOrNull ?: 0)
                    } ?: emptyList(),
                )
                "image" -> ImageBlock(
                    id = o.str("id"),
                    file = o.str("file"),
                    sourceAspect = o.float("aspect", 1f),
                    widthFraction = o.float("width", 1f),
                    align = ImageAlign.valueOf(o.str("align")),
                    rotation = o.prim("rotation")?.intOrNull ?: 0,
                    crop = Crop(o.float("cl", 0f), o.float("ct", 0f), o.float("cr", 1f), o.float("cb", 1f)),
                    customAspect = o.prim("custom")?.floatOrNull,
                )
                else -> throw IllegalArgumentException("Unknown block type")
            }
        }
    )

    private fun JsonObject.prim(k: String): JsonPrimitive? = this[k]?.jsonPrimitive
    private fun JsonObject.str(k: String) = prim(k)?.content ?: throw IllegalArgumentException("Missing $k")
    private fun JsonObject.int(k: String) = prim(k)?.intOrNull ?: throw IllegalArgumentException("Missing $k")
    private fun JsonObject.float(k: String, default: Float) = prim(k)?.floatOrNull ?: default
}
