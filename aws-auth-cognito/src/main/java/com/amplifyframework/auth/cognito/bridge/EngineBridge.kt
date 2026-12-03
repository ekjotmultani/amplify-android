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

package com.amplifyframework.auth.cognito.bridge

import com.amplifyframework.AmplifyException
import com.amplifyframework.auth.AuthException
import com.amplifyframework.auth.cognito.AuthConfiguration
import com.amplifyframework.auth.cognito.engine.EngineAuthFlowType
import com.amplifyframework.auth.cognito.engine.EngineConfiguration
import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.engine.EngineIdentityPoolConfiguration
import com.amplifyframework.auth.cognito.engine.EngineOauthConfiguration
import com.amplifyframework.auth.cognito.engine.EngineUserPoolConfiguration
import com.amplifyframework.auth.cognito.engine.EngineWebUIPrompt
import com.amplifyframework.auth.cognito.exceptions.configuration.InvalidOauthConfigurationException
import com.amplifyframework.auth.cognito.exceptions.configuration.InvalidUserPoolConfigurationException
import com.amplifyframework.auth.cognito.exceptions.invalidstate.SignedInException
import com.amplifyframework.auth.cognito.exceptions.service.CodeValidationException
import com.amplifyframework.auth.cognito.exceptions.service.InvalidGrantException
import com.amplifyframework.auth.cognito.exceptions.service.InvalidParameterException
import com.amplifyframework.auth.cognito.exceptions.service.ParseTokenException
import com.amplifyframework.auth.cognito.exceptions.service.UserCancelledException
import com.amplifyframework.auth.cognito.exceptions.webauthn.WebAuthnCredentialAlreadyExistsException
import com.amplifyframework.auth.cognito.exceptions.webauthn.WebAuthnFailedException
import com.amplifyframework.auth.cognito.exceptions.webauthn.WebAuthnNotSupportedException
import com.amplifyframework.auth.cognito.exceptions.webauthn.WebAuthnRpMismatchException
import com.amplifyframework.auth.cognito.options.AuthFlowType
import com.amplifyframework.auth.cognito.options.AuthWebUIPrompt
import com.amplifyframework.auth.exceptions.ConfigurationException
import com.amplifyframework.auth.exceptions.InvalidStateException
import com.amplifyframework.auth.exceptions.NotAuthorizedException
import com.amplifyframework.auth.exceptions.ServiceException
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.SignedOutException
import com.amplifyframework.auth.exceptions.UnknownException
import com.amplifyframework.auth.exceptions.ValidationException

/**
 * Converts engine types to the Amplify types the plugin exposes. This is the only plugin file that maps between
 * the two; each mapping is a total `when`, so adding an engine case fails compilation here until it is mapped.
 */
internal object EngineBridge {

    fun toAuthException(error: EngineException): AuthException = when (error) {
        is EngineException.Service -> error.toServiceException()
        is EngineException.InvalidState -> InvalidStateException(message = error.message.orEmpty())
        is EngineException.AlreadySignedIn -> SignedInException()
        is EngineException.SignedOut -> SignedOutException()
        is EngineException.SessionExpired -> SessionExpiredException(
            message = error.message.orEmpty(),
            cause = error.cause.mapCause()
        )
        is EngineException.NotAuthorized -> NotAuthorizedException(
            message = error.message.orEmpty(),
            cause = error.cause
        )
        is EngineException.Configuration -> when (error.kind) {
            EngineException.ConfigurationKind.Generic -> ConfigurationException(
                error.message.orEmpty(),
                error.recoverySuggestion ?: AmplifyException.TODO_RECOVERY_SUGGESTION
            )
            EngineException.ConfigurationKind.InvalidUserPool -> InvalidUserPoolConfigurationException()
            EngineException.ConfigurationKind.InvalidOauth -> InvalidOauthConfigurationException()
        }
        is EngineException.UserCancelled -> UserCancelledException(
            error.message.orEmpty(),
            error.recoverySuggestion.orEmpty(),
            error.cause
        )
        is EngineException.WebAuthn -> when (error.kind) {
            EngineException.WebAuthnKind.CredentialAlreadyExists -> WebAuthnCredentialAlreadyExistsException(
                error.cause
            )
            EngineException.WebAuthnKind.Failed ->
                WebAuthnFailedException(error.message.orEmpty(), error.recoverySuggestion, error.cause)
            EngineException.WebAuthnKind.NotSupported -> if (error.message.isNullOrEmpty()) {
                WebAuthnNotSupportedException(error.cause)
            } else {
                WebAuthnNotSupportedException(error.message.orEmpty(), error.cause)
            }
            EngineException.WebAuthnKind.RpMismatch -> WebAuthnRpMismatchException(error.cause)
        }
        is EngineException.Validation -> ValidationException(
            error.message.orEmpty(),
            error.recoverySuggestion.orEmpty()
        )
        is EngineException.Unknown -> UnknownException(error.message.orEmpty(), error.cause)
    }

