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

import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.auth.cognito.engine.usecases.FetchAuthSessionUseCase
import com.amplifyframework.auth.cognito.engine.usecases.RememberDeviceUseCase
import com.amplifyframework.auth.cognito.engine.usecases.SignInUseCase
import com.amplifyframework.auth.cognito.engine.usecases.UpdatePasswordUseCase
import com.amplifyframework.statemachine.codegen.events.AuthEvent

/**
 * One Cognito auth session: its environment and state machine, and the engine use cases that run against them.
 *
 * The plugin builds one in configure() and closes it on re-configure. Each operation is its own use case class, built
 * here with the use cases it composes. The plugin wraps the ones whose options or results need Amplify types.
 *
 * Only some use cases are here so far; the others are still plugin classes.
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

    fun signIn() = SignInUseCase(stateMachine)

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
}
