package com.lookie.opluskey.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandStepNoticeTest {
    private fun command(
        kind: CommandKind,
        parallel: Boolean = false,
        steps: List<String> = listOf("keyevent:3", "keyevent:4"),
    ) = Command(
        name = "测试",
        kind = kind,
        single = "keyevent:3",
        steps = steps,
        parallel = parallel,
    )

    @Test
    fun `single commands never use step notices`() {
        val single = command(CommandKind.SINGLE)

        assertFalse(single.supportsStepNotice)
        assertFalse(single.stepNoticeBlockedByParallel)
        assertFalse(single.usesStepNotice(configured = true))
    }

    @Test
    fun `serial commands use the configured step notice`() {
        val serial = command(CommandKind.SERIAL)

        assertTrue(serial.supportsStepNotice)
        assertFalse(serial.stepNoticeBlockedByParallel)
        assertTrue(serial.usesStepNotice(configured = true))
        assertFalse(serial.usesStepNotice(configured = false))
    }

    @Test
    fun `parallel serial commands stay on command name only`() {
        val parallel = command(CommandKind.SERIAL, parallel = true)

        assertTrue(parallel.supportsStepNotice)
        assertTrue(parallel.stepNoticeBlockedByParallel)
        assertFalse(parallel.usesStepNotice(configured = true))
    }

    @Test
    fun `empty serial commands never produce step notices`() {
        val empty = command(CommandKind.SERIAL, steps = emptyList())

        assertFalse(empty.usesStepNotice(configured = true))
    }
}
