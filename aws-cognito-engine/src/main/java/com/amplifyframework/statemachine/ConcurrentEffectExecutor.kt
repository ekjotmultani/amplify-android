/*
 * Copyright 2022 Amazon.com, Inc. or its affiliates. All Rights Reserved.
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

package com.amplifyframework.statemachine

import com.amplifyframework.annotations.InternalAmplifyApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Launches each action in its own coroutine in [scope], which the state machine owns and cancels on close.
 */
@InternalAmplifyApi
class ConcurrentEffectExecutor(private val scope: CoroutineScope) : EffectExecutor {
    override fun execute(actions: List<Action>, eventDispatcher: EventDispatcher, environment: Environment) {
        actions.forEach { action ->
            scope.launch {
                action.execute(eventDispatcher, environment)
            }
        }
    }
}
