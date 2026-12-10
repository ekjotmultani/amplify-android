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

import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.auth.cognito.engine.AuthStateMachine
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.isValid
import com.amplifyframework.auth.exceptions.SignedOutException // PR 8a: replaced by EngineException.SignedOut
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential
import com.amplifyframework.statemachine.codegen.errors.SessionError
import com.amplifyframework.statemachine.codegen.events.AuthorizationEvent
import com.amplifyframework.statemachine.codegen.states.AuthorizationState
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onSubscription

/**
 * Options for [FetchAuthSessionUseCase].
 *
 * @param forceRefresh refresh the session even if the stored credential is still valid
 */
@InternalAmplifyApi
data class EngineFetchAuthSessionOptions(val forceRefresh: Boolean = false)

/**
 * The result of [FetchAuthSessionUseCase]: a credential, and the error from fetching it if any.
 *
 * @param isCredentialError true when [error] came from fetching or refreshing [credential]. False when authorization
 * itself failed, in which case [credential] is empty.
 */
@InternalAmplifyApi
data class EngineSession(
    val credential: AmplifyCredential,
    val error: Exception? = null,
    val isCredentialError: Boolean = error != null
) {
    /**
     * The user pool access token, or null when the session has none or fetching it failed. A signed-out error still
     * carries the stored tokens, as the plugin's session object does.
     */
    val accessToken: String?
        get() {
            if (error != null && error !is SignedOutException) return null
            return when (credential) {
                is AmplifyCredential.UserPool -> credential.signedInData.cognitoUserPoolTokens.accessToken?.tokenValue
                is AmplifyCredential.UserAndIdentityPool ->
                    credential.signedInData.cognitoUserPoolTokens.accessToken?.tokenValue
                else -> null
            }
        }
}

/**
 * Returns the access token, or throws the error the plugin threw before when there is none.
 */
@InternalAmplifyApi
fun EngineSession.requireAccessToken(): String = accessToken ?: throw EngineException.Configuration(
    EngineException.ConfigurationKind.InvalidUserPool,
    INVALID_USER_POOL_MESSAGE
)

/**
 * Returns the current session, fetching, refreshing or re-federating it as needed.
 *
 * The result says what happened, including a refused refresh, and the caller decides what to report. The plugin
 * publishes SESSION_EXPIRED when the error is a session expiry.
 */
@InternalAmplifyApi
class FetchAuthSessionUseCase(private val stateMachine: AuthStateMachine) {

    suspend fun execute(options: EngineFetchAuthSessionOptions = EngineFetchAuthSessionOptions()): EngineSession {
        val currentState = stateMachine.getCurrentState()

        return when (val authZState = currentState.authZState) {
            is AuthorizationState.Configured -> {
                val event = AuthorizationEvent(AuthorizationEvent.EventType.FetchUnAuthSession)
                waitForSession(event)
            }
            is AuthorizationState.SessionEstablished -> {
                val credential = authZState.amplifyCredential
                if (credential.isValid() && !options.forceRefresh) {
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
}

// The default messages of the InvalidStateException and InvalidUserPoolConfigurationException the use cases threw
// before.
internal const val INVALID_STATE_MESSAGE = "Auth state is an invalid state, cannot process the request."
internal const val INVALID_USER_POOL_MESSAGE = "The user pool configuration is missing or invalid."
