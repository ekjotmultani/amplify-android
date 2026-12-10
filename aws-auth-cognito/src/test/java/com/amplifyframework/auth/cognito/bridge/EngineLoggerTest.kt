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

import com.amplifyframework.logging.LogLevel
import com.amplifyframework.logging.Logger
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test

class EngineLoggerTest {

    private val delegate = mockk<Logger>(relaxed = true) {
        every { thresholdLevel } returns LogLevel.VERBOSE
    }
    private val logger = EngineLogger(delegate)

    @Test
    fun `forwards each level to the Amplify logger`() {
        val cause = RuntimeException("cause")
        logger.error("e", cause)
        logger.error("e2")
        logger.warn("w", cause)
        logger.warn("w2")
        logger.info("i")
        logger.debug("d")
        logger.verbose("v")

        verify {
            delegate.error("e", cause)
            delegate.error("e2")
            delegate.warn("w", cause)
            delegate.warn("w2")
            delegate.info("i")
            delegate.debug("d")
            delegate.verbose("v")
        }
    }

    @Test
    fun `does not build a message below the Amplify threshold`() {
        every { delegate.thresholdLevel } returns LogLevel.WARN
        var built = false

        logger.debug { "d".also { built = true } }
        logger.warn { "w" }

        verify(exactly = 0) { delegate.debug(any<String>()) }
        verify { delegate.warn("w") }
        built shouldBe false
    }
}
