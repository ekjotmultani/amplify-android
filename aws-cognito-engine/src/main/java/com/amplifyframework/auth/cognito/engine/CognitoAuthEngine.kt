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

package com.amplifyframework.auth.cognito.engine

import android.app.Activity
import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.auth.AuthFactorType // PR 8b: replaced by EngineAuthFactorType
import com.amplifyframework.auth.cognito.engine.helpers.UserPoolSignInHelper
import com.amplifyframework.auth.cognito.engine.usecases.FetchAuthSessionUseCase
import com.amplifyframework.auth.cognito.engine.usecases.INVALID_STATE_MESSAGE
import com.amplifyframework.auth.cognito.engine.usecases.RememberDeviceUseCase
import com.amplifyframework.auth.cognito.engine.usecases.UpdatePasswordUseCase
import com.amplifyframework.auth.result.AuthSignInResult // PR 8b: replaced by EngineSignInStep
import com.amplifyframework.statemachine.StateMachineEvent
import com.amplifyframework.statemachine.codegen.data.SignInData
import com.amplifyframework.statemachine.codegen.events.AuthEvent
import com.amplifyframework.statemachine.codegen.events.AuthenticationEvent
import com.amplifyframework.statemachine.codegen.states.AuthenticationState
import com.amplifyframework.statemachine.codegen.states.AuthorizationState
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription

/**
 * One Cognito auth session: its environment and state machine, and the engine use cases that run against them.
 *
 * The plugin builds one in configure() and closes it on re-configure. Each use case is its own class, built here;
 * the plugin wraps the ones whose inputs or results need Amplify types.
 *
 * signIn is still a function here until it becomes the engine SignInUseCase.
 */
@InternalAmplifyApi
class CognitoAuthEngine(val environment: AuthEnvironment, val stateMachine: AuthStateMachine) {

    /**
     * Starts configuring the state machine with the environment's configuration. Configuration finishes
     * asynchronously; wait for AuthState.Configured or AuthState.Error.
     */
    fun configure() {
        stateMachine.send(AuthEvent(AuthEvent.EventType.ConfigureAuth(environment.configuration)))
    }

    /**
     * Stops the state machine and cancels its running actions. The engine cannot be used afterwards.
     */
    fun close() {
        stateMachine.close()
    }

    fun fetchAuthSession() = FetchAuthSessionUseCase(stateMachine)

    fun updatePassword() = UpdatePasswordUseCase(
        client = environment.requireIdentityProviderClient(),
        fetchAuthSession = fetchAuthSession(),
        stateMachine = stateMachine
    )

    fun rememberDevice() = RememberDeviceUseCase(
        client = environment.requireIdentityProviderClient(),
        fetchAuthSession = fetchAuthSession(),
        stateMachine = stateMachine,
        environment = environment
    )

    /**
     * Thrown by [signIn] when the state machine is already in an error state. The plugin converts [error] with the
     * sign-in fallback message, as the use case did before.
     */
    class PriorStateError(val error: Exception) : Exception(error)

    /**
     * Signs in with the given flow. Waits until the state machine allows a sign-in, cancelling one in progress.
     */
    suspend fun signIn(
        username: String?,
        password: String?,
        flowType: EngineAuthFlowType,
        preferredFirstFactor: AuthFactorType?,
        callingActivity: WeakReference<Activity>,
        metadata: Map<String, String>
    ): AuthSignInResult {
        val signInData = signInData(username, password, flowType, preferredFirstFactor, callingActivity, metadata)

        waitForStateThatAllowsSignIn()

        val event = AuthenticationEvent(AuthenticationEvent.EventType.SignInRequested(signInData))
        return stateMachine.sendEventAndGetSignInResult(event)
    }

    private fun signInData(
        username: String?,
        password: String?,
        flowType: EngineAuthFlowType,
        preferredFirstFactor: AuthFactorType?,
        callingActivity: WeakReference<Activity>,
        metadata: Map<String, String>
    ): SignInData = when (flowType) {
        EngineAuthFlowType.USER_SRP_AUTH -> SignInData.SRPSignInData(
            username = username,
            password = password,
            metadata = metadata,
            authFlowType = EngineAuthFlowType.USER_SRP_AUTH
        )
        EngineAuthFlowType.CUSTOM_AUTH, EngineAuthFlowType.CUSTOM_AUTH_WITHOUT_SRP -> SignInData.CustomAuthSignInData(
            username = username,
            metadata = metadata
        )
        EngineAuthFlowType.CUSTOM_AUTH_WITH_SRP -> SignInData.CustomSRPAuthSignInData(
            username = username,
            password = password,
            metadata = metadata
        )
        EngineAuthFlowType.USER_PASSWORD_AUTH -> SignInData.MigrationAuthSignInData(
            username = username,
            password = password,
            metadata = metadata,
            authFlowType = EngineAuthFlowType.USER_PASSWORD_AUTH
        )
        EngineAuthFlowType.USER_AUTH -> when (preferredFirstFactor) {
            AuthFactorType.PASSWORD -> SignInData.MigrationAuthSignInData(
                username = username,
                password = password,
                metadata = metadata,
                authFlowType = EngineAuthFlowType.USER_AUTH
            )
            AuthFactorType.PASSWORD_SRP -> SignInData.SRPSignInData(
                username = username,
                password = password,
                metadata = metadata,
                authFlowType = EngineAuthFlowType.USER_AUTH
            )
            else -> SignInData.UserAuthSignInData(
                username = username,
                preferredChallenge = preferredFirstFactor,
                callingActivity = callingActivity,
                metadata = metadata
            )
        }
    }

    private suspend fun waitForStateThatAllowsSignIn() {
        stateMachine.state.mapNotNull { authState ->
            when (val authNState = authState.authNState) {
                is AuthenticationState.NotConfigured -> throw EngineException.Configuration(
                    EngineException.ConfigurationKind.InvalidUserPool,
                    "The user pool configuration is missing or invalid."
                )
                is AuthenticationState.SignedOut, is AuthenticationState.Configured -> authState
                is AuthenticationState.SignedIn -> throw EngineException.AlreadySignedIn()
                is AuthenticationState.SigningOut -> null
                is AuthenticationState.SigningIn -> {
                    // Cancel the sign in
                    stateMachine.send(AuthenticationEvent(AuthenticationEvent.EventType.CancelSignIn()))
                    null
                }
                is AuthenticationState.Error -> throw PriorStateError(authNState.exception)
                else -> throw EngineException.InvalidState(INVALID_STATE_MESSAGE)
            }
        }.first()
    }
}

/**
 * Sends [event] and waits for the next sign-in step or for the signed-in state.
 */
@InternalAmplifyApi
suspend fun AuthStateMachine.sendEventAndGetSignInResult(event: StateMachineEvent): AuthSignInResult = state
    .onSubscription { send(event) }
    .drop(1) // Ignore current state
    .mapNotNull { authState ->
        val authNState = authState.authNState
        val authZState = authState.authZState
        when {
            authNState is AuthenticationState.Error -> throw authNState.exception
            authNState is AuthenticationState.SigningIn -> UserPoolSignInHelper.checkNextStep(
                signInState = authNState.signInState
            )
            authNState is AuthenticationState.SignedIn &&
                authZState is AuthorizationState.SessionEstablished -> UserPoolSignInHelper.signedInResult()
            else -> null
        }
    }.first()
