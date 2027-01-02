package com.lookie.opluskey.ui.screen.command

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandKind
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.addCommand
import com.lookie.opluskey.ui.feedback.rememberTick
import com.lookie.opluskey.ui.input.InputCardView
import com.lookie.opluskey.ui.input.InputSpec
import com.lookie.opluskey.ui.input.hideIme
import com.lookie.opluskey.ui.input.isImeVisible
import com.lookie.opluskey.ui.kit.MAX_NAME_LENGTH
import com.lookie.opluskey.ui.kit.TitleCounter
import com.lookie.opluskey.ui.kit.codePointLength
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.text.commandKindLabel
import com.lookie.opluskey.ui.screen.configWritable
import com.lookie.opluskey.ui.state.command.CommandListEditState
import com.lookie.opluskey.ui.state.command.CommandUiState
import com.lookie.opluskey.ui.state.page.CommandForm
import io.github.suqi8.coui.kmp.basic.ChipTab
import io.github.suqi8.coui.kmp.basic.ChipTabDefaults
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollHorizontal
import kotlinx.coroutines.launch

// 「自定义命令」页的骨架 —— 类型选择器带、两页的 pager、以及那几条只在整页上跑一次的副作用。
//
// 一页的内容在 `CommandPage.kt`、「已保存的命令」那段网格在 `SavedCommands.kt`、
// 六个确认窗在 `CommandDialogs.kt`。这里只管「pager 在哪一页、那几个位归谁」。
//
// 拆之前这里是 626 行一个函数（含三层 lambda 里的整页内容），改一行得先数括号。

/**
 * 「已保存的命令」里单条命令卡的行高下限 = 卡宽 × 本值。
 * 单条只有「一行摘要」，占满正方形会空出一大半，取一半即可。
 */
internal const val SINGLE_CARD_MIN_HEIGHT_RATIO = 0.5f

/**
 * 「支持的命令格式」卡里每行的行高（也就是整行的触达高度）。
 * 这一行整行可点，高度不够就等于把触达区缩到手指够不着。
 */
internal val FORMAT_ROW_TOUCH = 32.dp

/**
 * 「支持的命令格式」卡里**文字**离卡片左右边线的距离 —— 16dp，与卡片其它内容同一条竖线。
 *
 *  行自己的底色 / 涟漪要比这一档**往外伸**（见 [FORMAT_ROW_INSET]），所以父容器那边给的是
 *  「这一档减去它」，伸出来的那一段由行自己补。
 */
internal val FORMAT_ROW_PADDING = 16.dp

/**
 * 每一行比文字**往外多伸**多少 —— 8dp（左右各一档）。
 *
 *  于是：文字仍在 16dp 上，而行的圆角底色 / 涟漪从 8dp 铺到离卡片边 8dp 处。父容器那 16dp
 *  减去这一档，两边的和仍是 16 —— 文字不会跟着挪。
 *
 *  不取更大的一档：这一行只有 32dp 高，外扩太多时圆角块在卡片里显得又宽又扁，压过文字本身。
 */
internal val FORMAT_ROW_INSET = 8.dp

/**
 * 行那一块圆角的半径 —— 8dp。
 *
 *  比卡片那一档（`CardDefaults.CornerRadius`，12dp）小：行只有 32dp 高，12dp 已经快成胶囊了。
 *
 *  这里用**正圆角**（`RoundedCornerShape`）而不是超椭圆：`CardRow.selectedRowRing` 那条
 *  「必须超椭圆」说的是**贴着卡片轮廓画描边**的情形（正圆角会伸到卡片外面被裁掉）。这一块
 *  四周都离卡片边还有 [FORMAT_ROW_INSET]，裁不到，形状不必跟卡片同族。
 */
internal val FORMAT_ROW_CORNER = 8.dp

/**
 * 「支持的命令格式」卡里两列之间的间距（左列写法与右列说明之间）。
 *
 *  跟着 `bodyS` 的字号走：比一个全角字的宽度略窄，够把两列分开又不像两栏表格。
 */
internal val FORMAT_COLUMN_GAP = 12.dp

/**
 * 「支持的命令格式」卡里行首那颗图标的边长 —— 18dp，与那一行的 `bodyS` 字配。
 *
 *  比行高（[FORMAT_ROW_TOUCH]，32dp）小一档：图标是图例记号，不是主体，撑满行高会让六行
 *  变成六块色块。
 */
internal val FORMAT_ROW_ICON = 18.dp

/**
 * 行首图标与左列写法之间的间距 —— 8dp。
 *
 *  比 [FORMAT_COLUMN_GAP]（12dp）窄一档：图标与它后面那串写法是**同一段**（都是「这一行是什么」），
 *  两列之间的 12dp 才是真分隔；两处一样宽会读成三列。
 */
