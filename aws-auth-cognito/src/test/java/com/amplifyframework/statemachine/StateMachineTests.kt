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

import app.cash.turbine.test
import com.amplifyframework.statemachine.state.Color
import com.amplifyframework.statemachine.state.ColorCounter
import com.amplifyframework.statemachine.state.Counter
import com.amplifyframework.statemachine.state.CounterEnvironment
import com.amplifyframework.statemachine.state.CounterStateMachine
import com.amplifyframework.testutils.await
import io.kotest.matchers.shouldBe
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test

class StateMachineTests {

    private val timeout = 1.seconds
    private val mainThreadSurrogate = newSingleThreadContext("Main thread")

    @Before
    fun setUp() {
        Dispatchers.setMain(mainThreadSurrogate)
    }

    @After
    fun tearDown() {
        // reset main dispatcher to the original Main dispatcher
        Dispatchers.resetMain()
        mainThreadSurrogate.close()
    }

    @Test
    fun `test default state`() = runTest {
        val testMachine = CounterStateMachine.logging()
        val currentState = testMachine.getCurrentState()
        currentState.value shouldBe 0
    }

    @Test
    fun `test basic receive`() = runTest {
        val testMachine = CounterStateMachine.logging()
        val increment = Counter.Event("1", Counter.Event.EventType.Increment)
        testMachine.send(increment)
        val state = testMachine.getCurrentState()
        state.value shouldBe 1
    }

    @Test
    fun `test concurrent receive and read`() = runTest {
        val testMachine = CounterStateMachine()
        val increment = Counter.Event("1", Counter.Event.EventType.Increment)
        for (i in 1..10) {
            testMachine.send(increment)
            val state = testMachine.getCurrentState()
            state.value shouldBe i
        }
    }

    @Test
    fun `events sent from many threads are processed one at a time in the order each thread sent them`() {
        val threads = 8
        val perThread = 500
        val testMachine = CounterStateMachine()
        val start = CountDownLatch(1)
        val workers = (0 until threads).map { thread ->
            Thread {
                start.await()
                repeat(perThread) { i ->
                    // Each event reads the current value and writes it plus one. If two events were processed at
                    // once, both would read the same value and one increment would be lost.
                    testMachine.send(Counter.Event("$thread-$i", Counter.Event.EventType.AdjustBy(1)))
                }
            }.apply { start() }
        }
        start.countDown()
        workers.forEach { it.join() }

        runBlocking { withTimeout(10_000) { testMachine.awaitValue(threads * perThread) } }
    }

    @Test
    fun `events from one sender are resolved in the order sent`() {
        val count = 5_000
        val resolved = Collections.synchronizedList(mutableListOf<String>())
        val recordingResolver = object : StateMachineResolver<Counter> {
            private val delegate = Counter.Resolver()
            override val defaultState = delegate.defaultState
            override fun resolve(oldState: Counter, event: StateMachineEvent): StateResolution<Counter> {
                resolved += event.id
                return delegate.resolve(oldState, event)
            }
        }
        val testMachine = CounterStateMachine(recordingResolver, CounterEnvironment.empty)
        repeat(count) { testMachine.send(Counter.Event("$it", Counter.Event.EventType.Increment)) }

        runBlocking { withTimeout(10_000) { testMachine.awaitValue(count) } }

        resolved.toList() shouldBe (0 until count).map { "$it" }
    }

    @Test
    fun `close stops processing events`() {
        val testMachine = CounterStateMachine()
        val increment = Counter.Event("1", Counter.Event.EventType.Increment)
        testMachine.send(increment)
        runBlocking { withTimeout(5_000) { testMachine.awaitValue(1) } }

        testMachine.close()
        repeat(10) { testMachine.send(increment) }
        Thread.sleep(200)

        testMachine.getCurrentStateBlocking().value shouldBe 1
    }

    @Test
    fun `close cancels running actions`() {
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val action = BasicAction("long") { _, _ ->
            started.countDown()
            delay(10_000)
            finished.countDown()
        }
        val testMachine = CounterStateMachine()
        testMachine.send(Counter.Event("1", Counter.Event.EventType.IncrementAndDoActions(listOf(action))))
        started.await(timeout) shouldBe true

        testMachine.close()

        finished.count shouldBe 1
        Thread.sleep(200)
        finished.count shouldBe 1
    }

