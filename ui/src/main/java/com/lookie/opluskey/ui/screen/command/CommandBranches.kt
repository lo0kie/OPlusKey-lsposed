package com.lookie.opluskey.ui.screen.command

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.BranchCondition
import com.lookie.opluskey.core.model.ConditionKind
import com.lookie.opluskey.core.model.GestureTrigger
import com.lookie.opluskey.core.model.SceneRule
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.feedback.DisabledStateText
import com.lookie.opluskey.ui.kit.MenuEntry
import com.lookie.opluskey.ui.kit.SECTION_TITLE_PAD_TOP
import com.lookie.opluskey.ui.kit.SECTION_TITLE_TRAILING_GLYPH_INSET
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.kit.SectionTitleTrailingMore
import com.lookie.opluskey.ui.kit.SingleOpenSwipe
import com.lookie.opluskey.ui.kit.SwipeActionKind
import com.lookie.opluskey.ui.kit.color
import com.lookie.opluskey.ui.kit.trackSwipeRow
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.icon.conditionIcon
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.page.ROW_ICON_SIZE
import com.lookie.opluskey.ui.model.text.conditionRowTitle
import com.lookie.opluskey.ui.model.text.gestureLabel
import com.lookie.opluskey.ui.model.text.stepTitleWithTarget
import com.lookie.opluskey.ui.model.theme.STEP_ROW_ENTER
import com.lookie.opluskey.ui.model.theme.STEP_ROW_EXIT
import com.lookie.opluskey.ui.model.theme.STEP_ROW_EXIT_MS
import com.lookie.opluskey.ui.screen.pageWritable
import com.lookie.opluskey.ui.state.binding.BranchDraft
import com.lookie.opluskey.ui.state.binding.NO_FRESH_ROW
import com.lookie.opluskey.ui.style.AppDivider
import com.lookie.opluskey.ui.style.VisibleAreaCentered
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.wire.appNameOf
import com.lookie.opluskey.ui.wire.appTargetLabelOf
import io.github.suqi8.coui.kmp.anim.AccelerateEasing
import io.github.suqi8.coui.kmp.anim.DecelerateEasing
import io.github.suqi8.coui.kmp.basic.BasicComponentColors
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.SwipeAction
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopTips
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.LocalContentColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 「条件执行」那一页的编辑区 —— 从 `CommandPage.kt` 拆出来：那边是「一页的骨架」，
// 这一块是分叉特有的那张卡；四张菜单在 `CommandBranchMenus.kt`。

/**
 * 条件卡 —— 一条规则一行，末尾是「添加条件」与固定的默认那一行。
 *
 *  ## 一行是什么
 *
 *  标题是 `当 微信 在前台 → 手电筒`：条件是这一条的判定，箭头右边是它命中后执行的动作。
 *  与执行侧同一条顺序 —— **从上往下找，第一条成立的就执行**。
 *
 *  ## 末尾那一行（default）
 *
 *  `侧键-单击` —— 所有条件都不成立时执行**按键绑定里这一档绑的命令**。它不可编辑、不可删：
 *  那个命令属于「按键绑定」页，分叉只负责在上面加条件（所以分叉不占用绑定）。
 *
 *  ## 点一行做什么
 *
 *  弹一层菜单：换条件 / 换命令 / 删掉这一条（见 [BranchMenus]）。
 */
@Composable
internal fun SettingsPage.BranchCards(
    /** **这一页**那一份草稿（三页同时在场，各编各的表，见 `BranchScreen`）。 */
    draft: BranchDraft,
    tick: () -> Unit,
    emptyHeight: Dp,
) {
    //  **草稿载入之前整块不画**：第一帧 `rules` 必为空（草稿在 `LaunchedEffect` 里才灌进来），
    //  于是先画空态、载入后再换成表格 —— 那一换会把整块内容播一遍转场，
    //  表现就是「刚进页，内容从顶部滑下来」。载入完成后再画，第一帧就是最终形态，
    //  整块没有任何转场。这一档只持续一帧（`load` 在同一次组合的第一帧内跑完）。
    if (draft.owner == null) return
    val rules = draft.scenes
    // 这一份状态在页面里只建一次（里面的锚点会随「点的是哪一格」被换掉）。
    val menus = remember { BranchMenuState() }
    //  退出中的那一支还要画行与注脚，而这时 `rules` 已经变了（`deleteScene` 先落盘、当场移除）——
    //  直接读它会让行瞬间消失，退场动画没有可播的对象。所以留一份「删除前」的快照：
    //  退场期间（`deletingAt >= 0`）**不跟着草稿走**，动画播完再同步成新表。
    //  比较用结构相等：内容没变就不写，不会自己触发重组。
    //
    //  **必须在 `anchors` 之前**：锚点表要按快照的条数建，否则退出那一支会拿到一张空表、
    //  按行下标去取就是 `IndexOutOfBoundsException`（真机崩过一次）。
    val shownRules = remember { mutableStateListOf<SceneRule>() }
    val shownIds = remember { mutableStateListOf<Int>() }
    if (rules.isNotEmpty() && menus.deletingAt < 0 && shownRules != rules) {
        shownRules.clear()
        shownRules.addAll(rules)
        shownIds.clear()
        shownIds.addAll(draft.ids)
    }
    // **每一格一份锚点**：左列（条件）/ 右列（动作）/ 中间那颗「更多」各是一个触点，
    //  各有一套坐标。按**快照**的条数建 —— 退出那一支画的也是快照。
    val anchors = remember(shownRules.size) { List(shownRules.size) { RuleAnchors() } }
    // 刚加的那一行的身份 —— 只有它播入场（其余行是载入时就有的，进页不该整片展开一遍）。
    // 加一条 = 插一条**条件和动作都空着**的行：不先填默认条件（「亮屏中」看着像用户自己选的，
    //  一成立就悄悄接管这一档），也不弹菜单再落（那会把「加一条」变成两步）。
    //
    //  加的是**第一条**时不播行进场：那一下整块高度由外层（空态 与 表格）那套动画负责，
    //  里层再展开一遍就是同一条动画跑两遍 —— 用户口径「这样两遍动画太拖了」。
    //  第二条起外层不再切换（`isEmpty` 一直是 false），行照常播自己的进场。
    //  删除确认之后直接写盘（见 [deleteScene]）：dialog 确认成功才播退场，不用再点 FAB。
    BranchDeleteEffect(draft = draft, menus = menus)

    //  删**一条条件**的收尾 —— 与上面删整行同一套，单独成函数只为让本函数留在 `LongMethod` 内。
    BranchConditionDeleteEffect(draft = draft, menus = menus)
    //  空态与表格**都在滚动内容里**（用户口径「空态要跟着拖动一起弹」）—— 空态做成浮层虽然
    //  省事，但拖动时它一动不动，读起来像「这一页不能拖」。
    AnimatedContent(
        targetState = rules.isEmpty(),
        transitionSpec = { BRANCH_BODY_TRANSFORM },
        contentAlignment = Alignment.TopCenter,
        label = "branch-body",
    ) { empty ->
        if (empty) {
            //  一屏高（`emptyHeight`）：这样它才在**可见区**里居中，而且整块在滚动内容里，
            //  拖动时跟着弹。居中盒走全项目那一份（[VisibleAreaCentered]）。
            VisibleAreaCentered(emptyHeight) { BranchEmptyHint() }
        } else {
            Column(Modifier.fillMaxWidth()) {
                BranchRuleColumn(
                    rules = shownRules,
                    ids = shownIds,
                    freshId = draft.freshId,
                    menus = menus,
                    anchors = anchors,
                )
            }
        }
    }
    BranchMenus(draft = draft, rules = rules, menus = menus, tick = tick)
    BranchDeleteDialog(menus)
    //  停用 / 启用一条场景 —— 与删除同一条路（菜单里点、写盘），但改的是这一条自己的开合位
    BranchToggleDialog(draft, menus)
    //  删「一条条件」是另一件事（只摘一块里的一条，不连动作、不动下面的行），窗也另开一个
    BranchConditionDeleteDialog(menus)
}

