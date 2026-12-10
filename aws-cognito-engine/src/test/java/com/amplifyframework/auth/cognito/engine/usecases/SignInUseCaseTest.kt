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
import com.amplifyframework.auth.cognito.engine.EngineAuthFlowType
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.statemachine.codegen.data.SignInData
import com.amplifyframework.statemachine.codegen.data.SignedOutData
import com.amplifyframework.statemachine.codegen.events.AuthenticationEvent
import com.amplifyframework.statemachine.codegen.states.AuthState
import com.amplifyframework.statemachine.codegen.states.AuthenticationState
import com.amplifyframework.statemachine.codegen.states.AuthorizationState
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignInUseCaseTest {
    private val stateFlow = MutableStateFlow(state(AuthenticationState.SignedOut(SignedOutData())))
    private val stateMachine: AuthStateMachine = mockk {
        justRun { send(any()) }
        every { state } returns stateFlow
        coEvery { getCurrentState() } answers { stateFlow.value }
    }
    private val useCase = SignInUseCase(stateMachine)
    private val srp = EngineSignInOptions(flowType = EngineAuthFlowType.USER_SRP_AUTH)

    private fun state(authNState: AuthenticationState): AuthState =
        AuthState.Configured(authNState, AuthorizationState.Configured(), null)

    @Test
    fun `throws a user pool configuration error when not configured`() = runTest {
        stateFlow.value = state(AuthenticationState.NotConfigured())

        val error = shouldThrow<EngineException.Configuration> { useCase.execute("user", "password", srp) }
        error.kind shouldBe EngineException.ConfigurationKind.InvalidUserPool
    }

    @Test
    fun `throws AlreadySignedIn when a user is signed in`() = runTest {
        stateFlow.value = state(AuthenticationState.SignedIn(mockk(), mockk()))

        shouldThrow<EngineException.AlreadySignedIn> { useCase.execute("user", "password", srp) }
    }

    @Test
    fun `reports a prior error state without changing it`() = runTest {
        val prior = RuntimeException("prior")
        stateFlow.value = state(AuthenticationState.Error(prior))

        shouldThrow<SignInUseCase.PriorStateError> { useCase.execute("user", "password", srp) }.error shouldBe prior
    }

    @Test
    fun `sends an SRP sign-in request for USER_SRP_AUTH`() = runTest {
        backgroundScope.async { useCase.execute("user", "password", srp) }
        runCurrent()

        verify {
            stateMachine.send(
                match<AuthenticationEvent> {
                    val type = it.eventType as? AuthenticationEvent.EventType.SignInRequested
                    type?.signInData is SignInData.SRPSignInData
                }
            )
        }
    }

    @Test
    fun `cancels a sign-in in progress by default`() = runTest {
        stateFlow.value = state(AuthenticationState.SigningIn(mockk()))

        backgroundScope.async { useCase.execute("user", "password", srp) }
        runCurrent()

        verify {
            stateMachine.send(match<AuthenticationEvent> { it.eventType is AuthenticationEvent.EventType.CancelSignIn })
        }
    }

    @Test
    fun `fails without cancelling when the policy is Fail`() = runTest {
        stateFlow.value = state(AuthenticationState.SigningIn(mockk()))
        val options = srp.copy(whenSignInInProgress = SignInInProgressPolicy.Fail)

        shouldThrow<EngineException.InvalidState> { useCase.execute("user", "password", options) }
            .shouldBeInstanceOf<EngineException.InvalidState>()
        verify(exactly = 0) { stateMachine.send(any()) }
    }
}