    private fun EngineException.Service.toServiceException(): AuthException = when (kind) {
        EngineException.ServiceKind.Generic -> ServiceException(
            message.orEmpty(),
            recoverySuggestion ?: AmplifyException.TODO_RECOVERY_SUGGESTION,
            cause
        )
        EngineException.ServiceKind.CodeValidation -> CodeValidationException(message.orEmpty())
        EngineException.ServiceKind.ParseToken -> ParseTokenException()
        EngineException.ServiceKind.InvalidGrant -> InvalidGrantException(message.orEmpty(), recoverySuggestion)
        EngineException.ServiceKind.InvalidParameter -> InvalidParameterException(message, cause)
    }

    fun toEngineConfiguration(configuration: AuthConfiguration) = EngineConfiguration(
        userPool = configuration.userPool?.let {
            EngineUserPoolConfiguration(
                region = it.region,
                endpoint = it.endpoint,
                poolId = it.poolId,
                appClient = it.appClient,
                appClientSecret = it.appClientSecret,
                pinpointAppId = it.pinpointAppId
            )
        },
        identityPool = configuration.identityPool?.let {
            EngineIdentityPoolConfiguration(region = it.region, poolId = it.poolId)
        },
        oauth = configuration.oauth?.let {
            EngineOauthConfiguration(
                appClient = it.appClient,
                appSecret = it.appSecret,
                domain = it.domain,
                scopes = it.scopes,
                signInRedirectURI = it.signInRedirectURI,
                signOutRedirectURI = it.signOutRedirectURI
            )
        }
    )

    fun toEngine(flowType: AuthFlowType): EngineAuthFlowType = when (flowType) {
        AuthFlowType.USER_SRP_AUTH -> EngineAuthFlowType.USER_SRP_AUTH
        AuthFlowType.CUSTOM_AUTH -> EngineAuthFlowType.CUSTOM_AUTH
        AuthFlowType.CUSTOM_AUTH_WITH_SRP -> EngineAuthFlowType.CUSTOM_AUTH_WITH_SRP
        AuthFlowType.CUSTOM_AUTH_WITHOUT_SRP -> EngineAuthFlowType.CUSTOM_AUTH_WITHOUT_SRP
        AuthFlowType.USER_PASSWORD_AUTH -> EngineAuthFlowType.USER_PASSWORD_AUTH
        AuthFlowType.USER_AUTH -> EngineAuthFlowType.USER_AUTH
    }

    fun toEngine(prompt: AuthWebUIPrompt): EngineWebUIPrompt = when (prompt) {
        AuthWebUIPrompt.NONE -> EngineWebUIPrompt.NONE
        AuthWebUIPrompt.LOGIN -> EngineWebUIPrompt.LOGIN
        AuthWebUIPrompt.SELECT_ACCOUNT -> EngineWebUIPrompt.SELECT_ACCOUNT
        AuthWebUIPrompt.CONSENT -> EngineWebUIPrompt.CONSENT
    }

    /**
     * Returns [error] with any engine exception converted, for errors the plugin returns inside a result instead of
     * throwing.
     */
    fun mapError(error: Exception): Exception = if (error is EngineException) toAuthException(error) else error

    // A session-expired cause that is itself an engine error (an InvalidGrant from the token endpoint) is mapped
    // first, so the cause has the Amplify type it has today.
    private fun Throwable?.mapCause(): Throwable? = if (this is EngineException) toAuthException(this) else this
}