/**
 * 空态 与 表格切换时**淡入淡出**那一段 —— 两边各淡各的（空态是页面浮层，见 `BranchEmptyOverlay`；
 *  这里是行那一层），时长取同一档，两处一起交代完。
 */
private const val BRANCH_BODY_MS = 150

/**
 * 空态 与 表格那一层的内容转场：**只做交叉淡入淡出**，不做尺寸插值。
 *
 *  空态那块是一屏高、表格至少也占满可见区，两边高度差不多；一旦插值，高度会「先收再涨」，
 *  看着就是一次滑。这一层是这一页**唯一**一处整块转场 —— 行自己的进出场在 `BranchRow` 里，
 *  表尾那句注脚不参与任何动画。
 */
private val BRANCH_BODY_TRANSFORM: ContentTransform =
    ContentTransform(
        targetContentEnter = fadeIn(tween(BRANCH_BODY_MS, easing = DecelerateEasing())),
        initialContentExit = fadeOut(tween(BRANCH_BODY_MS, easing = AccelerateEasing())),
        sizeTransform = null,
    )

/**
 * 「添加场景」那一下 —— 末尾那一块**条件还空着**时不再往下加：新加的一样是空的，
 * 堆两块空场景既看不出差别、校验也过不了。说一句就停在这一块上，让人先去把它填了。
 *
 * 加的是**第一块**时不播行进场：那一下整块高度由外层（空态 与 表格）那套动画负责，
 * 里层再展开一遍就是同一条动画跑两遍（见 [NO_FRESH_ROW]）。
 */
internal fun SettingsPage.addScene() {
    branchWritableHint()?.let { reason ->
        return
    }
    val rules = branchDraftNow().scenes
    val onAdded: (Int) -> Unit = { branchDraftNow().freshId = it }
    if (rules.size >= SceneRule.MAX_SCENES) {
        return
    }
    if (rules.any { it.conditions.isEmpty() }) {
        return
    }
    val first = rules.isEmpty()
    val id = branchDraftNow().add(SceneRule.EMPTY)
    onAdded(if (first) NO_FRESH_ROW else id)
}

/**
 * 表格那一列（一行一条规则）—— 单独一支只为让 [BranchCards] 那支短下来（它现在还要管
 * 空态与表格的切换）。
 *
 *  行距挂在行自己身上（见 [BranchRow]）：挂在这层 `spacedBy` 的话，退场时那一档空档不会跟着收缩。
 *  `key` 按**行身份**认（不是位次）：删中间一行时，后面的行不该继承被删那一行的「已退场」状态。
 */
@Composable
private fun SettingsPage.BranchRuleColumn(
    rules: List<SceneRule>,
    ids: List<Int>,
    freshId: Int,
    menus: BranchMenuState,
    anchors: List<RuleAnchors>,
) {
    //  这一页的行能不能点：**只看整页那一道闸**（主开关 × 链路 × 只读）。这一颗键 / 这一档组合
    //  自己的 `enabled` **不参与**：停用的那一份照样要能把场景配好、再回去启用，拿它去灰掉整张表
    //  等于先把这条顺序堵死（与「独立设置」页同一条口径）。
    val rowsEnabled = pageWritable()
    //  **整块重复**（条件与手势都被上面某一块盖住）先算出来：行尾要标一句「与上面重复」，
    //  点「确认」时也要拦（见 `branchRulesBlockedReason`）—— 两处读同一份判据。
    val duplicated = duplicateBlockIndexes(rules)
    Column(Modifier.fillMaxWidth().padding(horizontal = PAGE_MARGIN)) {
        //  表非空时表头常驻一条 TopTips；空表时交给空态自己说（那里讲的是「此刻会发生什么」，
        //  没有条件可解释，这句会变成一句悬空的规则）。
        Spacer(Modifier.height(SECTION_TITLE_PAD_TOP))
        TopTips(
            title = I18n.get("command_branch_condition_logic_title"),
            text = I18n.get("command_branch_condition_logic_hint"),
            modifier = Modifier.fillMaxWidth(),
        )
        // 只剩一条时它**不自己收缩**：那一条的消失由外层空态那一套接管（见 `BranchCards` 里
        //  那个 effect）。不然数据被移除之前先闪一帧收缩，就成了「行先缩、空态再长」两段。
        val shrinkable = rules.size > 1
        rules.forEachIndexed { index, rule ->
            key(ids[index]) {
                BranchRow(
                    rule = rule,
                    spec =
                        RuleRowSpec(
                            index = index,
                            swipe = chrome.swipe,
                            anchors = anchors[index],
                            fresh = ids[index] == freshId,
                            exiting = shrinkable && menus.deletingAt == index,
                            enabled = rowsEnabled,
                            //  停用优先于重复：停用的块根本不参与判定，说「重复」会指错原因
                            state =
                                when {
                                    !rule.enabled -> RuleState.OFF
                                    index in duplicated -> RuleState.DUPLICATE
                                    else -> RuleState.NORMAL
                                },
                        ),
                    menus = menus,
                )
            }
        }
    }
}

