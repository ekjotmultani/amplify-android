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

import aws.sdk.kotlin.runtime.http.operation.customUserAgentMetadata
import aws.sdk.kotlin.services.cognitoidentity.CognitoIdentityClient
import aws.sdk.kotlin.services.cognitoidentityprovider.CognitoIdentityProviderClient
import aws.sdk.kotlin.services.cognitoidentityprovider.endpoints.CognitoIdentityProviderEndpointProvider
import aws.smithy.kotlin.runtime.client.RequestInterceptorContext
import aws.smithy.kotlin.runtime.client.endpoints.Endpoint
import aws.smithy.kotlin.runtime.http.interceptors.HttpInterceptor
import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.util.setHttpEngine // PR 5: moves to foundation-bridge

/**
 * The AWS SDK clients the engine calls. The plugin's public AWSCognitoAuthService wraps these for getEscapeHatch().
 */
@InternalAmplifyApi
interface CognitoServiceClients {
    val cognitoIdentityProviderClient: CognitoIdentityProviderClient?
    val cognitoIdentityClient: CognitoIdentityClient?
    val customUserAgentPairs: MutableMap<String, String>

    companion object {
        fun fromConfiguration(configuration: EngineConfiguration): CognitoServiceClients {
            val customPairs: MutableMap<String, String> = mutableMapOf()
            val userAgentInterceptor = object : HttpInterceptor {
                override suspend fun modifyBeforeSerialization(context: RequestInterceptorContext<Any>): Any {
                    customPairs.forEach { (key, value) ->
                        context.executionContext.customUserAgentMetadata.add(key, value)
                    }
                    return super.modifyBeforeSerialization(context)
                }
            }

            val cognitoIdentityProviderClient = configuration.userPool?.let { it ->
                CognitoIdentityProviderClient {
                    setHttpEngine()

                    this.region = it.region
                    this.endpointProvider = it.endpoint?.let { endpoint ->
                        CognitoIdentityProviderEndpointProvider { Endpoint(endpoint) }
                    }
                    this.interceptors += userAgentInterceptor
                }
            }

            val cognitoIdentityClient = configuration.identityPool?.let { it ->
                CognitoIdentityClient {
                    setHttpEngine()

                    this.region = it.region
                    this.interceptors += userAgentInterceptor
                }
            }

            return object : CognitoServiceClients {
                override val cognitoIdentityProviderClient = cognitoIdentityProviderClient
                override val cognitoIdentityClient = cognitoIdentityClient
                override val customUserAgentPairs = customPairs
            }
        }
    }
}

@InternalAmplifyApi
fun CognitoServiceClients.requireIdentityClient() = cognitoIdentityProviderClient
    ?: throw EngineException.Configuration(
        EngineException.ConfigurationKind.InvalidUserPool,
        "The user pool configuration is missing or invalid."
    )