internal val FORMAT_ICON_GAP = 8.dp

/** 「命令列表」那个页签的页号 —— 三个页签里排在最左。 */
internal const val COMMAND_LIST_PAGE = 0

/** 这一页的页签数：最左的命令列表 + 单条 / 多条两个表单页。 */
internal val COMMAND_PAGE_COUNT = 1 + CommandKind.FORM_TABS.size

/** 某一类命令表单所在的页号 —— 紧跟最左的命令列表。 */
internal fun commandFormPage(kind: CommandKind): Int = 1 + CommandKind.FORM_TABS.indexOf(kind).coerceAtLeast(0)

/** 页签页号对应的表单类型；`null` = 最左那一页「命令列表」。 */
internal fun commandKindAtPage(page: Int): CommandKind? = CommandKind.FORM_TABS.getOrNull(page - 1)

/**
 * 「自定义命令」页那条胶囊类型选择器带（命令列表 / 单条 / 多条）—— 挂在顶栏的 `bottomContent` 里。
 *
 * 亮哪一个由 `pagerState.targetPage` 说了算，点它则去翻页；显隐与高度由 [SettingsPage.PageBottomBand] 管。
 */
@Composable
internal fun SettingsPage.CommandKindBand(pagerState: PagerState) {
    val labels =
        listOf(I18n.get("command_tab_list")) +
            CommandKind.FORM_TABS.map { commandKindLabel(it) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val scrollState = rememberScrollState()
        Row(
            modifier =
                Modifier
                    .horizontalScroll(scrollState)
                    .widthIn(min = maxWidth)
                    .padding(horizontal = PAGE_MARGIN, vertical = ChipTabDefaults.RowVerticalPadding),
            horizontalArrangement =
                Arrangement.spacedBy(
                    ChipTabDefaults.ItemSpacing,
                    Alignment.CenterHorizontally,
                ),
        ) {
            val selected = pagerState.targetPage.coerceIn(0, labels.lastIndex)
            labels.forEachIndexed { index, label ->
                ChipTab(
                    selected = index == selected,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                    label = label,
                )
            }
        }
    }
}

/**
 * 「自定义命令」页：表单、命令列表与右下角那颗保存 —— 从「按键绑定」页顶栏菜单 push
 * 出来的第三级页面。
 *
 *  三个页签：**单条 / 多条**两页是表单（同一份草稿的两种类型），**命令列表**那一页是整个命令库 ——
 *  原先「已保存的命令」那一片挂在两张表单的页尾，两类各列一半，翻页才看得出全貌。
 *
 * @param pagerState 三个页签的分页状态，由调用点建好传进来：类型选择器那条带子
 *   挂在顶栏（[CommandKindBand]）、内容在这一页，两棵树共用同一份状态。
 */
