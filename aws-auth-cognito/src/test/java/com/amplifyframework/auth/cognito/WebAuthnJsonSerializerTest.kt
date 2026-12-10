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
package com.amplifyframework.auth.cognito

import aws.smithy.kotlin.runtime.content.Document
import com.amplifyframework.auth.cognito.engine.util.jsonObjectToDocument
import com.amplifyframework.auth.cognito.engine.util.toJsonString as kotlinxJsonString
import com.amplifyframework.util.JsonDocument
import com.amplifyframework.util.toJsonString as awsCoreJsonString
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/**
 * The WebAuthn registration serializes Cognito's credential creation options with aws-core's toJsonString today. The
 * engine uses kotlinx.serialization instead. They differ only for strings that need escaping, where aws-core writes
 * invalid JSON.
 */
class WebAuthnJsonSerializerTest {

    private val displayName = "Jane \"JJ\" Doe \\ admin"
    private val options = Document.Map(
        mapOf(
            "rp" to Document.Map(mapOf("id" to Document("example.com"))),
            "user" to Document.Map(mapOf("displayName" to Document(displayName))),
            "timeout" to Document(60000)
        )
    )

    @Test
    fun `aws-core writes a quote and a backslash unescaped, which is not valid JSON`() {
        val json = options.awsCoreJsonString()

        json shouldBe """{"rp":{"id":"example.com"},"user":{"displayName":"$displayName"},"timeout":60000}"""
        shouldThrow<SerializationException> { Json.parseToJsonElement(json) }
    }

    @Test
    fun `kotlinx escapes them, and the value survives a round trip`() {
        val json = options.kotlinxJsonString()

        json shouldBe
            """{"rp":{"id":"example.com"},"user":{"displayName":"Jane \"JJ\" Doe \\ admin"},"timeout":60000}"""
        val parsed = Json.parseToJsonElement(json).jsonObject
        parsed["user"]!!.jsonObject["displayName"]!!.jsonPrimitive.content shouldBe displayName
    }

    @Test
    fun `both agree on values that need no escaping`() {
        val plain = Document.Map(mapOf("challenge" to Document("abc123"), "timeout" to Document(60000)))

        plain.kotlinxJsonString() shouldBe plain.awsCoreJsonString()
    }

    @Test
    fun `parsing the credential response gives the same document`() {
        val response = """{"id":"cred","response":{"clientDataJSON":"e30"},"count":2,"ok":true}"""

        val engine = Json.parseToJsonElement(jsonObjectToDocument(response).kotlinxJsonString())
        val awsCore = Json.parseToJsonElement(JsonDocument(response).kotlinxJsonString())
        engine shouldBe awsCore
    }
}
