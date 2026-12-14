package com.lookie.opluskey.core.model

/**
 * 命令级按键行为的稳定身份。
 *
 * 内置命令由目录里的命令 token 生成；自定义命令沿用命令名。它只用于配置索引，不参与动作执行。
 */
@JvmInline
value class CommandBehaviorKey(
    val value: String,
) {
    companion object {
        private const val CUSTOM_PREFIX = "custom:"

        fun custom(name: String): CommandBehaviorKey = CommandBehaviorKey(CUSTOM_PREFIX + name)
    }
}

/**
 * 一条命令自己的按键行为。
 *
 * 不含“使用 ColorOS 接口”：那一项仍由按键级独立设置 / 公共设置决定。模型保留完整一组按键行为，
 * 命令弹窗再按命令形态显示其中实际可调的项：“无操作时振动”没有可命中的命令身份，不显示；
 * “多条命令逐条提示”只对多条命令显示。
 */
data class CommandBehavior(
    val vibrate: Boolean,
    val vibrateOnNone: Boolean,
    val vibrateStrength: Int,
    val vibrationPattern: String,
    val noticeMode: NoticeMode,
    val stepNotice: Boolean,
    val toastTemplate: String,
) {
    /** 只覆盖用户刚点的一项，其余沿用这条命令当前存的值。 */
    fun withField(
        field: OwnField,
        source: OwnSettings,
    ): CommandBehavior =
        when (field) {
            OwnField.USE_OWN -> this
            OwnField.VIBRATE -> copy(vibrate = source.vibrate)
            OwnField.VIBRATE_ON_NONE -> copy(vibrateOnNone = source.vibrateOnNone)
            OwnField.STRENGTH -> copy(vibrateStrength = source.vibrateStrength)
            OwnField.PATTERN -> copy(vibrationPattern = source.vibrationPattern)
            OwnField.MODE -> copy(noticeMode = source.noticeMode)
            OwnField.TEMPLATE -> copy(toastTemplate = source.toastTemplate)
            OwnField.STEP_NOTICE -> copy(stepNotice = source.stepNotice)
        }
}

/** 把完整独立设置收成命令级那七项。 */
fun OwnSettings.toCommandBehavior(): CommandBehavior =
    CommandBehavior(
        vibrate = vibrate,
        vibrateOnNone = vibrateOnNone,
        vibrateStrength = vibrateStrength,
        vibrationPattern = vibrationPattern,
        noticeMode = noticeMode,
        stepNotice = stepNotice,
        toastTemplate = toastTemplate,
    )

/** 关闭“跟随默认”时写入的出厂值；不复制公共现值或某一颗键的独立设置。 */
fun defaultCommandBehavior(): CommandBehavior = GlobalConfig.DEFAULT.toCommandBehavior()

/**
 * 命令覆盖在运行时的只读视图。
 *
 * 七项来自 [behavior]，“使用 ColorOS 接口”继续用下面那层已经解析好的 [colorOsApi]。
 */
private class CommandBehaviorOwnSettings(
    private val behavior: CommandBehavior,
    override val colorOsApi: Boolean,
) : OwnSettings {
    override val useOwnSettings: Boolean get() = true

    override val vibrate: Boolean get() = behavior.vibrate

    override val vibrateStrength: Int get() = behavior.vibrateStrength

    override val vibrateOnNone: Boolean get() = behavior.vibrateOnNone

    override val vibrationPattern: String get() = behavior.vibrationPattern

    override val noticeMode: NoticeMode get() = behavior.noticeMode

    override val toastOnRun: Boolean get() = behavior.noticeMode != NoticeMode.NONE

    override val toastFluid: Boolean get() = behavior.noticeMode == NoticeMode.FLUID

    override val toastNotify: Boolean get() = behavior.noticeMode == NoticeMode.NOTIFY

    override val toastTemplate: String get() = behavior.toastTemplate

    override val stepNotice: Boolean get() = behavior.stepNotice
}

fun CommandBehavior.asOwnSettings(colorOsApi: Boolean): OwnSettings = CommandBehaviorOwnSettings(this, colorOsApi)

/** 这一条命令当前存着的覆盖；`null` = 仍在跟随默认。 */
fun Config.commandBehavior(key: CommandBehaviorKey): CommandBehavior? = commandBehaviors[key]

/** 整份写入一条命令的覆盖。 */
fun Config.setCommandBehavior(
    key: CommandBehaviorKey,
    behavior: CommandBehavior,
): Config = copy(commandBehaviors = commandBehaviors + (key to behavior))

/** 只覆盖用户刚点的那一项，其余项沿用这条命令当前存的值。 */
fun Config.writeCommandBehavior(
    key: CommandBehaviorKey,
    values: OwnSettings,
    field: OwnField,
): Config {
    val current = commandBehaviors[key] ?: defaultCommandBehavior()
    return setCommandBehavior(key, current.withField(field, values))
}

/** 回到“跟随默认”。 */
fun Config.clearCommandBehavior(key: CommandBehaviorKey): Config =
    if (key in commandBehaviors) copy(commandBehaviors = commandBehaviors - key) else this

/**
 * 自定义命令改名时，把绑定与命令级覆盖一起迁到新名字。
 *
 * 自定义命令目前以名字作为持久身份；`cmd:<名字>` 的改名本来就是一次显式迁移，覆盖表必须走同一笔写入。
 */
fun Config.renameCustomCommand(
    oldName: String,
    newName: String,
): Config {
    if (oldName == newName) return this
    val mapped =
        mapActions { action ->
            if (action is Action.Custom && action.name == oldName) Action.Custom(newName) else action
        }
    val oldKey = CommandBehaviorKey.custom(oldName)
    val moved = mapped.commandBehaviors[oldKey] ?: return mapped
    val next = mapped.commandBehaviors.toMutableMap()
    next.remove(oldKey)
    next[CommandBehaviorKey.custom(newName)] = moved
    return mapped.copy(commandBehaviors = next)
}
