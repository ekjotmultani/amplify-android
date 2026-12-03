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

import com.amplifyframework.auth.cognito.engine.EngineException
import com.amplifyframework.auth.cognito.exceptions.configuration.InvalidUserPoolConfigurationException
import com.amplifyframework.auth.cognito.exceptions.service.ParseTokenException
import com.amplifyframework.auth.cognito.exceptions.service.UserCancelledException
import com.amplifyframework.auth.cognito.exceptions.webauthn.WebAuthnRpMismatchException
import com.amplifyframework.auth.cognito.toAuthException
import com.amplifyframework.auth.exceptions.InvalidStateException
import com.amplifyframework.auth.exceptions.ServiceException
import com.amplifyframework.auth.exceptions.SessionExpiredException
import com.amplifyframework.auth.exceptions.SignedOutException
import com.amplifyframework.auth.exceptions.UnknownException
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.Test

class EngineBridgeTest {

    @Test
    fun `generic service error maps to the base ServiceException with its message`() {
        val mapped = EngineException.Service(EngineException.ServiceKind.Generic, "boom", "retry").toAuthException("x")

        mapped::class shouldBe ServiceException::class
        mapped.message shouldBe "boom"
        mapped.recoverySuggestion shouldBe "retry"
    }

    @Test
    fun `service kinds map to their subclasses`() {
        EngineException.Service(EngineException.ServiceKind.ParseToken, "Failed to parse token")
            .toAuthException("x")
            .shouldBeInstanceOf<ParseTokenException>()
    }

    @Test
    fun `state, session and cancellation errors keep their types and messages`() {
        EngineException.InvalidState("bad state").toAuthException("x").apply {
            shouldBeInstanceOf<InvalidStateException>()
            message shouldBe "bad state"
        }
        EngineException.SignedOut().toAuthException("x").shouldBeInstanceOf<SignedOutException>()
        EngineException.SessionExpired("expired").toAuthException("x").shouldBeInstanceOf<SessionExpiredException>()
        EngineException.UserCancelled("cancelled", "try again").toAuthException("x").apply {
            shouldBeInstanceOf<UserCancelledException>()
            recoverySuggestion shouldBe "try again"
        }
    }

    @Test
    fun `configuration and webauthn kinds map to their exceptions`() {
        EngineException.Configuration(EngineException.ConfigurationKind.InvalidUserPool, "")
            .toAuthException("x")
            .shouldBeInstanceOf<InvalidUserPoolConfigurationException>()
        EngineException.WebAuthn(EngineException.WebAuthnKind.RpMismatch)
            .toAuthException("x")
            .shouldBeInstanceOf<WebAuthnRpMismatchException>()
    }

    @Test
    fun `unknown keeps message and cause`() {
        val cause = IllegalStateException()
        val mapped = EngineException.Unknown("Not a JSON web token. Error in parsing JSON", cause).toAuthException("x")

        mapped.shouldBeInstanceOf<UnknownException>()
        mapped.message shouldBe "Not a JSON web token. Error in parsing JSON"
        mapped.cause shouldBe cause
    }
}