    @Test
    fun `a read after send sees the state of every event sent before it`() {
        val testMachine = CounterStateMachine()
        runBlocking {
            withTimeout(10_000) {
                repeat(2_000) { i ->
                    testMachine.send(Counter.Event("$i", Counter.Event.EventType.Increment))
                    testMachine.getCurrentState().value shouldBe i + 1
                }
            }
        }
    }

    @Test
    fun `a read after an event sent by an action on another thread sees that event`() {
        val testMachine = CounterStateMachine()
        val sent = CountDownLatch(1)
        val action = BasicAction("send") { dispatcher, _ ->
            dispatcher.send(Counter.Event("from-action", Counter.Event.EventType.Set(100)))
            sent.countDown()
        }
        testMachine.send(Counter.Event("1", Counter.Event.EventType.IncrementAndDoActions(listOf(action))))
        sent.await(timeout) shouldBe true

        runBlocking { withTimeout(5_000) { testMachine.getCurrentState().value shouldBe 100 } }
    }

    @Test
    fun `a read after close returns the last state`() {
        val testMachine = CounterStateMachine()
        testMachine.send(Counter.Event("1", Counter.Event.EventType.Increment))
        runBlocking { withTimeout(5_000) { testMachine.getCurrentState().value shouldBe 1 } }

        testMachine.close()

        runBlocking { withTimeout(5_000) { testMachine.getCurrentState().value shouldBe 1 } }
    }

    private suspend fun CounterStateMachine.awaitValue(value: Int) = state.first { it.value == value }

    private fun CounterStateMachine.getCurrentStateBlocking() = runBlocking { getCurrentState() }

    @Test
    fun `test collecting state from flow`() = runTest {
        val testMachine = CounterStateMachine.logging()
        val increment = Counter.Event("1", Counter.Event.EventType.Increment)

        testMachine.state.test {
            awaitItem().value shouldBe 0
            testMachine.send(increment)
            awaitItem().value shouldBe 1
            testMachine.send(increment)
            awaitItem().value shouldBe 2
        }
    }

    @Test
    fun testExecuteEffects() {
        val action1Latch = CountDownLatch(1)
        val action2Latch = CountDownLatch(1)
        val action1 = BasicAction("basic") { _, _ ->
            action1Latch.countDown()
        }
        val action2 = BasicAction("basic") { _, _ ->
            action2Latch.countDown()
        }
        val testMachine = CounterStateMachine.logging()
        val event = Counter.Event("1", Counter.Event.EventType.IncrementAndDoActions(listOf(action1, action2)))
        testMachine.send(event)
        action1Latch.await(timeout) shouldBe true
        action2Latch.await(timeout) shouldBe true
    }

    @Test
    fun testDispatchFromAction() {
        val action1Latch = CountDownLatch(1)
        val action2Latch = CountDownLatch(1)
        val action1 = BasicAction("basic") { dispatcher, _ ->
            action1Latch.countDown()
            val action2 = BasicAction("basic") { _, _ ->
                action2Latch.countDown()
            }
            val event = Counter.Event("2", Counter.Event.EventType.IncrementAndDoActions(listOf(action2)))
            dispatcher.send(event)
        }
        val testMachine = CounterStateMachine.logging()
        val event = Counter.Event("1", Counter.Event.EventType.IncrementAndDoActions(listOf(action1)))
        testMachine.send(event)

        action1Latch.await(timeout) shouldBe true
        action2Latch.await(timeout) shouldBe true
    }

    @Test
    fun testCombinedState() {
        val startState = ColorCounter(Color.Red, Counter(0), false)
        val resolvedState = ColorCounter.Resolver().logging().resolve(startState, Color.Event.Next)
        val expected = ColorCounter(Color.Green, Counter(0), false)
        resolvedState.newState shouldBe expected
    }

    @Test
    fun testCombinedResolve() {
        val startState = ColorCounter(Color.Blue, Counter(2), false)
        val resolvedState = ColorCounter.Resolver().logging().resolve(startState, Color.Event.Next)
        val expected = ColorCounter(Color.Yellow, Counter(2), true)
        resolvedState.newState shouldBe expected
    }
}
