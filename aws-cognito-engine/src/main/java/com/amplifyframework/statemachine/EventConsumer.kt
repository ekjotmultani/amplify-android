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
package com.amplifyframework.statemachine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch

/**
 * Hands items to [handler] one at a time, in the order they were sent, from a single coroutine in [scope].
 *
 * [send] never suspends or blocks: items wait in an unlimited channel. Because one coroutine reads the channel and
 * calls [handler] in a loop, an item is fully handled before the next one starts, even if [handler] suspends. After
 * [close], items already queued are not handled and new items are dropped. Cancelling [scope] also stops the
 * consumer. Each item that is queued but never handled is passed to [onUndelivered], so a caller waiting on it can
 * be released.
 */
internal class EventConsumer<T : Any>(
    scope: CoroutineScope,
    onUndelivered: (T) -> Unit = {},
    private val handler: suspend (T) -> Unit
) {
    private val channel = Channel<T>(Channel.UNLIMITED, onUndeliveredElement = onUndelivered)

    init {
        scope.launch {
            // consumeEach cancels the channel if this coroutine ends, so no queued item is left without a reader.
            channel.consumeEach { item ->
                handler(item)
            }
        }
    }

    /**
     * Queues [item]. Returns false if the consumer is closed.
     */
    fun send(item: T): Boolean = channel.trySend(item).isSuccess

    /**
     * Stops accepting items and drops those not yet handled.
     */
    fun close() {
        channel.cancel()
    }
}
