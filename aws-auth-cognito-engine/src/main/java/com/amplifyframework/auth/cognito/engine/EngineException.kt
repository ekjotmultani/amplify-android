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
 * threw before it moved into the engine, with the same message.
 */
@InternalAmplifyApi
sealed class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /**
     * Replaces UnknownException.
     */
    class Unknown(message: String, cause: Throwable? = null) : EngineException(message, cause)
}
