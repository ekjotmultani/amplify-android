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

import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Each state machine used to start its own StateMachineContext thread and never stop it, so every configure() left
 * two threads behind. The machines now run on the shared Default dispatcher.
 */
@RunWith(RobolectricTestRunner::class)
class StateMachineThreadCountTest {

    private fun pluginJson(): JSONObject {
        val text = javaClass.classLoader!!.getResource("feature-test/configuration/authconfiguration.json")!!.readText()
        return JSONObject(text).getJSONObject("auth").getJSONObject("plugins").getJSONObject("awsCognitoAuthPlugin")
    }

    private fun stateMachineThreads() = Thread.getAllStackTraces().keys.count {
        it.isAlive && it.name.startsWith("StateMachineContext")
    }

    private fun gcAndCount(): Int {
        repeat(3) {
            System.gc()
            Thread.sleep(200)
        }
        return stateMachineThreads()
    }

    @Test(timeout = 60_000)
    fun `repeated configure on one plugin leaves no state machine threads`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val plugin = AWSCognitoAuthPlugin()
        repeat(10) { plugin.configure(pluginJson(), context) }

        stateMachineThreads() shouldBe 0
        gcAndCount() shouldBe 0
    }

    @Test(timeout = 60_000)
    fun `many plugin instances leave no state machine threads`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        repeat(10) { AWSCognitoAuthPlugin().configure(pluginJson(), context) }

        gcAndCount() shouldBe 0
    }
}
