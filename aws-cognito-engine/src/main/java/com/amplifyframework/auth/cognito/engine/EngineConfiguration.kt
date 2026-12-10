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
 * The configuration fields the engine reads. The plugin builds it from its AuthConfiguration in EngineBridge.
 */
@InternalAmplifyApi
data class EngineConfiguration(
    val userPool: EngineUserPoolConfiguration?,
    val identityPool: EngineIdentityPoolConfiguration?,
    val oauth: EngineOauthConfiguration?
)

@InternalAmplifyApi
data class EngineUserPoolConfiguration(
    val region: String?,
    val endpoint: String?,
    val poolId: String?,
    val appClient: String?,
    val appClientSecret: String?,
    val pinpointAppId: String?
)

@InternalAmplifyApi
data class EngineIdentityPoolConfiguration(val region: String?, val poolId: String?)

@InternalAmplifyApi
data class EngineOauthConfiguration(
    val appClient: String,
    val appSecret: String?,
    val domain: String,
    val scopes: Set<String>,
    val signInRedirectURI: String,
    val signOutRedirectURI: String
)
