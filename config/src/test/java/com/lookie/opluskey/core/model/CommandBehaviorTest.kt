package com.lookie.opluskey.core.model

import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.core.present.CommandBehaviorCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandBehaviorTest {
    private val commandKey = CommandBehaviorKey.custom("测试命令")

    private fun override() =
        CommandBehavior(
            vibrate = true,
            vibrateOnNone = true,
            vibrateStrength = GlobalConfig.VIBRATE_STRONG,
            vibrationPattern = "vib_1_1",
            noticeMode = NoticeMode.NOTIFY,
            stepNotice = true,
            toastTemplate = "\$action",
        )

    @Test
    fun `command override wins while interface stays on the lower layer`() {
        val own =
            KeyConfig
                .defaultFor(KeyId.PLUS)
                .copy(
                    useOwnSettings = true,
                    colorOsApi = false,
                    vibrate = false,
                    vibrateStrength = GlobalConfig.VIBRATE_WEAK,
                    toastOnRun = true,
                    toastNotify = false,
                    toastFluid = false,
                )
        val global =
            GlobalConfig.DEFAULT.copy(
                colorOsApi = true,
                vibrate = false,
                vibrateStrength = GlobalConfig.VIBRATE_MEDIUM,
            )
        val config =
            Config.DEFAULT.copy(
                global = global,
                commandBehaviors = mapOf(commandKey to override()),
            )

        val effective = config.effectiveFor(own, commandKey)
        assertTrue(effective.vibrate)
        assertTrue(effective.vibrateOnNone)
        assertEquals(GlobalConfig.VIBRATE_STRONG, effective.vibrateStrength)
        assertEquals("vib_1_1", effective.vibrationPattern)
        assertEquals(NoticeMode.NOTIFY, effective.noticeMode)
        assertTrue(effective.stepNotice)
        assertEquals("\$action", effective.toastTemplate)
        assertFalse("命令级只覆盖七项行为，不接管 ColorOS 接口", effective.colorOsApi)
    }

    @Test
    fun `without command override key setting falls back to global`() {
        val global = GlobalConfig.DEFAULT.copy(vibrate = false, vibrateStrength = GlobalConfig.VIBRATE_MEDIUM)
        val own =
            KeyConfig
                .defaultFor(KeyId.PLUS)
                .copy(
                    useOwnSettings = true,
                    vibrate = true,
                    vibrateStrength = GlobalConfig.VIBRATE_STRONG,
                )
        val keyed = Config.DEFAULT.copy(global = global, commandBehaviors = emptyMap())

        assertTrue(keyed.effectiveFor(own, commandKey).vibrate)
        assertEquals(GlobalConfig.VIBRATE_STRONG, keyed.effectiveFor(own, commandKey).vibrateStrength)

        val inherited = own.copy(useOwnSettings = false)
        assertFalse(keyed.effectiveFor(inherited, commandKey).vibrate)
        assertEquals(GlobalConfig.VIBRATE_MEDIUM, keyed.effectiveFor(inherited, commandKey).vibrateStrength)
    }

    @Test
    fun `field writes only replace the touched behavior`() {
        val source = GlobalConfig.DEFAULT.values().copy(vibrate = true, vibrateStrength = GlobalConfig.VIBRATE_STRONG)
        val first = Config.DEFAULT.writeCommandBehavior(commandKey, source, OwnField.VIBRATE)
        val second =
            first.writeCommandBehavior(
                commandKey,
                source.copy(vibrate = false),
                OwnField.STRENGTH,
            )
        val stored = second.commandBehavior(commandKey)!!

        assertTrue(stored.vibrate)
        assertEquals(GlobalConfig.VIBRATE_STRONG, stored.vibrateStrength)
        assertNull(second.clearCommandBehavior(commandKey).commandBehavior(commandKey))
    }

    @Test
    fun `renaming a custom command migrates bindings and behavior`() {
        val key = Config.DEFAULT.key(KeyId.PLUS).copy(single = Action.Custom("旧名字"))
        val config =
            Config.DEFAULT.copy(
                keys = Config.DEFAULT.keys + (KeyId.PLUS to key),
                commandBehaviors = mapOf(CommandBehaviorKey.custom("旧名字") to override()),
            )

        val renamed = config.renameCustomCommand("旧名字", "新名字")

        assertEquals(Action.Custom("新名字"), renamed.key(KeyId.PLUS).single)
        assertNull(renamed.commandBehavior(CommandBehaviorKey.custom("旧名字")))
        assertEquals(override(), renamed.commandBehavior(CommandBehaviorKey.custom("新名字")))
    }

    @Test
    fun `catalog groups state variants and keeps subcommands separate`() {
        val choices = CommandBehaviorCatalog.builtInChoices
        assertEquals("命令目录不应有重复身份", choices.size, choices.map { it.key }.toSet().size)

        val recordKey = CommandBehaviorCatalog.keyOf(Action.parse(ActionCatalog.SCREEN_RECORD_MODES[0].token))
        assertTrue(recordKey != null)
        ActionCatalog.SCREEN_RECORD_MODES.drop(1).forEach { spec ->
            assertEquals(recordKey, CommandBehaviorCatalog.keyOf(Action.parse(spec.token)))
        }
        assertTrue(choices.any { it.key == recordKey })

        val wifi = ActionCatalog.SWITCH_MODES.first { ActionCatalog.stateMenu(it.token) != null }
        val wifiStates = ActionCatalog.stateMenu(wifi.token).orEmpty()
        val wifiKey = CommandBehaviorCatalog.keyOf(Action.parse(wifi.token))
        assertTrue(wifiStates.size > 1)
        wifiStates.forEach { spec ->
            assertEquals(wifiKey, CommandBehaviorCatalog.keyOf(Action.parse(spec.token)))
        }
        assertTrue(choices.any { it.key == wifiKey })

        val navKeys =
            ActionCatalog.NAV_MODES.map { spec ->
                CommandBehaviorCatalog.keyOf(Action.parse(spec.token))!!
            }
        assertEquals("同一层级的子命令必须各自成一档", navKeys.size, navKeys.toSet().size)
        assertTrue(choices.map { it.key }.containsAll(navKeys))

        val voiceKeys =
            ActionCatalog.VOICE_MODES.map { spec ->
                CommandBehaviorCatalog.keyOf(Action.parse(spec.token))!!
            }
        assertEquals("多级菜单里的子命令也必须各自成一档", voiceKeys.size, voiceKeys.toSet().size)
        assertTrue(choices.map { it.key }.containsAll(voiceKeys))

        val appOpenKey = CommandBehaviorCatalog.keyOf(Action.parse("app:com.example.one"))
        assertEquals(appOpenKey, CommandBehaviorCatalog.keyOf(Action.parse("app:com.example.two")))
        assertTrue(choices.any { it.key == appOpenKey })

        val brightnessKey = CommandBehaviorCatalog.keyOf(Action.parse("bright:+15"))
        assertEquals(
            CommandBehaviorKey("builtin:${ActionCatalog.BRIGHT_MODES[0].token}"),
            brightnessKey,
        )
    }

    @Test
    fun `every built-in action resolves to a command in the picker`() {
        val choices = CommandBehaviorCatalog.builtInChoices.map { it.key }.toSet()
        val specs = mutableListOf<ActionCatalog.Spec>()
        val visited = mutableSetOf<String>()

        fun visit(spec: ActionCatalog.Spec) {
            if (!visited.add(spec.token)) return
            specs += spec
            ActionCatalog.modeMenu(spec.token)?.forEach(::visit)
            ActionCatalog.stateMenu(spec.token)?.forEach(::visit)
        }

        ActionCatalog.GROUPS.forEach { (_, group) -> group.forEach(::visit) }
        val missing =
            specs
                .map { Action.parse(it.token) }
                .filter { it.isBound && !it.isBarePrefix }
                .mapNotNull(CommandBehaviorCatalog::keyOf)
                .filterNot { it in choices }
                .distinct()

        assertTrue("这些内置动作没有命令级设置入口：$missing", missing.isEmpty())
    }

    @Test
    fun `custom commands get their own stable key`() {
        val command = Command(name = "我的命令", kind = CommandKind.SINGLE, single = "keyevent:3")
        val choice = CommandBehaviorCatalog.customChoices(listOf(command)).single()

        assertEquals(CommandBehaviorKey.custom("我的命令"), choice.key)
        assertEquals(choice.key, CommandBehaviorCatalog.keyOf(Action.Custom("我的命令")))
        assertEquals(choice.key, CommandBehaviorCatalog.keyOf(command))
        assertNull(CommandBehaviorCatalog.keyOf(command.copy(name = "")))
    }

    @Test
    fun `step notice override falls back to the current global setting`() {
        val key = CommandBehaviorKey.custom("测试命令")
        val enabled = GlobalConfig.DEFAULT.copy(stepNotice = true)
        val disabled = GlobalConfig.DEFAULT.copy(stepNotice = false)
        val override = override()

        assertTrue(
            Config.DEFAULT
                .copy(global = enabled)
                .effectiveFor(enabled, key)
                .stepNotice,
        )
        assertFalse(
            Config.DEFAULT
                .copy(global = enabled, commandBehaviors = mapOf(key to override.copy(stepNotice = false)))
                .effectiveFor(enabled, key)
                .stepNotice,
        )
        assertTrue(
            Config.DEFAULT
                .copy(global = disabled, commandBehaviors = mapOf(key to override.copy(stepNotice = true)))
                .effectiveFor(disabled, key)
                .stepNotice,
        )
    }
}
