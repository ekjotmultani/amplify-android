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
package com.amplifyframework.auth.cognito.engine.usecases

import com.amplifyframework.auth.cognito.engine.AuthStateMachine
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.isValid
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.SignedOutException
import com.amplifyframework.statemachine.StateMachineEvent
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential
import com.amplifyframework.statemachine.codegen.data.CognitoUserPoolTokens
import com.amplifyframework.statemachine.codegen.data.SignedInData
import com.amplifyframework.statemachine.codegen.data.SignedOutData
import com.amplifyframework.statemachine.codegen.errors.SessionError
import com.amplifyframework.statemachine.codegen.events.AuthorizationEvent
import com.amplifyframework.statemachine.codegen.states.AuthState
import com.amplifyframework.statemachine.codegen.states.AuthenticationState
import com.amplifyframework.statemachine.codegen.states.AuthorizationState
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FetchAuthSessionUseCaseTest {

    private val tokens = CognitoUserPoolTokens(
        idToken = null,
        accessToken = "access-token",
        refreshToken = "refresh-token",
        expiration = 0
    )
    private val signedInData = mockk<SignedInData> { every { cognitoUserPoolTokens } returns tokens }
    private val userPoolCredential = AmplifyCredential.UserPool(signedInData)

    private val stateFlow = MutableStateFlow<AuthState>(
        AuthState.Configured(AuthenticationState.SignedOut(SignedOutData()), AuthorizationState.Configured(), null)
    )

    private val stateMachine: AuthStateMachine = mockk(relaxed = true) {
        every { state } returns stateFlow
        coEvery { getCurrentState() } answers { stateFlow.value }
        mockkStatic("com.amplifyframework.auth.cognito.engine.CredentialValidityKt")
        every { any<AmplifyCredential>().isValid() } returns true
    }

    private val useCase = FetchAuthSessionUseCase(stateMachine)

    @After
    fun tearDown() {
        unmockkStatic("com.amplifyframework.auth.cognito.engine.CredentialValidityKt")
    }

    private fun signedIn(authZState: AuthorizationState) {
        stateFlow.value = AuthState.Configured(AuthenticationState.SignedIn(signedInData, mockk()), authZState, null)
    }

    @Test
    fun `returns the stored credential when it is valid`() = runTest {
        signedIn(AuthorizationState.SessionEstablished(userPoolCredential))

        val session = useCase.execute()

        session shouldBe EngineSession(userPoolCredential)
        session.accessToken shouldBe "access-token"
        verify(exactly = 0) { stateMachine.send(any()) }
    }

    @Test
    fun `refreshes a valid credential when forceRefresh is set`() = runTest {
        signedIn(AuthorizationState.SessionEstablished(userPoolCredential))

        backgroundScope.async { useCase.execute(EngineFetchAuthSessionOptions(forceRefresh = true)) }
        runCurrent()

        verify {
            stateMachine.send(
                withArg<StateMachineEvent> {
                    val event = it.shouldBeInstanceOf<AuthorizationEvent>()
                    event.eventType.shouldBeInstanceOf<AuthorizationEvent.EventType.RefreshSession>()
                }
            )
        }
    }

    @Test
    fun `reports a refused refresh with the stored credential and no access token`() = runTest {
        every { any<AmplifyCredential>().isValid() } returns false
        signedIn(AuthorizationState.SessionEstablished(userPoolCredential))
        val expired = SessionExpiredException()

        val result = backgroundScope.async { useCase.execute() }
        runCurrent()
        signedIn(AuthorizationState.Error(SessionError(expired, userPoolCredential)))
        runCurrent()

        val session = result.await()
        session.credential shouldBe userPoolCredential
        session.error shouldBe expired
        session.isCredentialError shouldBe true
        session.accessToken.shouldBeNull()
        shouldThrow<EngineException.Configuration> { session.requireAccessToken() }
    }

    @Test
    fun `returns a signed-out session without refreshing`() = runTest {
        val signedOut = SignedOutException()
        stateFlow.value = AuthState.Configured(
            AuthenticationState.SignedOut(SignedOutData()),
            AuthorizationState.Error(SessionError(signedOut, AmplifyCredential.Empty)),
            null
        )

        val session = useCase.execute()

        session.error shouldBe signedOut
        verify(exactly = 0) { stateMachine.send(any()) }
    }

    @Test
    fun `throws InvalidState when authorization is not settled`() = runTest {
        stateFlow.value = AuthState.Configured(
            AuthenticationState.SignedOut(SignedOutData()),
            AuthorizationState.NotConfigured(),
            null
        )

        shouldThrow<EngineException.InvalidState> { useCase.execute() }
    }
}
