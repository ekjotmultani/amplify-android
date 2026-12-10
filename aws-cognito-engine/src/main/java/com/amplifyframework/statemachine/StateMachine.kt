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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Model, mutate and process effects of a system as a finite state automaton. It consists of:
 * State - which represents the current state of the system
 * Resolver - a mechanism for mutating state in response to events and returning side effects called Actions
 * Listener - which accepts and enqueues incoming events
 * StateChangedListeners - which are notified whenever the state changes
 * EffectExecutor - which resolves and executes side Effects/Actions
 *
 * Events are processed by a single consumer coroutine that reads them from an unlimited channel ([EventConsumer]), one
 * event at a time and in the order they were sent. Processing an event finishes before the next one starts, even if
 * it suspends. [getCurrentState] goes through the same channel, so a read sees every event sent before it. The machine
 * owns no thread: the consumer and the actions run on [dispatcherQueue], shared with other machines.
 *
 * @implements EventDispatcher
 * @param resolver responsible for mutating state based on incoming events
 * @param environment holds system specific environment info accessible to Effects/Actions
 * @param dispatcherQueue dispatcher for the consumer and the actions
 * @param executor responsible for invoking effects; by default actions are launched in this machine's scope
 * @param initialState starting state of the system (resolver default state will be used if omitted)
 */
@InternalAmplifyApi
open class StateMachine<StateType : State, EnvironmentType : Environment>(
    resolver: StateMachineResolver<StateType>,
    val environment: EnvironmentType,
    dispatcherQueue: CoroutineDispatcher = Dispatchers.Default,
    executor: EffectExecutor? = null,
    initialState: StateType? = null
) : EventDispatcher {
    private val resolver = resolver.eraseToAnyResolver()

    // The current state of the state machine. We use a SharedFlow instead of a StateFlow so that emitted states are
    // not conflated, and all emitted states are received by subscribers
    private val _state = MutableSharedFlow<StateType>(
        replay = 1,
        extraBufferCapacity = 10,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    ).apply {
        tryEmit(initialState ?: resolver.defaultState)
    }
    val state = _state.asSharedFlow()

    // Owns the consumer and every action this machine launches. Cancelled by close().
    private val stateMachineScope = CoroutineScope(SupervisorJob() + dispatcherQueue)

    private val executor: EffectExecutor = executor ?: ConcurrentEffectExecutor(stateMachineScope)

    // Events and state reads waiting to be handled, in the order they were sent.
    private val messages = EventConsumer<Message<StateType>>(
        scope = stateMachineScope,
        onUndelivered = { message -> if (message is Message.Read) message.result.complete(currentState()) }
    ) { message ->
        when (message) {
            is Message.Event -> process(message.event)
            is Message.Read -> message.result.complete(currentState())
        }
    }

    private sealed interface Message<S> {
        class Event<S>(val event: StateMachineEvent) : Message<S>
        class Read<S>(val result: CompletableDeferred<S>) : Message<S>
    }

    /**
     * Get the current state, after every event sent before this call has been processed. After [close], returns the
     * last state without waiting.
     */
    suspend fun getCurrentState(): StateType {
        val read = Message.Read<StateType>(CompletableDeferred())
        if (!messages.send(read)) return currentState()
        return read.result.await()
    }

    private fun currentState(): StateType = _state.replayCache.first()

    private fun setCurrentState(newState: StateType) {
        _state.tryEmit(newState)
    }

    /**
     * Stop processing events and cancel running actions. Events sent after this are dropped.
     */
    fun close() {
        messages.close()
        stateMachineScope.cancel()
    }

    /**
     * Send `event` to the StateMachine for resolution, and applies any effects and new states returned from the resolution.
     * Never suspends or blocks: the event is queued for the consumer.
     * @param event event to send to the system
     */
    override fun send(event: StateMachineEvent) {
        messages.send(Message.Event(event))
    }

    /**
     * Resolver mutates the state based on current state and incoming event, and returns resolution with new state and
     * effects. If the state machine's state after resolving is not equal to the state before the event, update the
     * state machine's state and invoke listeners with the new state. Regardless of whether the state is new or not,
     * the state machine will execute any effects from the event resolution process.
     * @param event event to apply on current state for resolution
     */
    private fun process(event: StateMachineEvent) {
        val currentState = currentState()
        val resolution = resolver.resolve(currentState, event)
        if (currentState != resolution.newState) {
            setCurrentState(resolution.newState)
        }
        execute(resolution.actions)
    }

    /**
     * Execute resolution side effects asynchronously.
     */
    private fun execute(actions: List<Action>) {
        executor.execute(actions, this, environment)
    }
}
