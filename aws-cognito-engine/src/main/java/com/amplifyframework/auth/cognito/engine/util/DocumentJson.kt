/*
 * Copyright 2026 Amazon.com, Inc. or its affiliates. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 * You may not use this file except in compliance with the License.
 * A copy of the License is located at
 *
 *  http://aws.amazon.com/apache2.0
 *
 * or in the "license" file accompanying this file. This file is distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package com.amplifyframework.auth.cognito.engine.util

import aws.smithy.kotlin.runtime.content.Document
import com.amplifyframework.annotations.InternalAmplifyApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * kotlinx.serialization replacements for aws-core's Document.toJsonString and JsonDocument, which the WebAuthn
 * registration uses to pass Cognito's options to Credential Manager and its response back to Cognito. Unlike the
 * aws-core serializer, strings are escaped, so the output is always valid JSON.
 */
@InternalAmplifyApi
fun Document.toJsonString(): String = Json.encodeToString(JsonElement.serializer(), toJsonElement())

/**
 * Parses a JSON object into a Smithy document.
 */
@InternalAmplifyApi
fun jsonObjectToDocument(content: String): Document = Json.parseToJsonElement(content).toDocument()
    ?: throw IllegalArgumentException("Expected a JSON object")

private fun Document?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is Document.String -> JsonPrimitive(asString())
    is Document.Boolean -> JsonPrimitive(asBoolean())
    is Document.Number -> JsonPrimitive(value)
    is Document.List -> JsonArray(map { it.toJsonElement() })
    is Document.Map -> JsonObject(entries.associate { (key, value) -> key to value.toJsonElement() })
}

private fun JsonElement.toDocument(): Document? = when (this) {
    is JsonNull -> null
    is JsonObject -> Document.Map(mapValues { (_, value) -> value.toDocument() })
    is JsonArray -> Document.List(map { it.toDocument() })
    is JsonPrimitive -> when {
        isString -> Document(content)
        booleanOrNull != null -> Document(booleanOrNull!!)
        longOrNull != null -> Document(longOrNull!!)
        else -> Document(doubleOrNull ?: throw IllegalArgumentException("Unsupported JSON value: $content"))
    }
}