/**
 * 列表里的一行 —— 行本体 + 它自己那份进出场。
 *
 *  ## 进场只给「刚加的那一行」
 *
 *  [RuleRowSpec.fresh] 是「这一行的身份 == 刚加的那一个」。老行在载入那一刻就该是可见的 ——
 *  进页时整片展开，看着像页面还没准备好。
 *
 *  ## 退场
 *
 *  `exiting` 由「删除确认」那一位驱动，规格与「多条命令」的步骤行**同一套**
 *  （[STEP_ROW_ENTER] / [STEP_ROW_EXIT]）：两个页面上「行走了」应当是同一个观感。
 *  退场期间数据还在（见 `BranchMenuState.deletingAt`），所以这一行仍被组合着，动画播得完。
 *
 *  行距挂在 `AnimatedVisibility` **里面**（且挂在行首）：退场时它跟着高度一起收掉，下面的行是
 *  一次平滑上移，而不是「收完再跳一档间距」；挂行首还让「最后一条 + 表尾注脚」的间距等于注脚
 *  自己的 6dp（与「自定义命令」页的 root 提示同一档）。
 */
@Composable
private fun SettingsPage.BranchRow(
    rule: SceneRule,
    spec: RuleRowSpec,
    menus: BranchMenuState,
) {
    // 首帧可见性：老行 true（不播进场），刚加的那一行从 false 起（播一次）
    val state = remember { MutableTransitionState(!spec.fresh) }
    //  **播过就把「刚加的那一行」这笔账清掉**：不清的话这一行会一直带着 `fresh = true`，
    //  而 `MutableTransitionState` 是跟着行一起新建的 —— 页面一旦重建（进「选择应用」页挑完
    //  返回、来源页的组合已经注销），它又按 `!fresh = false` 从头播一遍进场。
    //  真机表现：「刚加一行 → 去挑动作 → 回来整行又展开一次」。
    //  清在这里而不是 `BranchRow` 之外：只有这一行知道自己已经上过场了。
    LaunchedEffect(Unit) {
        if (spec.fresh) branchDraftNow().freshId = NO_FRESH_ROW
    }
    LaunchedEffect(state, spec.exiting) { state.targetState = !spec.exiting }
    AnimatedVisibility(visibleState = state, enter = STEP_ROW_ENTER, exit = STEP_ROW_EXIT) {
        //  块与块之间的间距**不在这里给**：小标题自己带上间距（上 16 / 下 0，见 `SectionTitle`），
        //  这里再补一档就成了 24dp。行距原本挂在行首（第一条不挂）是为了让「行与行之间」
        //  保持一档、最后一条下面只留注脚自己那 6dp —— 那个理由现在由标题那层负责。
        Box {
            //  两格各自「有没有选完」先算出来：文案与行首图标都看它
            //  （条件那格还要 `isUsable` —— 选了种类但没选取值，写下去也存不住）。
            //  一块可能带**好几条**条件，**每条各占卡片里的一行**（一条条件一个入口行）。
            //  一条都没配时也给一行「未选择条件」（`empty = true`），让用户知道这一格要配什么。
            //  以前是用 ` + ` 拼在同一行里 —— 两条以上时读起来像一句话，看不出是「且」的关系。
            val conditionLines = ruleConditionLines(rule)
            //  每一档动作各占一行：**这一块完整地管它能配的每一档**（翻转的核心）。
            val actionLines = ruleActionLines(rule)
            RuleBlock(
                // 「场景 1」「场景 2」—— 一份表里第几块，标题上直接写出来
                index = spec.index,
                state = spec.state,
                text =
                    RuleText(
                        conditionLines = conditionLines,
                        conditions = rule.conditions.size,
                        actions = actionLines,
                        handBack = rule.handBack,
                        handBackVisible = branchDraft.comboId == null,
                    ),
                cells =
                    RuleCells(
                        swipe = spec.swipe,
                        anchors = spec.anchors,
                        //  点的是**第几条**条件那一行 —— 打开「挑一条场景条件」路由页
                        onCondition = { condIndex, title, currentKind ->
                            if (menus.deletingAt >= 0) return@RuleCells
                            openConditionPicker(
                                title = title,
                                ruleAt = spec.index,
                                slot = condIndex,
                                currentKind = currentKind,
                            )
                        },
                        onActionPick = { trigger, token ->
                            if (menus.deletingAt >= 0) return@RuleCells
                            val now = branchDraftNow().scenes.getOrNull(spec.index) ?: return@RuleCells
                            branchDraftNow().update(spec.index, now.copy(actions = now.actions + (trigger to Action.parse(token))))
                        },
                        //  条件行长按拖动松手换顺序 —— 只改这一块的草稿，确认才落盘
                        onMoveCondition = { from, to ->
                            if (menus.deletingAt < 0) moveBranchCondition(spec.index, from, to)
                        },
                        //  这一颗是整块的属性（不是哪一档动作），拨动只改草稿 —— 与条件行同一趟确认。
                        onHandBack = { on ->
                            if (menus.deletingAt >= 0) return@RuleCells
                            //  整键交还只服务单键；组合键没有入口，这里再挡一道，避免残留写回。
                            if (branchDraft.comboId != null) return@RuleCells
                            branchDraftNow().scenes.getOrNull(spec.index)?.let {
                                branchDraftNow().update(spec.index, it.copy(handBack = on))
                            }
                        },
                        onMenu = {
                            if (menus.deletingAt >= 0) return@RuleCells
                            menus.menuAnchor = spec.anchors.menu
                            menus.menuAt = spec.index
                        },
                        //  整页闸门关着 ⇒ 几行都置灰（菜单那颗仍可用，见 `RuleCells.enabled`）
                        enabled = spec.enabled,
                        //  **每一块**的场景卡末尾都跟一行「添加条件」—— 它加的是**这一块的一条条件**
                        //  （不是一整块场景，整块那个入口在顶栏），所以每块各有一份才对。
                        onAddCondition = {
                            openConditionPicker(
                                title = I18n.get("command_branch_add"),
                                ruleAt = spec.index,
                                slot = -1,
                                currentKind = null,
                            )
                        },
                    ),
            )
        }
    }
}

