package com.lookie.opluskey.core.present

import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandBehaviorKey

/**
 * 命令级按键行为的目录与运行时身份解析。
 *
 * 目录从 [ActionCatalog] 现推：顶层直动作、菜单子命令与自定义命令都自动出现；同一命令的多个状态
 * （录屏三态、开关三态、音量数值等）收敛为一档。以后往动作目录加命令，不需要再维护第二张命令表。
 */
object CommandBehaviorCatalog {
    /**
     * 抽屉里的一条可选命令。
     *
     * [parent] 只用于把子命令拼成“父命令: 子命令”；[custom] 非空时命令名不过字典。
     */
    data class Choice(
        val key: CommandBehaviorKey,
        val spec: ActionCatalog.Spec,
        val parent: ActionCatalog.Spec? = null,
        val custom: Command? = null,
    ) {
        val label: String
            get() {
                if (custom != null) return custom.name
                val parentLabel = parent?.label ?: return spec.label
                return CommandTitle.of(parentLabel, spec.label, state = null).sentence()
            }
    }

    private const val BUILTIN_PREFIX = "builtin:"
    private const val TYPE_PREFIX = "builtin:type:"

    /** 内置命令目录，按动作目录的小标题分组；状态变体只出现一次。 */
    val builtInChoiceGroups: List<Pair<String, List<Choice>>> by lazy {
        ActionCatalog.GROUPS
            .map { (title, group) ->
                title to buildList { group.forEach { appendTopLevel(it, this) } }
            }.filter { it.second.isNotEmpty() }
    }

    /** 内置命令目录；状态变体只出现一次。 */
    val builtInChoices: List<Choice> by lazy { builtInChoiceGroups.flatMap { it.second } }

    /** 每条已保存的自定义命令各自一档。 */
    fun customChoices(commands: List<Command>): List<Choice> =
        commands.map { command ->
            Choice(
                key = CommandBehaviorKey.custom(command.name),
                spec = ActionCatalog.commandSpec(command),
                custom = command,
            )
        }

    /**
     * 运行时把一次动作折成命令身份。
     *
     * 先走目录的两层路径；不在入口菜单里的动作再按“清单里的直属命令 → token 前缀”降级。
     * “无操作 / 跟随默认”没有可执行行为，返回 `null`。
     */
    fun keyOf(action: Action): CommandBehaviorKey? {
        if (!action.isBound) return null
        if (action is Action.Custom) {
            return customKey(action.name)
        }
        val hit = ActionCatalog.modeHitOf(action)
        if (hit != null) {
            val command =
                if (ActionCatalog.stateChoices(hit.tile.token) != null) {
                    hit.tile
                } else {
                    hit.path
                        .drop(1)
                        .firstOrNull { row ->
                            ActionCatalog.stateChoices(row.token) != null ||
                                ActionCatalog.stateMenu(row.token) != null
                        } ?: hit.path.last()
                }
            return builtInKey(command.token)
        }
        ActionCatalog.specOf(action)?.let { return builtInKey(it.token) }
        val family = action.token.substringBefore(':').ifBlank { action.token }
        return CommandBehaviorKey(TYPE_PREFIX + family)
    }

    /** 一条自定义命令自己的稳定身份；草稿尚未命名时没有可覆盖的对象。 */
    fun keyOf(command: Command): CommandBehaviorKey? = customKey(command.name)

    private fun customKey(name: String): CommandBehaviorKey? = name.takeIf { it.isNotBlank() }?.let(CommandBehaviorKey::custom)

    private fun builtInKey(token: String): CommandBehaviorKey = CommandBehaviorKey(BUILTIN_PREFIX + token)

    private fun appendTopLevel(
        spec: ActionCatalog.Spec,
        out: MutableList<Choice>,
    ) {
        if (spec.token == Action.NONE) return
        if (ActionCatalog.stateChoices(spec.token) != null) {
            out += Choice(builtInKey(spec.token), spec)
            return
        }
        val menu = ActionCatalog.modeMenu(spec.token)
        if (menu == null) {
            out += Choice(builtInKey(spec.token), spec)
            return
        }
        menu.forEach { appendMenuRow(it, spec, out) }
    }

    private fun appendMenuRow(
        row: ActionCatalog.Spec,
        parent: ActionCatalog.Spec,
        out: MutableList<Choice>,
    ) {
        if (row.token == Action.NONE) return
        if (ActionCatalog.stateChoices(row.token) != null || ActionCatalog.stateMenu(row.token) != null) {
            out += Choice(builtInKey(row.token), row, parent)
            return
        }
        val deeper = if (ActionCatalog.hasDeeperLevel(row)) ActionCatalog.modeMenu(row.token) else null
        if (deeper != null) {
            deeper.forEach { appendMenuRow(it, row, out) }
            return
        }
        out += Choice(builtInKey(row.token), row, parent)
    }
}
