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
package com.amplifyframework.auth.cognito.bridge

import com.amplifyframework.foundation.logging.LogLevel
import com.amplifyframework.foundation.logging.Logger
import com.amplifyframework.logging.LogLevel as AmplifyLogLevel
import com.amplifyframework.logging.Logger as AmplifyLogger

/**
 * The logger the plugin gives the engine. It forwards every line to the plugin's own Amplify logger, so engine log
 * lines keep the plugin's namespace and go wherever Amplify logging sends them today.
 */
internal class EngineLogger(private val delegate: AmplifyLogger) : Logger {

    override fun log(level: LogLevel, cause: Throwable?, message: () -> String) {
        val amplifyLevel = level.toAmplify() ?: return
        if (!delegate.thresholdLevel.above(amplifyLevel)) log(level, message(), cause)
    }

    override fun log(level: LogLevel, message: String, cause: Throwable?) {
        when (level) {
            LogLevel.Error -> if (cause == null) delegate.error(message) else delegate.error(message, cause)
            LogLevel.Warn -> if (cause == null) delegate.warn(message) else delegate.warn(message, cause)
            LogLevel.Info -> delegate.info(message)
            LogLevel.Debug -> delegate.debug(message)
            LogLevel.Verbose -> delegate.verbose(message)
            LogLevel.None -> Unit
        }
    }

    private fun LogLevel.toAmplify(): AmplifyLogLevel? = when (this) {
        LogLevel.Error -> AmplifyLogLevel.ERROR
        LogLevel.Warn -> AmplifyLogLevel.WARN
        LogLevel.Info -> AmplifyLogLevel.INFO
        LogLevel.Debug -> AmplifyLogLevel.DEBUG
        LogLevel.Verbose -> AmplifyLogLevel.VERBOSE
        LogLevel.None -> null
    }
}