/**
 * 这一块每一档动作各自那一行 —— 没配的那一档写「跟随默认」并压禁用色。
 *
 *  「跟随默认」与「无操作」是两件事：前者这一档不被这块接管（继续往下找 / 回落按键绑定），
 *  后者是命中后这一档什么都不做、属于配好了的一档（见 `SceneRule` 的类注释）。
 *  **只有「跟随默认」压一档色** —— 压灰会被读成「这一档还没设」。
 *
 *  行首一律是**这一档的手势字形**（不是动作自己的字形）：三行并排时「哪一行是哪一档」得先
 *  看得出来，之后才是它右边写的那个动作（见 `gestureIcon`）。
 *
 */
private fun SettingsPage.ruleActionLines(rule: SceneRule): List<ActionLine> =
    blockGestures().map { trigger ->
        val action = rule.actionOf(trigger)
        ActionLine(
            trigger = trigger,
            text = actionTextOf(action),
            empty = action is Action.Follow,
            icon = PageIcons.gestureIcon(trigger),
            action = action,
        )
    }

/**
 * 小标题那一行 —— 「条件 N」+ 右端那颗「更多」。
 *
 *  「与上面重复」标在**这一行**（不是每一条条件行）：它说的是整块白写，不是某一条条件的问题，
 *  一块只说一次就够。与「已停用」标在每一行上不同 —— 那一条说的是「这一块不参与判定」，
 *  用户扫条件时每一行都想看见。
 *
 *  与各页的小标题**同一个组件**
 *  （同一档字号、颜色、行高）：「条件 N」是这一块的小标题，不是正文。横向只把库里那 32dp
 *  改成 16dp —— 库默认那 32 是「整幅宽的一行」上的数，而这一页的外层已经让过一档 `PAGE_MARGIN`
 *  （16），再照抄就落到 48；16 + 16 仍压在页内小标题那条线（32）上
 *  （真机口径：两者字头都落在 112px @3.5x）。
 */
@Composable
private fun RuleTitleRow(
    index: Int,
    /** 这一块整体处在哪一档（见 [RuleState]）。 */
    state: RuleState,
    /** 这一块配了几条条件 —— 行尾那个 `3/9` 读它。 */
    conditions: Int,
    cells: RuleCells,
) {
    SectionTitle(
        text = I18n.format("command_branch_item", index + 1),
        modifier = Modifier.heightIn(min = RULE_TITLE_HEIGHT),
        //  左右缩进比页面小一档（外层已有 `PAGE_MARGIN`）
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        //  行尾两格：那颗「更多」与一格计数 —— 顺序是**菜单在前、计数在最后**（用户口径
        //  「counter 和菜单换个位置」）；样式在 `MoreButton` / `TitleCounter` 里（场景与命令列表共用一份）。
        //
        //  内缩给的是 [SECTION_TITLE_TRAILING_GLYPH_INSET]（10dp），不是默认那 [SECTION_TITLE_TRAILING_END]：
        //  这一行已经在外层 `PAGE_MARGIN` 加本节 `insideMargin` 里面，默认那个数是按「整幅宽的一行」
        //  算的，再补一次就多缩一格。
        //
        //  这 10dp 现在补的是**计数那格**：行尾最后一个元素是文字，文字没有菜单格那 10dp 的内缩，
        //  补上之后它的右边缘与那颗字形的右边缘落在同一条线上。
        trailingEndPadding = SECTION_TITLE_TRAILING_GLYPH_INSET,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                //  前置那一格是「已停用」那半句 —— 它是这一页自己的话，不属于「菜单 + 计数」那套几何
                RuleStateHint(state)
                //  菜单与计数的几何由 [SectionTitleTrailingMore] 定 —— 与「命令详情 / 命令步骤」
                //  两行同一份，三处不该各算一遍。
                //
                //  这一行的内缩由上面那 10dp 给到，点击格贴住内容右边缘、字形居中。
                //  别按「与字头对称」去调 —— 这一页字头在 32dp，两者本来就不对称，跟多条命令一致才是口径。
                SectionTitleTrailingMore(
                    anchor = cells.anchors.menu,
                    onMenu = cells.onMenu,
                    length = conditions,
                    max = SceneRule.MAX_CONDITIONS,
                )
            }
        },
    )
}

/**
 * 这一行现在处在哪一档 —— 行尾那半句话显示哪一句。
 *
 *  「顺序上轮不到谁」这一页不替用户算（表里怎么排就怎么执行，判定侧本来就是「从上往下第一条
 *  成立的赢」）；唯一还算的是**整块重复**：两块完全一样时后一块必输，那是配错了、不是排序问题。
 */
internal enum class RuleState {
    NORMAL,

    /** 这一条自己关着（行尾菜单里的停用）—— 弱色「已停用」。 */
    OFF,

    /** 这一块与上面某一块完全一样（见 [duplicateBlockIndexes]）—— 红字「与上面重复」。 */
    DUPLICATE,
}

