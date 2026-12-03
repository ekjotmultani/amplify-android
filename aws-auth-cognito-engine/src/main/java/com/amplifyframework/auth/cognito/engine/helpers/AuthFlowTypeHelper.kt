/*
 * Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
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
package com.amplifyframework.auth.cognito.engine.helpers

import aws.sdk.kotlin.services.cognitoidentityprovider.model.AuthFlowType as CognitoAuthFlowType
import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.auth.cognito.engine.EngineAuthFlowType
import com.amplifyframework.statemachine.codegen.data.SignInMethod

@InternalAmplifyApi
fun EngineAuthFlowType.toCognitoType() = when (this) {
    EngineAuthFlowType.USER_SRP_AUTH -> CognitoAuthFlowType.UserSrpAuth
    EngineAuthFlowType.CUSTOM_AUTH -> CognitoAuthFlowType.CustomAuth
    EngineAuthFlowType.CUSTOM_AUTH_WITH_SRP -> CognitoAuthFlowType.CustomAuth
    EngineAuthFlowType.CUSTOM_AUTH_WITHOUT_SRP -> CognitoAuthFlowType.CustomAuth
    EngineAuthFlowType.USER_PASSWORD_AUTH -> CognitoAuthFlowType.UserPasswordAuth
    EngineAuthFlowType.USER_AUTH -> CognitoAuthFlowType.UserAuth
}

@InternalAmplifyApi
fun EngineAuthFlowType.toSignInMethod() = when (this) {
    EngineAuthFlowType.USER_SRP_AUTH -> SignInMethod.ApiBased(SignInMethod.ApiBased.AuthType.USER_SRP_AUTH)
    EngineAuthFlowType.CUSTOM_AUTH -> SignInMethod.ApiBased(SignInMethod.ApiBased.AuthType.CUSTOM_AUTH)
    EngineAuthFlowType.CUSTOM_AUTH_WITH_SRP -> SignInMethod.ApiBased(SignInMethod.ApiBased.AuthType.CUSTOM_AUTH)
    EngineAuthFlowType.CUSTOM_AUTH_WITHOUT_SRP -> SignInMethod.ApiBased(SignInMethod.ApiBased.AuthType.CUSTOM_AUTH)
    EngineAuthFlowType.USER_PASSWORD_AUTH -> SignInMethod.ApiBased(SignInMethod.ApiBased.AuthType.USER_PASSWORD_AUTH)
    EngineAuthFlowType.USER_AUTH -> SignInMethod.ApiBased(SignInMethod.ApiBased.AuthType.USER_AUTH)
}
