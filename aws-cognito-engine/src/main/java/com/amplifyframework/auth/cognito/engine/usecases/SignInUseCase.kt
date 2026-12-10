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

import android.app.Activity
import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.auth.AuthFactorType // PR 8b: replaced by EngineAuthFactorType
import com.amplifyframework.auth.cognito.engine.AuthStateMachine
import com.amplifyframework.auth.cognito.engine.EngineAuthFlowType
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.sendEventAndGetSignInResult
import com.amplifyframework.auth.result.AuthSignInResult // PR 8b: replaced by EngineSignInStep
import com.amplifyframework.statemachine.codegen.data.SignInData
import com.amplifyframework.statemachine.codegen.events.AuthenticationEvent
import com.amplifyframework.statemachine.codegen.states.AuthenticationState
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull

/**
 * What [SignInUseCase] does when a sign-in is already in progress on this session.
 */
@InternalAmplifyApi
enum class SignInInProgressPolicy {
    /** Cancel the sign-in in progress and start this one. What the plugin has always done, and the default. */
    CancelInProgress,

    /** Throw [EngineException.InvalidState] and leave the sign-in in progress alone. */
    Fail
}

/**
 * Options for [SignInUseCase].
 *
 * @param flowType the authentication flow. The plugin passes its options' flow or, if unset, the configured one
 * @param preferredFirstFactor for USER_AUTH, the first factor to try
 * @param callingActivity the activity to show passkey UI from
 * @param metadata client metadata sent to Lambda triggers
 * @param whenSignInInProgress what to do when a sign-in is already in progress
 */
@InternalAmplifyApi
data class EngineSignInOptions(
    val flowType: EngineAuthFlowType,
    val preferredFirstFactor: AuthFactorType? = null,
    val callingActivity: WeakReference<Activity> = WeakReference(null),
    val metadata: Map<String, String> = emptyMap(),
    val whenSignInInProgress: SignInInProgressPolicy = SignInInProgressPolicy.CancelInProgress
)

/**
 * Signs in. Waits until the state machine allows a sign-in, then returns the next sign-in step or the signed-in
 * result. It never publishes events; the caller does that from the result.
 */
@InternalAmplifyApi
class SignInUseCase(private val stateMachine: AuthStateMachine) {

    /**
     * Thrown when the state machine is already in an error state. The plugin converts [error] with the sign-in
     * fallback message, as its use case did before.
     */
    class PriorStateError(val error: Exception) : Exception(error)

    suspend fun execute(username: String?, password: String?, options: EngineSignInOptions): AuthSignInResult {
        val signInData = signInData(username, password, options)

        waitForStateThatAllowsSignIn(options.whenSignInInProgress)

        val event = AuthenticationEvent(AuthenticationEvent.EventType.SignInRequested(signInData))
        return stateMachine.sendEventAndGetSignInResult(event)
    }

    private fun signInData(username: String?, password: String?, options: EngineSignInOptions): SignInData {
        val metadata = options.metadata
        return when (options.flowType) {
            EngineAuthFlowType.USER_SRP_AUTH -> SignInData.SRPSignInData(
                username = username,
                password = password,
                metadata = metadata,
                authFlowType = EngineAuthFlowType.USER_SRP_AUTH
            )
            EngineAuthFlowType.CUSTOM_AUTH, EngineAuthFlowType.CUSTOM_AUTH_WITHOUT_SRP ->
                SignInData.CustomAuthSignInData(username = username, metadata = metadata)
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
            EngineAuthFlowType.USER_AUTH -> when (options.preferredFirstFactor) {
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
                    preferredChallenge = options.preferredFirstFactor,
                    callingActivity = options.callingActivity,
                    metadata = metadata
                )
            }
        }
    }

    private suspend fun waitForStateThatAllowsSignIn(whenInProgress: SignInInProgressPolicy) {
        stateMachine.state.mapNotNull { authState ->
            when (val authNState = authState.authNState) {
                is AuthenticationState.NotConfigured -> throw EngineException.Configuration(
                    EngineException.ConfigurationKind.InvalidUserPool,
                    INVALID_USER_POOL_MESSAGE
                )
                is AuthenticationState.SignedOut, is AuthenticationState.Configured -> authState
                is AuthenticationState.SignedIn -> throw EngineException.AlreadySignedIn()
                is AuthenticationState.SigningOut -> null
                is AuthenticationState.SigningIn -> when (whenInProgress) {
                    SignInInProgressPolicy.CancelInProgress -> {
                        stateMachine.send(AuthenticationEvent(AuthenticationEvent.EventType.CancelSignIn()))
                        null
                    }
                    SignInInProgressPolicy.Fail -> throw EngineException.InvalidState(SIGN_IN_IN_PROGRESS_MESSAGE)
                }
                is AuthenticationState.Error -> throw PriorStateError(authNState.exception)
                else -> throw EngineException.InvalidState(INVALID_STATE_MESSAGE)
            }
        }.first()
    }

    private companion object {
        const val SIGN_IN_IN_PROGRESS_MESSAGE = "A sign-in is already in progress."
    }
}