/** 一行「是第几条、跟哪两格、要不要播进出场」—— 这六样合起来就是「这一行长什么样」，摊平只会让 [BranchRow] 与它下面两层各抄一遍。 */
private class RuleRowSpec(
    val index: Int,
    val swipe: SingleOpenSwipe<String>,
    val anchors: RuleAnchors,
    val fresh: Boolean,
    val exiting: Boolean,
    /** 行尾那半句话说什么（见 [RuleState]）。 */
    val state: RuleState,
    /** 这一块两行能不能点（整页闸门，见 `RuleCells.enabled`）。 */
    val enabled: Boolean = true,
)

/** 「没有正在退场的行」的哨兵 —— 与 `BranchMenuState.deletingAt` 的初始值同义。 */
internal const val NO_EXITING_ROW = -1

/** 退场播完再多等一帧才动数据：让收缩的最后一帧先落到屏幕上，删完不会看到一次跳变。 */
internal const val ROW_EXIT_SETTLE_MS = 40L

/** 每一块小标题行尾那颗「更多」的菜单锚点 —— 一块一套。 */
private class RuleAnchors {
    val menu = PreciseClickState()
}

/**
 * 小标题那一行的**最小**高度 —— 标题与右端那颗三点都在这一行里竖居中。
 *
 *  32dp 是 [SmallTitle] 自己的下界（12sp 的字 + 上下各 8dp 内边距）；写成固定高度会把字裁掉半行。
 */
private val RULE_TITLE_HEIGHT = 32.dp

/**
 * 一行两列那四个「点哪个 / 点了做什么」，外加那一行末尾的「添加场景」。
 *
 *  它们只在 [RuleBlock] 里组一次、往下传给条件格 / 动作格 / 行尾三点，摊平就是十几个行参。
 */
private class RuleCells(
    val swipe: SingleOpenSwipe<String>,
    val anchors: RuleAnchors,
    /** 点了**第几条**条件那一行 —— 打开「挑一条场景条件」路由页。 */
    val onCondition: (index: Int, title: String, currentKind: ConditionKind?) -> Unit,
    /** 整页动作列表里选了一个动作 token —— 写进这一块对应的那一档。 */
    val onActionPick: (GestureTrigger, String) -> Unit,
    /** 条件行长按拖动松手：把第 from 条挪到第 to 条（只改草稿）。 */
    val onMoveCondition: (from: Int, to: Int) -> Unit,
    /** 动作卡顶部那颗「整键交还系统」拨动过 —— 只改草稿，确认才落盘。 */
    val onHandBack: (Boolean) -> Unit,
    val onMenu: () -> Unit,
    /**
     * 这一块的两行**能不能点** —— 只看整页那道闸（主开关 × 链路 × 只读）。
     *
     *  这一颗键 / 这一档组合自己的 `enabled` 不参与：停用的那一份照样要能先把场景配好、
     *  再回去启用（与「独立设置」页同一条口径）。菜单那一颗始终可用，否则连「删掉这条场景」
     *  都做不了。
     */
    val enabled: Boolean = true,
    /** 点卡尾「添加场景」那一行 —— 直接跳页挑条件（`slot = -1` 表示追加）。 */
    val onAddCondition: () -> Unit,
)

/** 一条规则那两行「写什么、配哪颗字形」—— [RuleBlock] 只管怎么排，写什么由这一份给。 */
private class RuleText(
    /**
     * 条件那几行 —— **一条条件一个**，每一条一个入口行。
     *
     *  空表时不预插条件行，卡尾只留「添加场景」一行。
     */
    val conditionLines: List<ConditionLine>,
    /**
     * 这一块**真的**配了几条条件 —— 小标题行尾那个 `3/9` 读它（[SceneRule.MAX_CONDITIONS] 是上限）。
     *
     *  不能拿 [conditionLines] 的条数顶：一条都没配时那张表里也有一行「未选择条件」占位，
     *  按行数会读成「已经配了一条」。
     */
    val conditions: Int,
    /** 动作那几行 —— **一档一个**（单击 / 双击 / 长按，组合键只有两档）。 */
    val actions: List<ActionLine>,
    /** 动作卡顶部那颗开关 —— 这一块命中时整颗键交还系统（见 [SceneRule.handBack]）。 */
    val handBack: Boolean,
    /** 整键交还只在单键场景显示；组合键不提供这个入口。 */
    val handBackVisible: Boolean = true,
)

/**
 * 一档动作那一行 —— 哪一档、写什么、配哪颗字形、是不是还没配。
 *
 *  没配（[empty]）与「无操作」是两件事：前者这一档不被这一块接管，后者是命中后什么都不做
 *  （见 `SceneRule` 的类注释）。两档的文字与配色因此也不同（[empty] 压禁用色）。
 */
internal class ActionLine(
    val trigger: GestureTrigger,
    val text: String,
    val empty: Boolean,
    val icon: ImageVector,
    /** 这一档现在那个动作（`ActionFollow` 时为 Follow）。 */
    val action: Action,
)

/**
 * 一条规则那一块 —— **小标题 + 两张卡**：上面一张是条件、下面一张是命令。
 *
 *  为什么不再左右并排：条件与命令都是长句（「微信 在前台」/「以小窗口打开 微信」），
 *  一行里各占一半时两边都在打省略号，看不出选的是哪一条；竖下来各自整行，读起来才是
 *  「这一条什么时候、做什么」。小标题写「条件 N」，删掉一条之后序号也跟着重排。
 *
 *  为什么拆成两张卡：条件回答「什么情况下」、命令回答「做什么」，是同一个场景的两个问题。
 *  合成一张、中间加一条加深带时，读起来还是「一件事的两段」；拆开之后两问各自成块
 *  （用户口径「场景和动作分隔开，用两个卡片」）。
 *
 *  两格各自可点（上面换条件、下面换动作），所以是两个独立的触点，各挂一份
 *  [preciseClickAnchor]：菜单弹在**被点的那一格**旁边，而不是整块。
 *
 *  这一条自己的菜单（停用 / 启用、删除）挪到小标题那一行右端：两张卡都通栏之后，
 *  中间没有位置再放那颗三点了；挂在标题行也不会和两格的点击区抢。
 *
 *  @param text 两张卡写什么、各配哪颗字形（见 [RuleText]）
 *  @param cells 这一块里可点的几处：两格、那颗「更多」，以及并进场景卡末尾的那行「添加场景」
 *    （见 [RuleCells]）
 */
