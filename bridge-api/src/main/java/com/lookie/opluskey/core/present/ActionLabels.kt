package com.lookie.opluskey.core.present

import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.Action

// 「一个动作怎么念」在 [com.lookie.opluskey.core.model.CommandTitle] 那一个文件里。
//
// 这里只剩**三段材料**里那两段「不是从清单读」的：应用目标（名字在 token 里没有，只有调用方查得到）
// 拼句子仍然只有 `CommandTitle.compose` 一处。

/**
 * 「打开应用」那一族的**目标**怎么念 —— **应用名(小窗 组件名/快捷方式名)**（`微信(小窗 扫一扫)`）。
 *
 *  这一份同时给四处用，所以它只能是**一个实现**：
 *   · 「选择应用」页顶栏那行小字（`ui/screen/apppicker/PickerHeaderText`）；
 *   · 网格里「应用控制」格点开那层菜单的两行子标题、以及格子的小字（`ui/AppNaming.boundAppName`）；
 *   · 系统场景里动作那一格（`ui/screen/command/CommandBranches`）；
 *   · 执行时提示（`host/action/ActionNotice`）。
 *
 *  **附加段放在括号里、空格分隔**（用户口径「写成 微信(小窗 扫一扫)，不要再加横杠分隔」）：
 *  横杠是「同一句里的两段」那条范式（`系统开关: WIFI - 打开`）的记号，而这里括号里说的是
 *  「这个目标的补充信息」，读起来是一层注记，不该与主句的动作 / 状态混用同一种分隔。
 *
 * @param window 是不是**以小窗**那一档（`window:` / 小窗快捷方式）—— 目标里标出来，
 *   否则同一个应用的两条绑定在列表里长得一模一样
 * @param detail 具体是哪一个：组件写类名最后一段、快捷方式写它自己的名字。
 *   名字只有调用方查得到（token 里没有，见 `AppTarget` 的类注释），这一层只管怎么拼。
 *   `null` / 空 / 与应用名相同时**不写进括号**：「微信(微信)」读起来像两个东西。
 * @param stockAnim 是不是**用原版启动包裹**那一档（`app:a:…`，见 [Action.App]）—— 与 [window]
 *   同一个理由标出来，两者**互斥**（同一格装不下两种起法，界面侧保证最多一个为真）。
 */
fun appTargetLabel(
    appName: String,
    window: Boolean,
    detail: String?,
    stockAnim: Boolean = false,
): String {
    val extras =
        listOfNotNull(
            if (window) I18n.get("common_window_tag") else null,
            if (stockAnim) I18n.get("common_stock_anim_tag") else null,
            detail?.takeIf { it.isNotBlank() && it != appName },
        )
    if (extras.isEmpty()) return appName
    return I18n.format("common_target_paren_format", appName, extras.joinToString(" "))
}
