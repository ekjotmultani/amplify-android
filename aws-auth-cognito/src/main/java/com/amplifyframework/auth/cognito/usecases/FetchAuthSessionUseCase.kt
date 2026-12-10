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
import com.amplifyframework.auth.cognito.AWSCognitoAuthSession
import com.amplifyframework.auth.cognito.bridge.EngineBridge
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.usecases.EngineFetchAuthSessionOptions
import com.amplifyframework.auth.cognito.engine.usecases.FetchAuthSessionUseCase as EngineFetchAuthSessionUseCase
import com.amplifyframework.auth.cognito.exceptions.service.InvalidAccountTypeException
import com.amplifyframework.auth.cognito.getCognitoSession
import com.amplifyframework.auth.cognito.toAuthException
import com.amplifyframework.auth.exceptions.ConfigurationException
import com.amplifyframework.auth.exceptions.NotAuthorizedException
import com.amplifyframework.auth.exceptions.ServiceException
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.SignedOutException
import com.amplifyframework.auth.options.AuthFetchSessionOptions
import com.amplifyframework.auth.plugins.core.AuthHubEventEmitter

/**
 * Converts the options in and the engine session out, and publishes SESSION_EXPIRED when a refresh was refused.
 */
internal class FetchAuthSessionUseCase(
    private val fetchAuthSession: EngineFetchAuthSessionUseCase,
    private val emitter: AuthHubEventEmitter = AuthHubEventEmitter()
) {
    suspend fun execute(options: AuthFetchSessionOptions = AuthFetchSessionOptions.defaults()): AWSCognitoAuthSession {
        val session = try {
            fetchAuthSession.execute(EngineFetchAuthSessionOptions(forceRefresh = options.forceRefresh))
        } catch (e: EngineException) {
            throw EngineBridge.toAuthException(e)
        }
        val error = session.error ?: return session.credential.getCognitoSession()

        if (!session.isCredentialError) {
            val errorResult = when (error) {
                is ConfigurationException -> InvalidAccountTypeException(error)
                else -> error.toAuthException("Fetch auth session failed.")
            }
            return session.credential.getCognitoSession(errorResult)
        }

        return when (val mapped = EngineBridge.mapError(error)) {
            is SignedOutException -> session.credential.getCognitoSession(mapped)
            is SessionExpiredException -> {
                emitter.sendHubEvent(AuthChannelEventName.SESSION_EXPIRED.toString())
                session.credential.getCognitoSession(mapped)
            }
            is ServiceException -> session.credential.getCognitoSession(mapped)
            is NotAuthorizedException -> session.credential.getCognitoSession(mapped)
            else -> session.credential.getCognitoSession(mapped.toAuthException("Fetch auth session failed."))
        }
    }
}