@Composable
private fun SettingsPage.RuleBlock(
    index: Int,
    /** 这一块整体处在哪一档（见 [RuleState]）—— 「与上面重复」/「已停用」/ 什么都不说。 */
    state: RuleState,
    text: RuleText,
    cells: RuleCells,
) {
    Column(Modifier.fillMaxWidth()) {
        RuleTitleRow(index, state, text.conditions, cells)
        //  场景与动作**各一张卡**（用户口径「场景和动作分隔开，用两个卡片」）：
        //  上面回答「什么情况下」，下面回答「做什么」。
        //  两张卡各自可点，行尾那枚选择器说明「点开还有一层」（换条件 / 换动作）。
        Card(modifier = Modifier.fillMaxWidth(), cornerRadius = CARD_CORNER) {
            //  与命令步骤同一处理：分隔线画在滑动层之外，展开菜单时不会被 COUI 隐藏。
            CardListGroup(showDividers = false) {
                //  **一条条件一个 item**：一块可以带好几条条件（同种类之间「或」、不同种类之间「且」），
                //  每条各占卡片里的一行 —— 点哪一行就在**那一行**旁边弹条件菜单。
                text.conditionLines.forEachIndexed { condIndex, line ->
                    item(key = condIndex) {
                        Box {
                            val disabledTint = COUITheme.colorScheme.disabledNeutral
                            val swipeId = "cond:$index:$condIndex"
                            val swipeState = cells.swipe.stateFor(swipeId)
                            val scope = rememberCoroutineScope()
                            val moveUpColor = SwipeActionKind.MoveUp.color()
                            val moveDownColor = SwipeActionKind.MoveDown.color()
                            val swipeItems =
                                buildList<Triple<String, Color, () -> Unit>> {
                                    if (condIndex > 0) {
                                        add(
                                            Triple(I18n.get("common_move_up"), moveUpColor) {
                                                cells.onMoveCondition(
                                                    condIndex,
                                                    condIndex - 1,
                                                )
                                            },
                                        )
                                    }
                                    if (condIndex < text.conditionLines.lastIndex) {
                                        add(
                                            Triple(I18n.get("common_move_down"), moveDownColor) {
                                                cells.onMoveCondition(
                                                    condIndex,
                                                    condIndex + 1,
                                                )
                                            },
                                        )
                                    }
                                }
                            SwipeActionItem(
                                modifier = Modifier.trackSwipeRow(cells.swipe, swipeId),
                                actions =
                                    swipeItems.map { (label, color, _) -> SwipeAction(label = label, color = color) },
                                onActionClick = { actionIndex ->
                                    scope.launch { swipeState.close() }
                                    swipeItems[actionIndex].third()
                                },
                                state = swipeState,
                                enabled = cells.enabled,
                                //  与命令步骤同口径：一条也能删，「还没配完」由保存时的校验拦截。
                                onDelete = { deleteBranchCondition(branchDraftNow(), index, condIndex) },
                            ) {
                                ArrowPreference(
                                    title = line.text,
                                    //  整页只读 / 闸门关着时这一行点不动（联动见 `RuleCells.enabled`）
                                    enabled = cells.enabled,
                                    //  没配完的那一条：图标与文字**都压到禁用色**（同一档）。
                                    titleColor =
                                        if (line.empty) {
                                            BasicComponentColors(disabledTint, disabledTint)
                                        } else {
                                            BasicComponentDefaults.titleColor()
                                        },
                                    startAction =
                                        rowStartIcon(
                                            line.icon,
                                            fallback = if (line.empty) disabledTint else LocalContentColor.current,
                                        ),
                                    onClick = { cells.onCondition(condIndex, line.text, line.kind) },
                                    modifier = Modifier.background(COUITheme.colorScheme.cardBackground),
                                )
                            }
                            AppDivider(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(
                                        start = 16.dp + ROW_ICON_SIZE + 16.dp,
                                        end = DividerDefaults.CardInset,
                                    ),
                            )
                        }
                    }
                }
                //  表尾那行「添加条件」**并进同一张卡** ——
                //  它与上面几条条件同属「场景列表」，另起一张卡会读成「又多了一块场景」。
                item {
                    ArrowPreference(
                        title = I18n.get("command_branch_add"),
                        //  **到顶了（九条）就点不动**：与 `appendCondition` 里那道闸同一句原因。
                        enabled = text.conditions < SceneRule.MAX_CONDITIONS,
                        startAction = rowStartIcon(PageIcons.StepAdd),
                        onClick = cells.onAddCondition,
                    )
                }
            }
        }

        Spacer(Modifier.height(RULE_CARD_GAP))
        RuleActionRows(index, text, cells)
    }
}

/**
 * 动作那几行（**单独一张卡**）—— 一档一行：单击 / 双击 / 长按，组合键只有两档。
 *
 *  翻转之后「一块 = 它能配的每一档」就落在这里：一块场景命中时，这几行各自决定那一档做什么。
 *  没配的那一档写「跟随默认」并压禁用色 —— 它与「无操作」是两件事（见 [ActionLine]）。
 *
 *  这一块自己关着时，**不在这些行上标「已停用」**：那一句只在整块的小标题上写一次
 *  （用户口径）。逐行再写一遍同一句话，扫列表时看着像每一档各自停用了。
 *
 *  **行数与档位名都不写死在这里**：一张卡几行由 `text.actions` 给（源头是 `sceneGesturePages()`），
 *  名字走 `gestureLabel` —— 那两支就是接自定义手势的地方，这一层不必动。
 *
 *  卡顶那颗「匹配场景后交给系统」是**整块**的开关，不属于任何一档：它开着时下面几档一律不执行。
 *  放在档位行之前而不是之后 —— 它是读这几行的前提，扫一眼先看到「这一块是不是交给系统」。
 *
 *  开关打开后，下面几档**本来就不会执行**（命中即整颗键交给系统），列表跟着收起；
 *  开关行的标题与副标题都固定（开 / 关同一句），副标题说明组合键会一起失效。
 */
