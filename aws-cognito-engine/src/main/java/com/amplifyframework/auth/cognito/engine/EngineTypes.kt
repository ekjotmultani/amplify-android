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
 * Engine copy of the plugin's AuthFlowType. The plugin maps between the two in EngineBridge.
 */
@InternalAmplifyApi
enum class EngineAuthFlowType {
    USER_SRP_AUTH,
    CUSTOM_AUTH,
    CUSTOM_AUTH_WITH_SRP,
    CUSTOM_AUTH_WITHOUT_SRP,
    USER_PASSWORD_AUTH,
    USER_AUTH
}

/**
 * Engine copy of the plugin's AuthWebUIPrompt, with the value sent in the authorize request.
 */
@InternalAmplifyApi
enum class EngineWebUIPrompt(val value: String) {
    NONE("none"),
    LOGIN("login"),
    SELECT_ACCOUNT("select_account"),
    CONSENT("consent")
}