@Composable
internal fun SettingsPage.CommandScreen(
    scrollBehavior: ScrollBehavior,
    pagerState: PagerState,
) {
    val tick = rememberTick()
    // 这一页那几个「一次只开一个」的浮层与弹窗（风险提示 / 长按菜单 / 删除 / 填前缀）。
    val ui = remember { CommandUiState() }
    //  滚动位置**每个页签各持一份**（与「按键绑定」页那三个手势页同一套做法）。
    //  注意：几页**共用一份**的话**切回来就滚不动**：`ScrollState` 内部只有一个
    //  `scrollableState`，而 pager 滑动时相邻两页同时在场 ⇒ 两处 `verticalScroll` 挂
    //  同一个 state、互相打架（「按键绑定」页踩过同一个坑）。
    //  「点命令列表里的一张卡要滚回表单顶部」那处也读**目标那一页**这一份。
    val pageScrolls = (0 until COMMAND_PAGE_COUNT).map { rememberScrollState() }
    val scope = rememberCoroutineScope()
    val tabBlockDp = bands[Screen.COMMANDS].dp()

    //  点列表里的一张卡（或它菜单里的「编辑」）：草稿已经由卡片那边灌好了（`loadDraft`），
    //  这里负责**跳到它所属那一类的表单页**、再把那一页滚回顶部 ——
    //  停在列表页等于「点开了一条，眼前什么都没变」。
    val openSaved: (Command) -> Unit = { cmd ->
        val page = commandFormPage(cmd.kind)
        scope.launch {
            //  顺序是「先把那一页滚回顶部、再让它滑进来」：
            //  反过来的话（先瞬移到那一页、再播一段滚动动画）看起来是「内容猛地换成另一份、
            //  然后自己又动一下」—— 两次突兀叠在一起。滚到底那一页此刻还在屏幕外，瞬时归位
            //  谁也看不见，滑进来的时候已经是一屏完整的表单。
            pageScrolls[page].scrollTo(0)
            pagerState.animateScrollToPage(page)
        }
    }

    // 首次进这一页要先过一道风险提示：这一页能让用户写任意 shell 命令，
    //  而我们**不做任何检验或保护**。不确认就退出这一页（[goBack]），确认了才记下这一笔。
    //  记在配置里（`Config.commandDisclaimerAccepted`）：清空配置按 `DEFAULT` 重建 ⇒ 这一位跟着
    //  没了 ⇒ 下次进这一页照样弹（用户要的「重置配置就要重新确认」就是这么来的）。
    //  `configReadOnly` 时不弹 —— 那时写盘会被拒，确认了也记不下（与首页那次同一口径）。
    LaunchedEffect(Unit) {
        if (configWritable && !configState.config.value.commandDisclaimerAccepted) {
            XLog.w("自定义命令：还没确认过风险提示，弹窗（不确认就退出这一页）")
            ui.disclaimerPending = true
        }
    }
    CommandTabSync(pagerState)

    // —— 三页：最左的「命令列表」+ 单条 / 多条两个表单页 ——
    // 分页器承载内容，顶栏那条带子驱动它；`draft.kind` 始终跟停下来的那一页走，
    // 保存 / 载入 / 工具条显隐都读它。
    Box(
        Modifier
            .fillMaxSize()
            .background(COUITheme.colorScheme.backgroundWithCard),
    ) {
        HorizontalPager(
            state = pagerState,
            //  命令列表编辑态锁住切页：顶部类型带已隐藏，滑动只剩误触。
            userScrollEnabled = !(CommandListEditState.editing && pagerState.currentPage == COMMAND_LIST_PAGE),
            modifier =
                Modifier
                    .fillMaxSize()
                    // 横向越界回弹：与「按键绑定」页那三个手势页同一套弹簧
                    .overScrollHorizontal(),
        ) { page ->
            val scroll = CommandPageScroll(pageScrolls[page], scrollBehavior, tabBlockDp)
            val kind = commandKindAtPage(page)
            if (kind == null) {
                CommandListPage(scroll = scroll, ui = ui, tick = tick, onOpen = openSaved)
            } else {
                // 这一页是哪一类 —— 页内所有 `kind` 判断都指它，不是 `draft.kind`
                CommandPage(kind = kind, scroll = scroll, ui = ui, tick = tick)
            }
        }

        //  `onLoaded` 与卡片那条 `openSaved` 是**同一支**：确认换命令之后，切页那一半也走这条路
        //  （滚回顶部再滑进去）。给在这里而不是让窗自己拼 —— 窗拿不到 `pagerState` / `scope`。
        CommandDialogs(ui, onLoaded = openSaved)

        //  详情浮层摆在**最上面**：它自己带遮罩，要盖住底下的 FAB 与列表
        CommandDetailOverlay(ui)
    }
}

/**
 * 「保存」按下去的去向 —— 不满足条件时把**为什么不能存**交给页内提示，与行级说法同一条。
 *
 *  保存那一档还有一只岔口：命令**存得下、但按下去不会有任何效果**时（见 [shellSaveNeedsConfirm]）
 *  先把那一问挂到页面上（`ui.confirmShellSave`），由 `ShellSaveConfirmDialog` 画出来；
 *  这里是**只置位、不落盘** —— 用户点「仍然保存」之后才由那个窗调 [addCommand]。
 */
internal fun SettingsPage.onFabTap(ui: CommandUiState) {
    val blocked = saveBlockedReason()
    when {
        blocked != null -> Unit
        shellSaveNeedsConfirm() -> ui.confirmShellSave = true
        else -> addCommand()
    }
}

/**
 * 分页器停下时把 `draft.kind` 拨到那一页，顺带处理「换 tab」的那几件事。
 *
 * ## 换页第一件事是**摘焦点**
 *
 *  真机反馈：「三个输入框任意一个有值（= 键盘正开着）时切不了 tab，点也回弹、滑也回弹」。
 *
 *  原因不在分页器，在**焦点**：输入框每次重新布局（键盘收放、窗口 resize 都算）都会为光标发一次
 *  `bringIntoView`，而 `Pager` 本身也是滚动容器 —— 它会把「焦点所在那一页」重新滚回视野，
 *  于是刚滑过去的那一页被拽回来。键盘露着时才有这一下（空表单没人聚焦、没有键盘），
 *  正好对上「有值才复现」。
 *
 *  所以这一层**先** `clearFocus()`、**再**收键盘：失焦之后输入框不再发 `bringIntoView`，
 *  收键盘引起的那次重新布局就没人抢滚动条了。
 */
