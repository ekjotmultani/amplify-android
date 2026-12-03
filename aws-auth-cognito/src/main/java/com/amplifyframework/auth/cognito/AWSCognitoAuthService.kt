/*
 * Copyright 2023 Amazon.com, Inc. or its affiliates. All Rights Reserved.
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

package com.amplifyframework.auth.cognito

import aws.sdk.kotlin.services.cognitoidentity.CognitoIdentityClient
import aws.sdk.kotlin.services.cognitoidentityprovider.CognitoIdentityProviderClient
import com.amplifyframework.auth.cognito.engine.CognitoServiceClients
import com.amplifyframework.auth.cognito.engine.EngineBridge
import com.amplifyframework.auth.cognito.exceptions.configuration.InvalidUserPoolConfigurationException

interface AWSCognitoAuthService {
    val cognitoIdentityProviderClient: CognitoIdentityProviderClient?
    val cognitoIdentityClient: CognitoIdentityClient?
    val customUserAgentPairs: MutableMap<String, String>

    companion object {
        internal fun fromConfiguration(configuration: AuthConfiguration): AWSCognitoAuthService =
            CognitoServiceClients.fromConfiguration(EngineBridge.toEngineConfiguration(configuration)).toAuthService()
    }
}

/**
 * The public escape-hatch view of the engine's SDK clients.
 */
internal fun CognitoServiceClients.toAuthService(): AWSCognitoAuthService = object : AWSCognitoAuthService {
    override val cognitoIdentityProviderClient = this@toAuthService.cognitoIdentityProviderClient
    override val cognitoIdentityClient = this@toAuthService.cognitoIdentityClient
    override val customUserAgentPairs = this@toAuthService.customUserAgentPairs
}

internal fun AWSCognitoAuthService.requireIdentityClient() =
    cognitoIdentityProviderClient ?: throw InvalidUserPoolConfigurationException()
