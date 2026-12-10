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
package com.amplifyframework.auth.cognito.usecases

import com.amplifyframework.auth.AuthChannelEventName
import com.amplifyframework.auth.cognito.AuthConfiguration
import com.amplifyframework.auth.cognito.engine.EngineAuthFlowType
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.usecases.EngineFetchAuthSessionOptions
import com.amplifyframework.auth.cognito.engine.usecases.EngineSession
import com.amplifyframework.auth.cognito.engine.usecases.EngineSignInOptions
import com.amplifyframework.auth.cognito.engine.usecases.FetchAuthSessionUseCase as EngineFetchAuthSessionUseCase
import com.amplifyframework.auth.cognito.engine.usecases.SignInInProgressPolicy
import com.amplifyframework.auth.cognito.engine.usecases.SignInUseCase as EngineSignInUseCase
import com.amplifyframework.auth.cognito.exceptions.invalidstate.SignedInException
import com.amplifyframework.auth.cognito.options.AWSCognitoAuthSignInOptions
import com.amplifyframework.auth.cognito.options.AuthFlowType
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.UnknownException
import com.amplifyframework.auth.options.AuthFetchSessionOptions
import com.amplifyframework.auth.options.AuthSignInOptions
import com.amplifyframework.auth.plugins.core.AuthHubEventEmitter
import com.amplifyframework.auth.result.AuthSignInResult
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Tests for the plugin classes that wrap engine use cases: options in, results and errors out, and Hub events.
 */
class EngineUseCaseMappingTest {
    private val emitter: AuthHubEventEmitter = mockk(relaxed = true)

    private val engineSignIn: EngineSignInUseCase = mockk()
    private val configuration: AuthConfiguration = mockk {
        every { authFlowType } returns AuthFlowType.USER_PASSWORD_AUTH
    }
    private val signIn = SignInUseCase(engineSignIn, configuration, emitter)

    private val engineFetch: EngineFetchAuthSessionUseCase = mockk()
    private val fetchAuthSession = FetchAuthSessionUseCase(engineFetch, emitter)

    @Test
    fun `sign-in uses the configured flow when the options have none and keeps the default in-progress policy`() =
        runTest {
            val options = slot<EngineSignInOptions>()
            coEvery { engineSignIn.execute("user", "pw", capture(options)) } returns mockk(relaxed = true)

            signIn.execute("user", "pw", AuthSignInOptions.defaults())

            options.captured.flowType shouldBe EngineAuthFlowType.USER_PASSWORD_AUTH
            options.captured.whenSignInInProgress shouldBe SignInInProgressPolicy.CancelInProgress
        }

    @Test
    fun `sign-in passes the option flow and metadata`() = runTest {
        val options = slot<EngineSignInOptions>()
        coEvery { engineSignIn.execute(any(), any(), capture(options)) } returns mockk(relaxed = true)

        signIn.execute(
            "user",
            "pw",
            AWSCognitoAuthSignInOptions.builder()
                .authFlowType(AuthFlowType.CUSTOM_AUTH_WITH_SRP)
                .metadata(mapOf("k" to "v"))
                .build()
        )

        options.captured.flowType shouldBe EngineAuthFlowType.CUSTOM_AUTH_WITH_SRP
        options.captured.metadata shouldBe mapOf("k" to "v")
    }

    @Test
    fun `sign-in publishes SIGNED_IN only when signed in`() = runTest {
        val signedIn = mockk<AuthSignInResult> { every { isSignedIn } returns true }
        val nextStep = mockk<AuthSignInResult> { every { isSignedIn } returns false }
        coEvery { engineSignIn.execute(any(), any(), any()) } returnsMany listOf(nextStep, signedIn)

        signIn.execute("user", "pw")
        verify(exactly = 0) { emitter.sendHubEvent(any()) }

        signIn.execute("user", "pw")
        verify(exactly = 1) { emitter.sendHubEvent(AuthChannelEventName.SIGNED_IN.toString()) }
    }

    @Test
    fun `sign-in maps engine errors to Amplify exceptions`() = runTest {
        coEvery { engineSignIn.execute(any(), any(), any()) } throws EngineException.AlreadySignedIn()
        shouldThrow<SignedInException> { signIn.execute("user", "pw") }

        coEvery { engineSignIn.execute(any(), any(), any()) } throws
            EngineSignInUseCase.PriorStateError(RuntimeException("prior"))
        shouldThrow<UnknownException> { signIn.execute("user", "pw") }.message shouldBe "Sign in failed."
    }

    @Test
    fun `fetch passes forceRefresh through`() = runTest {
        coEvery { engineFetch.execute(any()) } returns EngineSession(AmplifyCredential.Empty)

        fetchAuthSession.execute(AuthFetchSessionOptions.builder().forceRefresh(true).build())

        coVerify { engineFetch.execute(EngineFetchAuthSessionOptions(forceRefresh = true)) }
    }

    @Test
    fun `fetch publishes SESSION_EXPIRED when the engine reports a refused refresh`() = runTest {
        val expired = SessionExpiredException()
        coEvery { engineFetch.execute(any()) } returns EngineSession(AmplifyCredential.Empty, expired)

        val session = fetchAuthSession.execute()

        session.userPoolTokensResult.error.shouldBeInstanceOf<SessionExpiredException>()
        verify { emitter.sendHubEvent(AuthChannelEventName.SESSION_EXPIRED.toString()) }
    }
}