@Composable
private fun SettingsPage.RuleActionRows(
    index: Int,
    text: RuleText,
    cells: RuleCells,
) {
    val disabled = COUITheme.colorScheme.disabledNeutral
    //  开 / 关各一句：开 = 不执行下面的场景动作, 关 = 按下面各档位配置的动作执行。
    val handBackSummary =
        if (text.handBack) {
            I18n.get("command_branch_hand_back_matched_desc_on")
        } else {
            I18n.get("command_branch_hand_back_matched_desc_off")
        }
    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = CARD_CORNER) {
        CardListGroup {
            if (text.handBackVisible) {
                item {
                    SwitchPreference(
                        checked = text.handBack,
                        onCheckedChange = cells.onHandBack,
                        title = I18n.get("command_branch_hand_back_matched"),
                        //  副标题按开关状态写明会发生什么
                        summary = handBackSummary,
                        enabled = cells.enabled,
                        startAction = rowStartIcon(PageIcons.HandBack),
                    )
                }
            }
            //  整键交还打开 ⇒ 这几档不执行，整段不画（见本函数开头）。
            if (!text.handBack) {
                text.actions.forEach { line ->
                    item {
                        ActionPickerPreference(
                            title = line.text,
                            current = line.action,
                            dialogTitle = gestureLabel(line.trigger),
                            //  整页只读 / 闸门关着时点不动（与条件行同一道闸，见 `RuleCells.enabled`）
                            enabled = cells.enabled,
                            titleColor =
                                if (line.empty) {
                                    BasicComponentColors(disabled, disabled)
                                } else {
                                    BasicComponentDefaults.titleColor()
                                },
                            startAction =
                                rowStartIcon(
                                    line.icon,
                                    fallback = if (line.empty) disabled else LocalContentColor.current,
                                ),
                            filter = ActionPickerFilter(branchGroups = true),
                            onPick = { token -> cells.onActionPick(line.trigger, token) },
                            onOpenPicker = { _ -> openSceneBinding(index, line.trigger) },
                        )
                    }
                }
            }
        }
    }
}

/** 场景卡与动作卡之间的间距 —— 与「块与块之间」同一档（小标题自带的上间距是 16dp，这里取更紧的一档）。 */
private val RULE_CARD_GAP = 8.dp

// 条件执行行里的那几件小件 —— 条件行写什么、行尾那句「已停用」的注脚。
// 整块卡片怎么排在上面，行内文案与行尾记号在这里。

/**
 * 条件那几行写什么 —— 一条条件一行，没配完的那一条 `empty = true`（压禁用色）。
 *
 */
internal fun SettingsPage.ruleConditionLines(rule: SceneRule): List<ConditionLine> =
    rule.conditions.map { condition ->
        ConditionLine(
            //  插进来的空条件 / 只选了种类没选取值：这一行写「未选择条件」并压禁用色
            text =
                if (condition.isUsable) {
                    conditionRowTitle(condition, ::appNameOf)
                } else {
                    I18n.get("command_branch_pick_condition")
                },
            icon = conditionLineIcon(condition),
            empty = !condition.isUsable,
            //  框前面那个种类名要念对档：`前台应用 - [微信]` / `前台应用以外 - [微信]`
            kind = condition.kind,
        )
    }

/**
 * 条件那一行的行首字形 —— 取**父图标**：这一条属于哪一类条件就给哪一类的字形
 * （[conditionIcon]：插头 / 路由器 / 耳机 / 一台手机…），不再按**取值**换（子图标已去掉）。
 *
 *  以前是「跟着取值给」：亮屏与锁屏、WiFi 开与关各一颗，一列条件扫下来全是只差一道斜杠的图，
 *  读起来比文字还费劲。现在一列里每行一眼分得出「是充电还是 WiFi」，具体哪个取值由文字说。
 *
 *  还没选种类的那一条（刚插进来的空条件）给父级那颗 [PageIcons.Scene]。
 */
private fun conditionLineIcon(condition: BranchCondition): ImageVector = condition.kind?.let(::conditionIcon) ?: PageIcons.Scene

/** 条件那**一行**写什么、配哪颗字形、是不是还没配完 —— 一条条件一个，卡片里各占一行。 */
internal class ConditionLine(
    val text: String,
    val icon: ImageVector,
    /** 这一条还没配完（刚插进来的空条件 / 只选了种类没选取值）⇒ 图标与文字压禁用色。 */
    val empty: Boolean,
    /**
     * 这一条条件的**种类** —— 只有应用那一族读它（框前面那个种类名：
     *  `前台应用 - [微信]` 与 `前台应用以外 - [微信]` 不能念成同一句）。
     *
     *  占位行（「未选择场景」）给 `null`：它没有种类。
     */
    val kind: ConditionKind? = null,
)

/**
 * 行尾那半句话 —— 「已停用」（弱色）/「与上面重复」（红字）/ 什么都不画。
 *
 *  **只有这一份**，而且**只用在小标题那一行**：一块场景停用时，整块的小标题上写一次就够了；
 *  条件行与动作行不再逐行重复（用户口径：只保留小标题那个）。「与上面重复」同样只在小标题上 ——
 *  那说的是这一整块与上一块撞了。
 */
