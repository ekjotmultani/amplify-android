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
import com.amplifyframework.auth.cognito.engine.helpers.SessionHelper
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential

/**
 * True when the credential's tokens and AWS credentials have not expired.
 */
@InternalAmplifyApi
fun AmplifyCredential.isValid(): Boolean = when (this) {
    is AmplifyCredential.UserPool -> SessionHelper.isValidTokens(signedInData.cognitoUserPoolTokens)
    is AmplifyCredential.UserAndIdentityPool ->
        SessionHelper.isValidTokens(signedInData.cognitoUserPoolTokens) && SessionHelper.isValidSession(credentials)
    is AmplifyCredential.IdentityPoolTypeCredential -> SessionHelper.isValidSession(credentials)
    else -> false
}
