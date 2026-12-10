/*
 * Copyright 2025 Amazon.com, Inc. or its affiliates. All Rights Reserved.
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
import com.amplifyframework.auth.cognito.bridge.EngineBridge
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.usecases.EngineSignInOptions
import com.amplifyframework.auth.cognito.engine.usecases.SignInUseCase as EngineSignInUseCase
import com.amplifyframework.auth.cognito.options.AWSCognitoAuthSignInOptions
import com.amplifyframework.auth.cognito.toAuthException
import com.amplifyframework.auth.options.AuthSignInOptions
import com.amplifyframework.auth.plugins.core.AuthHubEventEmitter
import com.amplifyframework.auth.result.AuthSignInResult

/**
 * Converts the options in, maps engine errors to Amplify exceptions, and publishes SIGNED_IN.
 */
internal class SignInUseCase(
    private val signIn: EngineSignInUseCase,
    private val configuration: AuthConfiguration,
    private val hubEmitter: AuthHubEventEmitter = AuthHubEventEmitter()
) {
    suspend fun execute(
        username: String?,
        password: String?,
        options: AuthSignInOptions = AuthSignInOptions.defaults()
    ): AuthSignInResult {
        val cognitoOptions = options as? AWSCognitoAuthSignInOptions ?: AWSCognitoAuthSignInOptions.builder().build()
        val engineOptions = EngineSignInOptions(
            flowType = EngineBridge.toEngine(cognitoOptions.authFlowType ?: configuration.authFlowType),
            preferredFirstFactor = cognitoOptions.preferredFirstFactor,
            callingActivity = cognitoOptions.callingActivity,
            metadata = cognitoOptions.metadata
        )

        val result = try {
            signIn.execute(username, password, engineOptions)
        } catch (e: EngineSignInUseCase.PriorStateError) {
            throw e.error.toAuthException("Sign in failed.")
        } catch (e: EngineException) {
            throw EngineBridge.toAuthException(e)
        }

        if (result.isSignedIn) {
            hubEmitter.sendHubEvent(AuthChannelEventName.SIGNED_IN.toString())
        }

        return result
    }
}