@Composable
internal fun RuleStateHint(state: RuleState) {
    when (state) {
        RuleState.NORMAL -> {
            //  正常那一档什么都不画
        }

        RuleState.OFF -> {
            //  与按键列表行尾那半句同一份（见 `DisabledStateText`）
            DisabledStateText()
        }

        RuleState.DUPLICATE -> {
            //  红色：这不是「暂时不生效」，是**配错了** —— 后一块一个字都不会执行，
            //  点「确认」时也会被拦下来（见 `branchRulesBlockedReason`）
            Text(
                I18n.get("command_branch_same_scene"),
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.error,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
    }
}

/**
 * 删除一条规则的收尾 —— dialog 确认里已经写盘（见 [deleteScene]），这里只等那一行播完收缩，
 * 再把草稿同步到写下去的那张表。
 *
 *  写盘在 [deleteScene] 里做的是 `draft.rebase(next)`：草稿已经不含这一块了。为了那 260ms 的
 *  退场动画，`BranchCards` 在 `deletingAt >= 0` 期间不刷新 `shownRules` 快照，继续画这一行；
 *  动画播完，这里把 `deletingAt` 归位，快照随即同步成新表。
 *
 *  **删掉的是最后一块时不等**：那一行本身不播行退场（`shrinkable` 只看快照条数），
 *  整块交给外层「空态 / 表格」的转场 —— 在这里多等一截只会让空态晚出现。
 */
@Composable
internal fun BranchDeleteEffect(
    draft: BranchDraft,
    menus: BranchMenuState,
) {
    LaunchedEffect(menus.deletingAt) {
        val at = menus.deletingAt
        if (at < 0) return@LaunchedEffect
        if (draft.scenes.isNotEmpty()) delay(STEP_ROW_EXIT_MS + ROW_EXIT_SETTLE_MS)
        menus.deletingAt = NO_EXITING_ROW
    }
}

/**
 * 删除**一条条件**的收尾 —— 确认之后从草稿里摘掉那一条。
 *
 *  **不能按「确认那一刻的下标」删**：菜单关掉之后，行上的「更多」仍然可点
 *  （改另一条 / 删另一条 / 再加一条），下标会漂移 —— 按旧下标删就是删掉了另一条条件。
 *  所以确认那一刻先把**那一条条件本身**记下来，再按身份重新定位；找不到、或者那一位
 *  已经不是它了就不删（宁可不删，不能错删）。
 */
@Composable
internal fun SettingsPage.BranchConditionDeleteEffect(
    draft: BranchDraft,
    menus: BranchMenuState,
) {
    LaunchedEffect(menus.exitingCond) {
        val target = menus.exitingCond ?: return@LaunchedEffect
        val cond =
            draft.scenes
                .getOrNull(target.at)
                ?.conditions
                ?.getOrNull(target.index) ?: run {
                menus.exitingCond = null
                return@LaunchedEffect
            }
        if (menus.exitingCond != target) return@LaunchedEffect
        val now = draft.scenes.getOrNull(target.at)?.conditions ?: emptyList()
        val at =
            findLastIndexOf(now, cond).takeIf { it >= 0 } ?: target.index
        if (now.getOrNull(at) != cond) {
            XLog.w("删除条件：那一行已被改过（位置已变），这一条不删")
        } else {
            deleteBranchCondition(draft, target.at, at)
        }
        menus.exitingCond = null
    }
}

/** 从后往前找同一条条件 —— 重复条件按值相等，删后一次不能误删前一次。 */
private fun <T> findLastIndexOf(
    list: List<T>,
    value: T,
): Int {
    for (index in list.indices.reversed()) {
        if (list[index] == value) return index
    }
    return -1
}

/**
 * 行尾「更多」菜单里「停用 / 启用这一条」那一行 —— 与「按键绑定」页那一行同一个语义：
 * 写的是这一条自己的 `SceneRule.enabled`。放在这个文件而不是菜单那边。
 *
 *  **停用要确认、启用不要**（三处同一条规矩）：停用之后这一条按下去不再命中，而它下面就是
 *  「删除」；启用只是把它开回来，没有可失去的东西。两种都**直接写盘**，
 *  不等右下角那颗「确认」（见 [setSceneEnabled]）。
 */
internal fun SettingsPage.branchToggleRow(
    rules: List<SceneRule>,
    at: Int,
    menus: BranchMenuState,
): MenuEntry.Row {
    val off = rules.getOrNull(at)?.enabled == false
    return MenuEntry.Row(
        title =
            if (off) {
                I18n.get("command_branch_enable")
            } else {
                I18n.get("command_branch_disable")
            },
        icon = if (off) PageIcons.KeyUnlocked else PageIcons.KeyLocked,
    ) {
        menus.menuAt = -1
        if (off) {
            toggleSceneEnabled(at, true)
        } else {
            //  停用先弹确认窗（`BranchToggleDialog`，由 `BranchCards` 挂在页面里）
            menus.toggleAt = at
        }
    }
}

/**
 * 停用 / 启用写盘之后的回执 —— 「已启用 场景 2」，与按键页那两颗同一句。
 *
 *  只在真写下去（[SceneBlockSave.Saved]）时报一句；新加的块还写不了盘时什么都不说 ——
 *  开关行已经翻了，右下角那颗「确认」会亮起来。
 */
internal fun SettingsPage.toggleSceneEnabled(
    at: Int,
    enabled: Boolean,
) {
    if (setSceneEnabled(at, enabled) != SceneBlockSave.Saved) return
}

/**
 * 这一块里要画哪几档动作 —— **与「场景动作」页的档位清单同一份**（`sceneGesturePages()`）。
 *
 *  组合键只有单击 / 长按（双击与多击在组合上没有定义，见 `ComboKey`）；一颗键则是
 *  `GestureTrigger.slotsOn(...)`（单击 / 双击 / 长按，这颗键打开了多击才多出三击 / 四击）。
 *  判据与判定侧同一条：摆一行写进去也永远不会命中的动作，比少一行更糟。
 */
internal fun SettingsPage.blockGestures(): List<GestureTrigger> = sceneGesturePages()

/**
 * 一档动作那一行写什么 —— 应用那一族要带上「具体是哪一个」（`微信(小窗 扫一扫)`）。
 *
 *  整句由 `stepTitleWithTarget`（= core 的 `CommandTitle`）拼，与步骤行、执行提示同一份实现，
 *  所以这里也是「父动作名: 子动作名」（`系统开关: NFC - 切换`）。
 *  目标**整段**交给它（`appTargetLabelOf(action)` 已含括号）—— 走 `stepTitle` 的话
 *  名字回调那层还会再补一次「(小窗)」，真机上就是 `应用(小窗 组件)(小窗)`。
 */
internal fun SettingsPage.actionTextOf(action: Action): String =
    when {
        action is Action.Follow -> I18n.get("command_branch_action_follow")
        !action.isBound -> I18n.get("action_none")
        else -> stepTitleWithTarget(action.token) { target -> appTargetLabelOf(target) }
    }
