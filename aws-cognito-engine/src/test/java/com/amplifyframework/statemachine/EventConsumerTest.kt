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

import io.kotest.matchers.shouldBe
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Test

class EventConsumerTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `items from each sender are handled in the order sent under load`() = runBlocking<Unit> {
        val senders = 8
        val perSender = 2_000
        val handled = Collections.synchronizedList(mutableListOf<Pair<Int, Int>>())
        val done = CompletableDeferred<Unit>()
        val consumer = EventConsumer<Pair<Int, Int>>(scope) { item ->
            handled += item
            if (handled.size == senders * perSender) done.complete(Unit)
        }

        (0 until senders).map { sender ->
            async(Dispatchers.Default) {
                repeat(perSender) { consumer.send(sender to it) shouldBe true }
            }
        }.awaitAll()
        withTimeout(10_000) { done.await() }

        val snapshot = synchronized(handled) { handled.toList() }
        snapshot.size shouldBe senders * perSender
        for (sender in 0 until senders) {
            snapshot.filter { it.first == sender }.map { it.second } shouldBe (0 until perSender).toList()
        }
    }

    @Test
    fun `items sent from one thread are handled in exactly that order`() = runBlocking<Unit> {
        val count = 10_000
        val handled = Collections.synchronizedList(mutableListOf<Int>())
        val done = CompletableDeferred<Unit>()
        val consumer = EventConsumer<Int>(scope) {
            handled += it
            if (it == count - 1) done.complete(Unit)
        }

        repeat(count) { consumer.send(it) }
        withTimeout(10_000) { done.await() }

        handled.toList() shouldBe (0 until count).toList()
    }

    @Test
    fun `a handler that suspends finishes before the next item starts`() = runBlocking<Unit> {
        val count = 200
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val order = Collections.synchronizedList(mutableListOf<String>())
        val done = CompletableDeferred<Unit>()
        val consumer = EventConsumer<Int>(scope) { item ->
            maxActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            order += "start $item"
            yield()
            delay(1)
            yield()
            order += "end $item"
            active.decrementAndGet()
            if (item == count - 1) done.complete(Unit)
        }

        (0 until count).map { item -> async(Dispatchers.Default) { item } }.awaitAll().forEach { consumer.send(it) }
        withTimeout(10_000) { done.await() }

        maxActive.get() shouldBe 1
        order.toList() shouldBe (0 until count).flatMap { listOf("start $it", "end $it") }
    }

    @Test
    fun `close stops processing and drops later items`() = runBlocking<Unit> {
        val handled = Collections.synchronizedList(mutableListOf<Int>())
        val firstStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val consumer = EventConsumer<Int>(scope) {
            handled += it
            if (it == 0) {
                firstStarted.complete(Unit)
                release.await()
            }
        }

        consumer.send(0)
        consumer.send(1)
        withTimeout(5_000) { firstStarted.await() }
        consumer.close()
        release.complete(Unit)
        consumer.send(2) shouldBe false
        delay(200)

        handled.toList() shouldBe listOf(0)
    }

    @Test
    fun `items left in the queue at close are passed to onUndelivered`() = runBlocking<Unit> {
        val undelivered = Collections.synchronizedList(mutableListOf<Int>())
        val firstStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val consumer = EventConsumer<Int>(scope, onUndelivered = { undelivered += it }) {
            if (it == 0) {
                firstStarted.complete(Unit)
                release.await()
            }
        }

        consumer.send(0)
        consumer.send(1)
        consumer.send(2)
        withTimeout(5_000) { firstStarted.await() }
        consumer.close()
        release.complete(Unit)

        undelivered.toSet() shouldBe setOf(1, 2)
    }
}
