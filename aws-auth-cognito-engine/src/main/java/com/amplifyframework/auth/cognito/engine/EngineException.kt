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

/**
 * Errors raised by engine code. The Auth plugin maps each case back to the Amplify exception that the same code
 * threw before it moved into the engine, with the same message and recovery suggestion.
 *
 * Cognito SDK exceptions are not wrapped: they pass through the engine unchanged and the plugin converts them as
 * it does today. CredentialStoreError is also unchanged.
 */
@InternalAmplifyApi
sealed class EngineException(
    message: String,
    val recoverySuggestion: String? = null,
    cause: Throwable? = null
) : Exception(message, cause) {

    /**
     * Replaces the base ServiceException thrown by actions and helpers, and the four ServiceException subclasses
     * that engine code builds itself.
     */
    class Service(
        val kind: ServiceKind,
        message: String,
        recoverySuggestion: String? = null,
        cause: Throwable? = null
    ) : EngineException(message, recoverySuggestion, cause)

    @InternalAmplifyApi
    enum class ServiceKind {
        Generic,
        CodeValidation,
        ParseToken,
        InvalidGrant,
        InvalidParameter
    }

    /**
     * Replaces InvalidStateException.
     */
    class InvalidState(message: String) : EngineException(message)

    /**
     * Replaces SignedInException, which sign-in threw when a user was already signed in.
     */
    class AlreadySignedIn : EngineException("There is already a user signed in.")

    /**
     * Replaces SignedOutException.
     */
    class SignedOut : EngineException("You are currently signed out.")

    /**
     * Replaces SessionExpiredException.
     */
    class SessionExpired(message: String, cause: Throwable? = null) : EngineException(message, cause = cause)

    /**
     * Replaces the Amplify NotAuthorizedException.
     */
    class NotAuthorized(message: String, cause: Throwable? = null) : EngineException(message, cause = cause)

    /**
     * Replaces ConfigurationException, InvalidUserPoolConfigurationException and InvalidOauthConfigurationException.
     */
    class Configuration(
        val kind: ConfigurationKind,
        message: String,
        recoverySuggestion: String? = null
    ) : EngineException(message, recoverySuggestion)

    @InternalAmplifyApi
    enum class ConfigurationKind {
        Generic,
        InvalidUserPool,
        InvalidOauth
    }

    /**
     * Replaces UserCancelledException.
     */
    class UserCancelled(message: String, recoverySuggestion: String, cause: Throwable? = null) :
        EngineException(message, recoverySuggestion, cause)

    /**
     * Replaces the four WebAuthn exceptions. [message] is used only by [WebAuthnKind.Failed] and
     * [WebAuthnKind.NotSupported]; the other two have fixed messages.
     */
    class WebAuthn(
        val kind: WebAuthnKind,
        message: String = "",
        recoverySuggestion: String? = null,
        cause: Throwable? = null
    ) : EngineException(message, recoverySuggestion, cause)

    @InternalAmplifyApi
    enum class WebAuthnKind {
        CredentialAlreadyExists,
        Failed,
        NotSupported,
        RpMismatch
    }

    /**
     * Replaces ValidationException.
     */
    class Validation(message: String, recoverySuggestion: String) : EngineException(message, recoverySuggestion)

    /**
     * Replaces UnknownException.
     */
    class Unknown(message: String, cause: Throwable? = null) : EngineException(message, cause = cause)
}
