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
import com.amplifyframework.auth.exceptions.SignedOutException // PR 8a: replaced by EngineException.SignedOut
import com.amplifyframework.auth.result.AuthSignInResult // PR 8b: replaced by EngineSignInStep
import com.amplifyframework.statemachine.StateMachineEvent
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential
import com.amplifyframework.statemachine.codegen.data.SignInData
import com.amplifyframework.statemachine.codegen.errors.SessionError
import com.amplifyframework.statemachine.codegen.events.AuthenticationEvent
import com.amplifyframework.statemachine.codegen.events.AuthorizationEvent
import com.amplifyframework.statemachine.codegen.states.AuthenticationState
import com.amplifyframework.statemachine.codegen.states.AuthorizationState
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription

/**
 * The Cognito auth protocol: which events to send, which states to wait for and what they mean. The Auth plugin's
 * use cases call these functions and convert the results to Amplify types; a standalone client would call them
 * directly.
 *
 * Only signIn and fetchAuthSession are here so far. The other use cases still drive the state machine themselves.
 */
@InternalAmplifyApi
class CognitoAuthEngine(val stateMachine: AuthStateMachine) {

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

    /**
     * Returns the current session, fetching, refreshing or re-federating it as needed.
     */
    suspend fun fetchAuthSession(forceRefresh: Boolean): EngineSession {
        val currentState = stateMachine.getCurrentState()

        return when (val authZState = currentState.authZState) {
            is AuthorizationState.Configured -> {
                val event = AuthorizationEvent(AuthorizationEvent.EventType.FetchUnAuthSession)
                waitForSession(event)
            }
            is AuthorizationState.SessionEstablished -> {
                val credential = authZState.amplifyCredential
                if (credential.isValid() && !forceRefresh) {
                    EngineSession(credential)
                } else {
                    waitForSession(refreshSessionEvent(credential))
                }
            }
            is AuthorizationState.Error -> {
                when (val error = authZState.exception) {
                    is SessionError -> when (val exception = error.exception) {
                        // A signed-out session has no credentials to refresh; return it directly.
                        is SignedOutException -> EngineSession(error.amplifyCredential, exception)
                        else -> waitForSession(refreshSessionEvent(error.amplifyCredential))
                    }
                    else -> throw EngineException.InvalidState(INVALID_STATE_MESSAGE)
                }
            }
            else -> throw EngineException.InvalidState(INVALID_STATE_MESSAGE)
        }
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

    private fun refreshSessionEvent(credential: AmplifyCredential): AuthorizationEvent =
        if (credential is AmplifyCredential.IdentityPoolFederated) {
            AuthorizationEvent(
                AuthorizationEvent.EventType.StartFederationToIdentityPool(
                    credential.federatedToken,
                    credential.identityId,
                    credential
                )
            )
        } else {
            AuthorizationEvent(AuthorizationEvent.EventType.RefreshSession(credential))
        }

    private suspend fun waitForSession(event: AuthorizationEvent): EngineSession = stateMachine.state
        .onSubscription { stateMachine.send(event) }
        .drop(1)
        .mapNotNull { authState ->
            when (val authZState = authState.authZState) {
                is AuthorizationState.SessionEstablished -> EngineSession(authZState.amplifyCredential)
                is AuthorizationState.Error -> when (val error = authZState.exception) {
                    is SessionError -> EngineSession(error.amplifyCredential, error.exception)
                    else -> EngineSession(AmplifyCredential.Empty, error, isCredentialError = false)
                }
                else -> null
            }
        }.first()

    private companion object {
        // The default message of the InvalidStateException the use cases threw before.
        const val INVALID_STATE_MESSAGE = "Auth state is an invalid state, cannot process the request."
    }
}

/**
 * The result of [CognitoAuthEngine.fetchAuthSession]: a credential, and the error from fetching it if any.
 *
 * @param isCredentialError true when [error] came from fetching or refreshing [credential]. False when authorization
 * itself failed, in which case [credential] is empty.
 */
@InternalAmplifyApi
data class EngineSession(
    val credential: AmplifyCredential,
    val error: Exception? = null,
    val isCredentialError: Boolean = error != null
)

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
