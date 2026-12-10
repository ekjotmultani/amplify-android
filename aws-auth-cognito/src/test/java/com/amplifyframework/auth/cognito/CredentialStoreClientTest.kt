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

import com.amplifyframework.auth.cognito.data.AWSCognitoAuthCredentialStore
import com.amplifyframework.auth.cognito.data.AWSCognitoLegacyCredentialStore
import com.amplifyframework.auth.cognito.engine.CredentialStoreClient
import com.amplifyframework.foundation.logging.Logger
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential
import com.amplifyframework.statemachine.codegen.data.CredentialType
import com.amplifyframework.statemachine.codegen.data.DeviceMetadata
import com.amplifyframework.statemachine.codegen.errors.CredentialStoreError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

class CredentialStoreClientTest {

    private val logger: Logger = mockk(relaxed = true)

    // A unique namespace per test, because migration state is process-wide.
    private val store: AWSCognitoAuthCredentialStore = mockk(relaxed = true) {
        every { namespace } returns "amplify.${UUID.randomUUID()}"
    }
    private val legacyStore: AWSCognitoLegacyCredentialStore = mockk(relaxed = true) {
        every { retrieveCredential() } returns AmplifyCredential.Empty
        every { retrieveDeviceMetadataUsernameList() } returns emptyList()
        every { retrieveASFDevice() } returns AmplifyCredential.ASFDevice(null)
    }

    private fun TestScope.client() =
        CredentialStoreClient(store, legacyStore, logger, StandardTestDispatcher(testScheduler))

    @Test
    fun `each call returns its own result`() = runTest {
        val credential = AmplifyCredential.ASFDevice("asf")
        every { store.retrieveASFDevice() } returns credential
        every { store.retrieveCredential() } returns AmplifyCredential.Empty

        val client = client()
        val asf = async { client.loadCredentials(CredentialType.ASF) }
        val session = async { client.loadCredentials(CredentialType.Amplify) }

        asf.await() shouldBe credential
        session.await() shouldBe AmplifyCredential.Empty
    }

    @Test
    fun `legacy migration runs once per namespace across clients`() = runTest {
        client().loadCredentials(CredentialType.Amplify)
        client().storeCredentials(CredentialType.Amplify, AmplifyCredential.Empty)

        verify(exactly = 1) { legacyStore.retrieveCredential() }
    }

    @Test
    fun `store failures reach the caller as CredentialStoreError`() = runTest {
        every { store.retrieveCredential() } throws IllegalStateException("keystore unavailable")

        val error = shouldThrow<CredentialStoreError> { client().loadCredentials(CredentialType.Amplify) }

        error.cause.shouldBeInstanceOf<IllegalStateException>()
        error.message shouldBe "keystore unavailable"
    }

    @Test
    fun `device metadata is only stored when absent`() = runTest {
        val metadata = DeviceMetadata.Metadata("key", "group")
        every { store.retrieveDeviceMetadata("user") } returnsMany listOf(DeviceMetadata.Empty, metadata)
        justRun { store.saveDeviceMetadata(any(), any()) }

        val client = client()
        client.storeDeviceMetadataIfAbsent("user", metadata) shouldBe true
        client.storeDeviceMetadataIfAbsent("user", metadata) shouldBe false

        verify(exactly = 1) { store.saveDeviceMetadata("user", metadata) }
    }

    @Test
    fun `different keys do not wait on each other and the lock map is empty afterwards`() = runTest {
        val sessionStarted = CountDownLatch(1)
        val releaseSession = CountDownLatch(1)
        every { store.retrieveCredential() } answers {
            sessionStarted.countDown()
            releaseSession.await(3, TimeUnit.SECONDS)
            AmplifyCredential.Empty
        }
        every { store.retrieveASFDevice() } returns AmplifyCredential.ASFDevice("asf")
        val client = CredentialStoreClient(store, legacyStore, logger, Dispatchers.IO)

        withContext(Dispatchers.IO) {
            val session = async { client.loadCredentials(CredentialType.Amplify) }
            sessionStarted.await(3, TimeUnit.SECONDS) shouldBe true
            // The session key is held; the ASF key is not, so this completes before the session read is released.
            client.loadCredentials(CredentialType.ASF) shouldBe AmplifyCredential.ASFDevice("asf")
            releaseSession.countDown()
            session.await()
        }

        CredentialStoreClient.keyLocks.size shouldBe 0
    }
}