@Composable
private fun SettingsPage.CommandTabSync(pagerState: PagerState) {
    val focusManager = LocalFocusManager.current
    LaunchedEffect(pagerState, focusManager) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            //  摘焦点放在最前面：后面两条路（列表页 / 表单页）都会收键盘，那一下就是
            //  「输入框重新布局 → bringIntoView → 分页器回弹」的触发点（见上面那段）。
            focusManager.clearFocus()
            //  「命令列表」那一页不是表单：**草稿一点不动**（`kind` 属于表单那两页），
            //  软键盘要收：这一页没有输入框。
            val kind = commandKindAtPage(page)
            if (kind == null) {
                hideCommandIme()
                return@collect
            }
            // 另外两页是单条 / 多条（分叉是独立页，见 `Screen.BRANCHES`）
            //  名称与编辑态**一个都不清**：它们现在各自属于一页（见 `CommandForm`）——
            //  原先只有一份时，切 tab 必须把载入进来的名字与编辑标记一起摘掉（否则新 tab 拿旧名字
            //  判重必撞），代价就是「翻一下就变成新增态、手输的名字也没了」。
            commandDraft.draft.kind = kind
            // 换 tab 收掉软键盘：单条那栏的命令输入框可能正开着键盘，翻到另一栏会盖住表单。
            hideCommandIme()
        }
    }
}

/** 换页时收键盘 —— 两处调用点（表单页之间、进出命令列表页）用的是同一条判据。 */
private fun SettingsPage.hideCommandIme() {
    val host = activity
    if (host != null && isImeVisible(host)) {
        XLog.w("自定义命令：换 tab ⇒ 收键盘")
        hideIme(host)
    }
}

/**
 * 「命令名称」小标题**行尾**的字数统计 —— 上限与那个输入框同一档（[MAX_NAME_LENGTH]）。
 *
 *  单独一个 composable 只为把 `form.name` 的读取关在这一层：直接写在 `CommandPage` 里，
 *  每敲一个字符都会把整页（两个表单页 + 列表网格）打脏一次 —— 与 [CommandNameField] 同一条理由。
 *
 *  右内缩**不用这里给**：`SectionTitle` 自己按 `SECTION_TITLE_TRAILING_END`（22dp）摆行尾那一格 ——
 *  与那颗「更多」的字形落在同一条线上。这一格只管把数字画出来。
 */
@Composable
internal fun SettingsPage.CommandNameCounter(form: CommandForm) {
    //  上限与「填一个值」那类弹窗同一份（见 `MAX_NAME_LENGTH`），不在这里另写一个数
    //  **按码点数**（[codePointLength]）：输入框按 `codePointCount` 截，用 `String.length` 数
    //  emoji 会一个算两格 —— 读数到 24/24 了、字却还能再打一个。
    TitleCounter(codePointLength(form.name), MAX_NAME_LENGTH)
}

/**
 * 「名称」那一张卡片输入（连同重名提示）。
 *
 *  单独抽成一个 composable 是为了**把 `form.name` 的读取关在这一层里**：composable 的实参是在
 *  调用点求值的，而它原来直接写在 `CommandScreen` 的函数体里 —— 于是每敲一个字符就把整页打脏一次
 *  （pager 的两个类型页、整片「已保存的命令」网格、以及网格里每个格子都跟着重组）。
 *  关进来之后，打字只打脏这一个输入框。
 *
 *  重名判定（[commandNameDuplicated] 要扫一遍命令库）也跟着落在这里：它本来就只在打字时才有意义，
 *  且结果只喂给这一个输入框的 `errorMessage`。
 */
@Composable
internal fun SettingsPage.CommandNameField(
    form: CommandForm,
    enabled: Boolean = true,
) {
    InputCardView(
        spec = InputSpec(PageIcons.LabelImportant, I18n.get("command_name_hint"), MAX_NAME_LENGTH),
        value = form.name,
        //  换行由输入框那一层折掉（`AppInputField` 的 `foldLineBreaks`）—— 这里不再清第二道。
        //  trim 在保存（[addCommand]）与解析（`CommandLibrary.commandOf`）时做：带 trim 的版本
        //  会让空格打不进去。
        onValueChange = { form.name = it },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(horizontal = PAGE_MARGIN),
        // 同名冲突提示交给组件画（只在打字时才有意义，结果只喂这一个输入框）。
        //  措辞与「保存按钮灰着时那句话」共用 `commandNameProblem` —— 同一件事只说一处。
        errorMessage = commandNameProblem().orEmpty(),
    )
}
