package com.lookie.opluskey.ui.screen.command

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import com.lookie.opluskey.command.action.shell.RootGrant
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandKind
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.LocalPageBottomInset
import com.lookie.opluskey.ui.chrome.PageCornerFab
import com.lookie.opluskey.ui.chrome.PageFabButton
import com.lookie.opluskey.ui.chrome.PageFabIcon
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.input.InputCardView
import com.lookie.opluskey.ui.input.InputSpec
import com.lookie.opluskey.ui.kit.MenuEntry
import com.lookie.opluskey.ui.kit.PageMenu
import com.lookie.opluskey.ui.kit.SectionTitle
import com.lookie.opluskey.ui.kit.SectionTitleClick
import com.lookie.opluskey.ui.kit.SectionTitleTrailingMore
import com.lookie.opluskey.ui.kit.TitleCounter
import com.lookie.opluskey.ui.kit.TitleSmallText
import com.lookie.opluskey.ui.kit.titleWithCount
import com.lookie.opluskey.ui.model.icon.PageIcons
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import com.lookie.opluskey.ui.model.page.PAGE_BOTTOM_PADDING
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.text.COMMAND_FORMAT_LINES
import com.lookie.opluskey.ui.model.text.commandKindLabel
import com.lookie.opluskey.ui.model.text.isTypingCommandPrefix
import com.lookie.opluskey.ui.model.theme.COLOR_TRANSITION_SPEC
import com.lookie.opluskey.ui.row.SliderRow
import com.lookie.opluskey.ui.row.SliderSpec
import com.lookie.opluskey.ui.screen.EditToggleFab
import com.lookie.opluskey.ui.screen.pageWritable
import com.lookie.opluskey.ui.screen.rememberPageBottomBarHeight
import com.lookie.opluskey.ui.state.command.CommandListEditState
import com.lookie.opluskey.ui.state.command.CommandUiState
import com.lookie.opluskey.ui.state.page.CommandForm
import com.lookie.opluskey.ui.state.page.singleLine
import com.lookie.opluskey.ui.style.AnimatedColumn
import com.lookie.opluskey.ui.style.VisibleAreaCentered
import com.lookie.opluskey.ui.style.rowStartIcon
import com.lookie.opluskey.ui.style.visibleAreaHeight
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.LocalCardListPosition
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.rememberPreciseClickState
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

// 「自定义命令」页的一页（单条 / 多条各一份）—— 从 `CommandScreen.kt` 拆出来。
//
//  这一块原来整个嵌在 `HorizontalPager` 的 content lambda 里（连同 pager 外面那五个确认窗），
//  一个函数 626 行。按「这一段是谁的内容」切开之后：
//   · 本文件     —— 一页的滚动骨架 + 表单各段（名称 / 单条输入 / 间隔 / 格式 / 步骤 / 已保存）；
//   · `SavedCommands.kt` —— 「已保存的命令」那片网格与里面的单张卡；
//   · `CommandDialogs.kt` —— 页外那五个确认窗。

/**
 * 「自定义命令」页的**表单页** —— 单条与多条各走一次。
 *
 * @param kind 这一页是哪一类。页内所有 `kind` 判断都指它，**不是** `draft.kind`
 *   （后者跟着停下来的那一页走，过渡期两者可能不同）。
 * @param scroll 本页的滚动骨架（见 [CommandPageScroll]）。
 */
@Composable
internal fun SettingsPage.CommandPage(
    kind: CommandKind,
    scroll: CommandPageScroll,
    ui: CommandUiState,
    tick: () -> Unit,
) {
    //  这一页绑的是**它自己**那份表单（`formOf(kind)`），不是 `draft.*` 那条按 `draft.kind` 走的捷径：
    //  `draft.kind` 是 pager 停在哪一页的镜像，翻页过渡期镜像已经指向新页、旧页还在画 ——
    //  按镜像绑的话，过渡期敲进旧页输入框的字会写进**另一份**表单（新页那一条命令里凭空多出几个字）。
    val form = commandDraft.draft.formOf(kind)
    //  这一页那三层浮层的开合位（见 [CommandPageOverlays]）：全屏编辑 / 详情菜单 / 步骤菜单。
    val overlays = remember { CommandPageOverlays() }
    //  两颗「更多」的锚点：浮层弹在**按下的那一点**（与条件执行页的场景块同一套）。
    val listAnchor = rememberPreciseClickState()
    val detailAnchor = rememberPreciseClickState()
    //  开 / 关「命令详情」编辑弹窗时都要用它摘焦点（见下面 `openFullscreen` 与 [CommandOverlayLayer]）
    val focusManager = LocalFocusManager.current
    //  开这个弹窗时**先摘掉页面的焦点**（两条入口都走它）。
    //
    //  页面那个「命令详情」若还握着焦点，库在关窗时会无条件收键盘，那一次重新布局会让输入框
    //  为光标发一次 `bringIntoView` —— 而这一页本身在 `Pager` 里，分页器会把「焦点所在那一页」
    //  重新滚回视野，整行字于是**横向滑一下**（真机口径「关掉弹窗后那行字从左往右动了一下」）。
    //  开窗之前就摘掉，等到关窗时它早就不是焦点，那一下没人发。
    //  与 `CommandScreen` 里「换 tab 先 clearFocus」是同一条账。
    val openFullscreen = {
        focusManager.clearFocus()
        overlays.fullscreen = true
    }

    Box(Modifier.fillMaxSize()) {
        PageScrollColumn(scrollBehavior = scroll.behavior, state = scroll.state) {
            // 顶栏叠在内容上，顶部这块要自己让出来；再把类型选择器固定带（`tabBlockDp`）一起让出。
            //  首行小标题自带上间距，不再额外补档。
            Spacer(
                Modifier.height(
                    currentHeaderHeight(scroll.behavior) + scroll.tabBlockDp,
                ),
            )

            // 表单的每一栏都带一条小标题（「命令名称」「命令详情」）：输入框里的字是**占位文案**
            //  （「请输入名称」），滚到这一屏时那行字可能已经被填满，光看框分不清哪个是名字、
            //  哪个是命令本体。原先这一条写的是「修改命令 / 新增命令」—— 那说的是**这一页在干什么**，
            //  而顶栏已经写着「自定义命令」、工具栏那颗键写着「保存 / 修改」，这里该说的是**这一栏是什么**。
            SectionTitle(
                text = I18n.get("command_name_title"),
                //  行尾是**字数统计**：输入框本身不画计数（`InputSpec.maxLength` 只截断），
                //  上限写在这一行才读得到 —— 与弹窗标题行那一格同一套画法（`TitleCounter`）。
                trailing = { CommandNameCounter(form) },
            )

            // 输入项用 COUI 的「卡片输入」形态（[IconInputView]）：一个输入项一张卡、无边框，
            // 行首图标会把标题与输入框一起挤开 —— 库的 `InputView` 做不到，所以自己拼。
            // 抽成独立的 composable 是为了把 `form.name` 的读取关在里面（见它的注释）。
            CommandNameField(form, enabled = true)

            // 单条命令的那几栏 —— 与「名称」同一套卡片输入；多条命令走下面那张「步骤」卡。
            if (kind == CommandKind.SINGLE) {
                CommandDetailTitle(
                    length = form.single.length,
                    anchor = detailAnchor,
                    onFullscreen = openFullscreen,
                    onMenu = { overlays.detailMenu = true },
                )
                SingleCommandField(ui, scroll, form, enabled = true)
                //  「可用变量」紧跟在正文后面：这一档说的是「正文里能写什么值」（系统场景那几档状态），
                //  与下面「支持的命令格式」是一对 —— 那边讲「以什么开头」，这边讲「中间能插什么」。
                //  页面上只有一行入口、点开是一层菜单（见 `CommandVarsCard`）：十一行常驻会把
                //  正文到「命令设置」之间撑得很长。
                CommandVarsCard(form, ui, enabled = true)
                //  「图标」只在正文是 `fluid:` 时出现（那一档决定胶囊左边画什么）：
                //  点开是网格选择器，选中即渲染成 png 落盘，命令里只记图标 id。
                CommandFluidIconCard(form, enabled = true)
                //  「命令设置」对单条只说一件事：这条命令**以什么身份**跑 —— 以 root、还是经
                //  Shizuku（见 `ExecSwitchCard`）。它是**每条命令自己的**开关（存在命令上、随命令
                //  一起落盘），并且**只在正文是 `shell:` 时出现** —— 那一行的小标题与卡片一起进退，
                //  所以这里不再单独留一条。
                ExecSwitchCard(form, enabled = true)
            }

            // `keyevent:` 注入同毫秒生效，而「最近任务 / 通知中心 / 控制中心」要跨四个进程、`shell:` 更
            // 是另起进程 —— 不等待的话连续几步会乱。只有多条命令有这个值，所以只在这一栏显示。
            //  它自己那条行标题（「命令执行间隔」）说的是**这一行是什么**，小标题说的是**这一组是什么**
            //  —— 以后这一组还会长（比如「失败后停止」），先按「命令设置」归拢。
            if (kind == CommandKind.SERIAL) {
                CommandSettingsSection(tick = tick)
            }

            // 「支持的命令格式」卡 —— 说的是「命令输入框里能写什么」，多条命令没有那个
            // 输入框，所以只在单条那一栏出现。
            if (kind == CommandKind.SINGLE) {
                SectionTitle(
                    //  条数拼进小标题（`支持的命令格式 (7)`）—— 与「常用命令」那一段同一写法
                    text = titleWithCount(I18n.get("command_formats_title"), COMMAND_FORMAT_LINES.size),
                    //  行尾说的是那张卡的用法：点一行就把它的前缀填进输入框
                    trailing = { TitleSmallText(I18n.get("command_format_fill_hint")) },
                )
                CommandFormatsCard(tick, ui)
            }

            // 多条命令的步骤单独一张卡：它是一串行，塞进上面那张卡会多嵌两层内边距。
            if (kind == CommandKind.SERIAL) {
                CommandStepListSection(
                    anchor = listAnchor,
                    onMenu = { overlays.listMenu = true },
                    addStepRequested = overlays.addStep,
                    onAddStepHandled = { overlays.addStep = false },
                )
            }

            //  「已保存的命令」不在这里了 —— 它是第三个页签（见 [CommandListPage]）：
            //  原先挂在两张表单的页尾、每页只列自己那一类，翻页才看得见另一半。
        }
        //  FAB 各归各的页：这一页的 FAB 就放在这一页的 Box 里，跟着页面一起滑走。
        //  切 tab 时不需要另发隐藏指令，也不会在别页看到它滑出。
        when (kind) {
            CommandKind.SINGLE -> SingleCommandFab(scope = this, tick = tick, ui = ui)
            CommandKind.SERIAL -> SerialCommandFab(scope = this, tick = tick, ui = ui)
        }
        CommandOverlayLayer(overlays, tick, detailAnchor, listAnchor)
    }
}

/**
 * 单条命令页自己的「保存」FAB —— 显隐只看单条表单自身：有内容才出现；不能存时点按说明原因。
 * 不读 `draft.kind` / 当前页，切 tab 时显隐不变，跟着页面一起滑走，不额外播收起动画。
 */
@Composable
private fun SettingsPage.SingleCommandFab(
    scope: BoxScope,
    tick: () -> Unit,
    ui: CommandUiState,
) {
    with(scope) {
        PageCornerFab(visible = commandFormHasContent(commandDraft.draft.singleForm)) {
            PageFabButton(
                onClick = {
                    tick()
                    onFabTap(ui)
                },
            ) {
                PageFabIcon(
                    PageIcons.Confirm,
                    contentDescription = I18n.get("dialog_confirm"),
                )
            }
        }
    }
}

/**
 * 多条命令页自己的「保存」FAB —— 与单条页一样归本页所有；显隐与压暗仍按自己的表单判，
 * 不看别的 tab 的状态。
 */
@Composable
private fun SettingsPage.SerialCommandFab(
    scope: BoxScope,
    tick: () -> Unit,
    ui: CommandUiState,
) {
    val form = commandDraft.draft.formOf(CommandKind.SERIAL)
    val dimmed = form.steps.size < Command.MIN_STEPS
    val shown = form.steps.size >= Command.MIN_STEPS || form.editingName != null
    with(scope) {
        PageCornerFab(visible = shown) {
            val containerColor by animateColorAsState(
                targetValue =
                    if (dimmed) {
                        COUITheme.colorScheme.surfaceContainerHighest
                    } else {
                        COUITheme.colorScheme.primary
                    },
                animationSpec = COLOR_TRANSITION_SPEC,
                label = "CommandFabContainer",
            )
            val iconTint by animateColorAsState(
                targetValue =
                    if (dimmed) {
                        COUITheme.colorScheme.disabledNeutral
                    } else {
                        COUITheme.colorScheme.onPrimary
                    },
                animationSpec = COLOR_TRANSITION_SPEC,
                label = "CommandFabIcon",
            )
            PageFabButton(
                onClick = {
                    tick()
                    onFabTap(ui)
                },
                containerColor = containerColor,
            ) {
                PageFabIcon(
                    PageIcons.Confirm,
                    contentDescription = I18n.get("dialog_confirm"),
                    tint = iconTint,
                )
            }
        }
    }
}

/**
 * 「命令详情」那条小标题（单条命令页）—— 标题自己可点（开全屏编辑），行尾一颗「更多」。
 *
 *  抽出来：这一块的条件与文案都在这里，页面那一支只剩「单条这一栏要不要画」。
 */
@Composable
private fun SettingsPage.CommandDetailTitle(
    /** 这一条命令现在写了多少字（上限 [MAX_SINGLE_LENGTH]）。 */
    length: Int,
    anchor: PreciseClickState,
    onFullscreen: () -> Unit,
    onMenu: () -> Unit,
) {
    SectionTitle(
        text = I18n.get("command_detail_title"),
        //  「点标题」这件事走 [SectionTitleClick] 那一套（与「已保存的命令」同一条）：
        //  标题自己可点，行尾那颗指示按这一档画成**全屏**（`Expand`）——
        //  它是在原地弹一层，不是跳页，所以不用跳页那颗右箭头。
        click = SectionTitleClick.Expand(onFullscreen),
        //  行尾那颗「更多」：与「命令列表」同一套（`MoreButton` + 一层菜单）。
        //  标题自己可点（开全屏编辑），菜单里再给一次同样的入口 + 测试命令 ——
        //  「测试」这一档只有菜单里放得下。
        //
        //  计数是「正文写了几个字 / 最多几个字」：与全屏编辑那条标题同一个 `TitleCounter`
        //  （`CommandFullscreen`）—— 输入框只截断、不画计数，上限得在这一行读到。
        trailing = {
            SectionTitleTrailingMore(
                anchor = anchor,
                onMenu = onMenu,
                length = length,
                max = MAX_SINGLE_LENGTH,
                enabled = true,
            )
        },
    )
}

/**
 * 「命令列表」那条小标题 + 步骤卡（多条命令页）—— 行尾那颗「更多」里有「添加命令」与「测试命令」。
 *
 *  与 [CommandDetailTitle] 同一个理由抽出来：`CommandPage` 只管「哪一栏画什么」。
 */
@Composable
private fun SettingsPage.CommandStepListSection(
    anchor: PreciseClickState,
    onMenu: () -> Unit,
    /** 菜单里点了「添加命令」—— 交给步骤卡那边开追加抽屉。 */
    addStepRequested: Boolean,
    onAddStepHandled: () -> Unit,
) {
    SectionTitle(
        text = I18n.get("command_list_title"),
        //  计数是「几步 / 最多几步」—— 上限是 `Command.MAX_STEPS`，加到最后一步时「添加命令」
        //  那行会自己置灰；计数摆在这里，不用点进去数一遍。
        trailing = {
            SectionTitleTrailingMore(
                anchor = anchor,
                onMenu = onMenu,
                length = commandDraft.draft.serialForm.steps.size,
                max = Command.MAX_STEPS,
            )
        },
    )
    //  **不要再套一层 `Card`**：`SerialSteps` 自己就是两张卡片（步骤卡 + 「添加命令」那张，
    //  各自自带卡片、分隔线与左右 `PAGE_MARGIN`）。外面再包一层就成了「卡里还有一张卡」——
    //  观感是两层卡片、行看着一颗颗独立（真机反馈「看起来有两层卡片」）。
    //  加 / 删步骤的过渡仍由 `SerialSteps` 每行的 expand / shrink 驱动，不在这里。
    SerialSteps(addRequest = addStepRequested, onAddRequestHandled = onAddStepHandled)
}

/**
 * 「命令列表」那一页 —— 整个命令库，按类型分成两段：单条命令在上、多条命令在下。
 *
 *  原先这一片是挂在**两张表单的页尾**、每页只列自己那一类：翻到哪一页就只看得见一半，
 *  要改另一类的那条得先翻页。现在它是独立的一页，两段各给一条小标题。
 *
 *  分段的第二个理由在**行高**上：单条卡是半个正方形、多条卡是正方形，一格混排时整行按
 *  高的那一档算（见 `CommandTile` 的 `minHeightRatio`），单条卡就会空出半张。
 *  分段之后每段里只有一种类型，格子高度正好。
 *
 *  与 [CommandPage] 共用同一套滚动骨架（顶栏折叠 + 越界回弹 + 页底留白）：换页时底部留白与
 *  折叠曲线要对得上，各写一份迟早走形。
 *
 * @param onOpen 点开一条（或它菜单里的「编辑」）—— 草稿由卡片那边灌好，这里只管跳回表单页
 *   （见 `CommandScreen` 的 `openSaved`）。
 */
@Composable
internal fun SettingsPage.CommandListPage(
    scroll: CommandPageScroll,
    ui: CommandUiState,
    tick: () -> Unit,
    onOpen: (Command) -> Unit,
) {
    val commands = configState.commands.value
    //  量一次视口高度：空态要**在可见区里居中**，而滚动容器的子项拿到的是无限高度约束
    //  （`fillMaxHeight()` 在那儿没有意义）—— 账走全项目那一支（[visibleAreaHeight]）。
    //  空态**仍然留在滚动内容里**：它得跟着内容一起拖、一起弹，挪出滚动容器就再也越界不动了。
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val emptyHeight =
            visibleAreaHeight(
                maxHeight = maxHeight,
                topInset = currentHeaderHeight(scroll.behavior) + scroll.tabBlockDp,
                bottomInset = PAGE_BOTTOM_PADDING + LocalPageBottomInset.current,
            )
        PageScrollColumn(scrollBehavior = scroll.behavior, state = scroll.state) {
            // 顶栏叠在内容上，顶部这块要自己让出来；再把类型选择器固定带一起让出。
            //  首个 `SectionTitle` 自带上间距，与表单页同一档。
            Spacer(
                Modifier.height(
                    currentHeaderHeight(scroll.behavior) + scroll.tabBlockDp,
                ),
            )
            if (commands.isEmpty()) {
                //  一条都没有：撑满可见区并正中（高度已减掉顶栏、分页带与页底留白，
                //  所以居中落在**看得见的那块**正中间，不多出一段能拖的空白）。
                //  「一条都没有」与「命令库读不出来」都走 COUI `EmptyState`，只差标题与字形
                //  （出事用告警那颗，不能混成同一句「没有保存的命令」）。
                VisibleAreaCentered(emptyHeight) {
                    SavedCommandEmptyState(
                        unreadable = configState.commandsReadOnly,
                        modifier = Modifier.fillMaxWidth().height(emptyHeight),
                    )
                }
            } else {
                //  两段各一条小标题；**空的那一段整段不画**（一条命令都没有的那类，留一条光标题
                //  + 空网格只是占地方）。
                CommandKind.FORM_TABS.forEach { kind ->
                    val group = commands.filter { it.kind == kind }
                    if (group.isEmpty()) return@forEach
                    //  条数走**行尾的 `n/50`**（`TitleCounter`）：这一页有上限，光写「有几条」
                    //  看不出还剩几格 —— 与「命令名称 / 命令详情」那两格同一个画法。
                    //  两段各自数各自那几条，空的那段整段不画，所以这里写出来的都是真数。
                    SectionTitle(
                        text = commandKindLabel(kind),
                        trailing = { TitleCounter(group.size, Command.MAX_COMMANDS) },
                    )
                    SavedCommandsSection(saved = group, ui = ui, tick = tick, onOpen = onOpen)
                }
            }
        }
        val canEdit = commands.isNotEmpty() && pageWritable()
        PageCornerFab(
            visible = !CommandListEditState.editing,
            bottomInset = rememberPageBottomBarHeight(),
        ) {
            EditToggleFab(
                enabled = canEdit,
                onClick = {
                    tick()
                    CommandListEditState.toggleEditing()
                },
            )
        }
    }
}

/**
 * 「命令列表」那条小标题行尾那颗「更多」弹出来的菜单。
 *
 *  旧版那个「编辑列表 / 排序态」入口已经删掉：换顺序改成在步骤行上**长按拖动**，
 *  这里只留「添加命令」与「测试命令」。
 *
 *  与「条件执行」页的场景菜单同一种形态：一层菜单 + 一段带标题的候选
 *  （`MenuEntry.Section` 负责标题与行距，样式来源只有那一处）。
 */
@Composable
internal fun SettingsPage.StepListMenu(
    open: Boolean,
    anchor: PreciseClickState,
    tick: () -> Unit,
    onClose: () -> Unit,
    onAddStep: () -> Unit,
) {
    PageMenu(
        show = open,
        entries =
            if (open) {
                listOf(
                    MenuEntry.Section(
                        title = I18n.get("command_list_title"),
                        rows =
                            listOf(
                                MenuEntry.Row(
                                    title = I18n.get("command_add"),
                                    icon = PageIcons.StepAdd,
                                    //  满员 ⇒ 点不动；`disabledHint` 是**这一行自己**的限制，
                                    //  不填就会掉到整页那句「系统侧还是旧版」上
                                    enabled = commandDraft.draft.steps.size < Command.MAX_STEPS,
                                    disabledHint = I18n.format("toast_command_step_full", Command.MAX_STEPS),
                                ) {
                                    onClose()
                                    tick()
                                    onAddStep()
                                },
                                MenuEntry.Row(
                                    title = I18n.get("command_test_button"),
                                    icon = PageIcons.TestCommand,
                                    enabled = commandTestable,
                                    disabledHint = commandTestHint,
                                ) {
                                    onClose()
                                    //  跑的是**眼前这份草稿**，不是库里那一条 —— 草稿没保存也测得了
                                    testCommand(draftCommand())
                                },
                            ),
                    ),
                )
            } else {
                emptyList()
            },
        preciseClick = anchor,
        onDismiss = onClose,
    )
}

/**
 * 「测试命令」那一行的可用判据 —— 两个菜单（「命令列表」与「命令详情」）共用这一处。
 *
 *  测试跑的是**眼前这份草稿**（`testCommand(draftCommand())`，见 `draftCommand`）：草稿没保存也能测，
 *  所以判据只剩「有没有东西可测」—— 单条要写了正文、多条要至少一步。
 */
private val SettingsPage.commandTestable: Boolean
    get() {
        val draft = commandDraft.draft
        return when (draft.kind) {
            CommandKind.SINGLE -> draft.single.isNotBlank()
            CommandKind.SERIAL -> draft.steps.isNotEmpty()
        }
    }

/** 灰着时那句「为什么」—— 与 [commandTestable] 同源，别让两处各写一份条件。 */
private val SettingsPage.commandTestHint: String
    get() =
        if (commandDraft.draft.kind == CommandKind.SERIAL) {
            I18n.get("command_need_step")
        } else {
            I18n.get("command_payload_incomplete")
        }

/**
 * 「命令详情」小标题行尾那颗「更多」弹出来的菜单 —— 全屏编辑 + 测试命令。
 *
 *  标题自己已经可点（开全屏编辑），菜单里这一档是给「手上正在这一行」的人一个统一入口；
 *  真正只有菜单里才有的那一档是**测试命令**。
 */
@Composable
internal fun SettingsPage.DetailMenu(
    open: Boolean,
    anchor: PreciseClickState,
    tick: () -> Unit,
    onClose: () -> Unit,
    onFullscreen: () -> Unit,
) {
    PageMenu(
        show = open,
        entries =
            if (open) {
                listOf(
                    MenuEntry.Section(
                        title = I18n.get("command_detail_title"),
                        rows =
                            listOf(
                                MenuEntry.Row(
                                    title = I18n.get("command_fullscreen_edit"),
                                    icon = PageIcons.CommandEdit,
                                ) {
                                    onClose()
                                    tick()
                                    onFullscreen()
                                },
                                MenuEntry.Row(
                                    title = I18n.get("command_test_button"),
                                    icon = PageIcons.TestCommand,
                                    enabled = commandTestable,
                                    disabledHint = commandTestHint,
                                ) {
                                    onClose()
                                    //  同样跑草稿：编辑到一半要试一下，不必先保存
                                    testCommand(draftCommand())
                                },
                            ),
                    ),
                )
            } else {
                emptyList()
            },
        preciseClick = anchor,
        onDismiss = onClose,
    )
}

/**
 * 「命令设置」那一栏 —— 并行执行开关与命令执行间隔滑杆。
 *
 *  并行开启时，间隔滑杆由卡片行的 `visible` 驱动平滑收起（原值保留，关闭后恢复显示）；
 *  **步骤不足两步时整块禁用**：门槛与保存同一处（`Command.MIN_STEPS`，见 `payloadBlockedReason`）。
 */
@Composable
private fun SettingsPage.CommandSettingsSection(tick: () -> Unit) {
    SectionTitle(I18n.get("command_settings_title"))
    val form = commandDraft.draft.serialForm
    val enoughSteps = form.steps.size >= Command.MIN_STEPS
    if (!enoughSteps) {
        CommandSettingsCard(tick, enabled = false)
    } else {
        CommandSettingsCard(tick, enabled = true)
    }
}

/**
 * 「命令设置」那张卡 —— 单条命令**自己**的两项设置：以 root 执行、以 Shizuku 执行。
 * （多条命令的步骤没有各自的开关，它的「命令设置」是间隔时长，见 [CommandSettingsSection]。）
 *
 * ## 两行说的是同一件事：这次命令**以什么身份**跑 —— 所以**互斥**
 *
 *  · root 那一行两档互不兜底：开 = 只走 `su`（拿不到 root 就是这次失败，**不**退回 `sh`），
 *    关 = 只走 `sh`。这台机器的宿主域没有 `/system/bin/sh` 的执行权，关掉之后多数命令会
 *    **起不来**（失败提示会报「要 root」），所以副标题把两种走法都写清楚，不替用户做判断。
 *  · Shizuku 那一行是**另一条通道**：借 Shizuku 的 adb 权限跑，不需要 root。
 *  · 两条通道就是「这一次以谁的身份起进程」，同时成立没有意义，所以**打开一个就把另一个关掉**。
 *    （执行侧仍先判 Shizuku —— 那只是为了兼容配置里已经两条都开了的旧命令，不是给人用的状态。）
 *
 * ## 「先有授权，才许打开」—— 但**不拿授权去改已经存好的勾**
 *
 *  两行都是「打开那一刻去拿授权，拿到才停在开上」：没授权时点一下就是**去申请**，
 *  拒绝 / 拿不到就退回关并弹那句失败提示（申请途中不锁这一行，见下）。
 *
 *  区别在**进页面时读不读**：
 *  · root 读一次（探 `su`，与真执行同一条判据）—— 机器上已经没了 root 的命令，勾还亮着
 *    会让人以为这一档是好的；
 *  · Shizuku **不读**。这一档的授权按 **uid** 记，宿主与模块是两个 uid，进页面时那次读要
 *    跨进程 bind 模块进程问一句；而它一旦回「没有」（没装 / 那一下没连上 / 授权被撤），
 *    界面上看到的就是**用户明明存着「开」、编辑时却变成「关」** —— 那不是在报错，是在替他
 *    改配置。授权状态属于**执行那一刻**：真没授权时按侧键会得到同一句失败提示（文案与这里
 *    申请失败时一字不差），比一个会自己翻面的勾更诚实。
 *
 *  申请途中**不锁住这一行**：授权框可能被直接关掉（Sui 那边关了框既不给回执、状态也不变），
 *  锁着等一个不会来的结果，看上去就是「一直挂起」。框还在时再点一下最多是再问一次。
 *
 * ## 为什么只在 `shell:` 时出现
 *
 *  这两行管的是**执行身份**，而只有「另起一个进程跑一段命令」那一档有身份可挑 ——
 *  `toast:` / `notify:` / `fluid:` / `keyevent:` 这些走的是模块自己的通道，从头到尾不经过
 *  shell，开了也不会有任何差别（判据见 [Action.usesRoot]）。
 *
 *  所以正文不是 `shell:` 时整张卡（含上面那条小标题）滑出去 —— 与「图标」那一档同一套
 *  动效（`AnimatedColumn`）：它夹在正文与「支持的命令格式」之间，硬切会把下面那一大块整体顶一下。
 *
 *  显隐**只看前缀、不看 `parse` 的结果**：与 `CommandFluidIconCard` 同一条口径 —— 正文写到
 *  一半（`shell:` 后面还没写字）时这张卡不该忽隐忽现。
 */
@Composable
private fun SettingsPage.ExecSwitchCard(
    form: CommandForm,
    enabled: Boolean,
) {
    val text = form.single.trim()
    val show = remember(text) { Action.parse(text).usesRoot }
    //  正在探 root（那一次 `su` 可能要等管理器弹框）：只在这一行上禁用，避免连点叠两次探测。
    var pendingRoot by remember { mutableStateOf(false) }
    //  编辑已有命令**回填表单之后，先看 root 现在还真的有**：配置里存着「以 root 执行」、
    //  机器上却已经没了 root 时，勾还亮着会让人以为这一档是好的（真按下去只会得到一句失败）。
    //  初值按「有」：进页面前那几帧不先灭一下再亮（探回来才纠正）。
    var rootGranted by remember { mutableStateOf(true) }
    //  key 只取「换了一条命令 / 这一页刚进来」：`form.root` 自己变化（用户点开关）由下面那条路
    //  当场探过并回填了，不必再探第二次 —— 两次 `su` 在没授权时要弹两次框。
    //
    //  **不看配置那一位**：`root = false` 的命令也要探一次 —— 用户要的是「进这一页就能看出这台
    //  机器上 root 还有没有」。Shizuku 那一行**不探**（原因见函数头）。
    LaunchedEffect(show, form.editingName) {
        if (!show) return@LaunchedEffect
        val main = Handler(Looper.getMainLooper())
        RootGrant.request { failure -> main.post { rootGranted = failure == null } }
    }
    //  小标题与卡片一起进退（`AnimatedColumn` 里面自带 `Column`，两行不会叠在一处）
    AnimatedColumn(visible = show) {
        SectionTitle(I18n.get("command_settings_title"))
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
            cornerRadius = CARD_CORNER,
        ) {
            CardListGroup {
                item {
                    SwitchPreference(
                        title = I18n.get("command_output_title"),
                        checked = form.showOutput,
                        onCheckedChange = { form.showOutput = it },
                        enabled = enabled,
                        startAction = rowStartIcon(PageIcons.CommandOutput),
                    )
                }
                item {
                    SwitchPreference(
                        title = I18n.get("command_root_title"),
                        //  存的是「要 root」，**显示**还要看这次探到的结果（见上面那段 `LaunchedEffect`）：
                        //  撤了 root 的命令不该还亮着一颗勾。
                        checked = form.root && rootGranted,
                        enabled = enabled && !pendingRoot,
                        onCheckedChange = { on ->
                            if (!on) {
                                form.root = false
                            } else {
                                //  先探一次 root：**拿到才置真**。没有 root 时不许停在「开」上
                                //  （否则这条命令此后每次执行都判「要 root」，而用户以为已经开了）。
                                form.root = false
                                pendingRoot = true
                                requestRootGrant { granted ->
                                    pendingRoot = false
                                    form.root = granted
                                    //  这一刻的探测结果就是上面的显示依据，顺手记下（免得下次进页面
                                    //  又拿旧值显示一次「没授权」）
                                    rootGranted = granted
                                    //  两条通道互斥：这一条开了，Shizuku 那条就得关
                                    if (granted) form.viaShizuku = false
                                }
                            }
                        },
                        startAction = rowStartIcon(PageIcons.CommandRoot),
                    )
                }
                item {
                    SwitchPreference(
                        title = I18n.get("command_shizuku_title"),
                        //  存的是什么就显示什么 —— **不拿一次授权读改这个勾**（原因见函数头：
                        //  授权按 uid 记，读一次要跨进程问，读回来「没有」时不该把用户存的档改显示成关）。
                        checked = form.viaShizuku,
                        //  **等授权框期间不禁用**：框可能被直接关掉（那就没有任何回执），
                        //  把这一行锁住等一个不会来的结果是「一直挂起」的全部观感。
                        enabled = enabled,
                        onCheckedChange = { on ->
                            if (!on) {
                                form.viaShizuku = false
                            } else {
                                //  打开这一档 = **当场去拿一次授权**，拿到才停在「开」上 ——
                                //  与上面「以 root 执行」那一行同一条读法（那里也是每次打开都探一次）。
                                //  已经授权过时这一次不弹框（`ShizukuHost.requestGrant` 先问一遍状态就回），
                                //  但**回执照旧给一句**「已获取 Shizuku 权限」：两行都是
                                //  「点一下会告诉你拿到了没有」，不因中间少一次弹框就少一句话。
                                requestShizukuGrant { granted ->
                                    form.viaShizuku = granted
                                    //  两条通道互斥：这一条开了，root 那条就得关
                                    if (granted) form.root = false
                                }
                            }
                        },
                        startAction = rowStartIcon(PageIcons.CommandShizuku),
                    )
                }
            }
        }
    }
}

/**
 * 单条命令的正文输入（「命令」那一栏）—— **单行**（多行那一档已按用户口径撤掉）。
 *
 *  输入框本体走 COUI 卡片输入框（见 `InputCardView`），一行就够：命令本身不该带换行 ——
 *  带换行的那串以前还得靠 `sh -c` 按行依次执行，语义反而更难说清；要串两步请用「多条命令」。
 *
 *  **换行在写进草稿那一刻就折掉**（`CommandForm.single` → `singleLine`）：粘贴一段多行脚本时，
 *  单行输入框拿到带换行的值会一个字都看不见（值还在）。折成 `; ` 串联既保住了「依次执行」，
 *  也保住这一栏能看见。
 *
 * ## 被「支持的命令格式」点了一下之后
 *
 *  那一栏在页面下方，它够不着本页的滚动状态，所以只能举一个计数
 *  （[CommandUiState.singleScrollRequest]）。这里按这个计数**只做一件事：滚回顶部**
 *  —— 输入框在那张格式卡上面，点完不滚回去等于「填了个看不见」。
 *
 *  滚也放在这一处（而不是格式卡那一侧）：卡片够不着本页的滚动状态，而滚与「让输入框可见」
 *  混在两处，就是在同一根滚动条上打架，看着像卡了一下。
 *
 *  **不抢焦点、不许键盘、不挪光标**（用户口径：点命令格式不再聚焦）：点一行格式是
 *  「挑一个前缀」，不是「要在这儿打字」；抢了焦点键盘就顶上来，把刚点的那张格式卡盖掉。
 *
 * @param scroll 本页的滚动状态
 */
@Composable
private fun SettingsPage.SingleCommandField(
    ui: CommandUiState,
    scroll: CommandPageScroll,
    form: CommandForm,
    enabled: Boolean,
) {
    val raw = form.single
    // 初值 0 = 「还没点过」，首次组合不该滚
    LaunchedEffect(ui.singleScrollRequest) {
        if (ui.singleScrollRequest == 0) return@LaunchedEffect
        scroll.state.animateScrollTo(0)
        //  **一次举手只兑现一次**：清回 0。这个组合会随翻页被销毁 / 重建，而计数是页面级的
        //  —— 不清的话「切走再切回来」会按旧计数再滚一次。
        ui.singleScrollRequest = 0
    }
    Column {
        InputCardView(
            spec =
                InputSpec(
                    PageIcons.CommandSingle,
                    I18n.get("command_cmd_hint"),
                    MAX_SINGLE_LENGTH,
                ),
            value = raw,
            onValueChange = { value ->
                //  值进来时已经折过换行（见下面的 `sanitize`），这里只管往上交。
                form.single = value
            },
            //  红字走输入框那一格（库的 `errorMessage`）：格式提示已并进「支持的命令格式」卡，
            //  输入框底下不再单独画提示，红字就回到库那套。
            errorMessage = singleFormatError(raw),
            enabled = enabled,
            // **不再挂 `focusRequester`**：这一栏没有「从别处被叫来打字」的场景了（见函数头）。
            // 也不挂 `caretToEndOnFirstFocus`：用户自己点进来时，光标该落在点的地方。
            modifier = Modifier.fillMaxWidth().padding(horizontal = PAGE_MARGIN),
            // **这一栏换 `singleLine`**：多行脚本粘进来是「依次执行」，要折成 `; `；
            //  `AppInputField` 默认那道折成空格，折成空格就成了一条语法错误的命令。
            sanitize = ::singleLine,
        )
    }
}

/**
 * 单条命令正文的「格式错误」红字判据 —— 空白不算错、只打了个前缀也不算错（见 [SingleCommandField]
 * 头注）。抽出来是为了让「输入框」与「脚注」两处对同一串正文说同一句话：脚注被拿到页面层
 * （`SingleCommandField` 之外）单独渲染，那里也得能算这份红字。
 */
private fun singleFormatError(raw: String): String =
    if (raw.isNotBlank() && !isTypingCommandPrefix(raw) && !Action.hasSupportedFormat(raw)) {
        I18n.get("command_format_required")
    } else {
        ""
    }

/** 单条命令能输入多少字（超出的部分在输入框里直接吃掉）—— 取 1024，够放下一条带好几个参数的长命令。 */
internal const val MAX_SINGLE_LENGTH = 1024

/** 多条命令的「命令设置」卡 —— 并行执行开关；关闭时显示命令执行间隔滑杆。 */
@Composable
private fun SettingsPage.CommandSettingsCard(
    tick: () -> Unit,
    enabled: Boolean,
) {
    val form = commandDraft.draft.serialForm
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
        cornerRadius = CARD_CORNER,
    ) {
        CardListGroup {
            item {
                SwitchPreference(
                    title = I18n.get("command_parallel_title"),
                    checked = form.parallel,
                    onCheckedChange = { form.parallel = it },
                    enabled = enabled,
                    startAction = rowStartIcon(PageIcons.CommandParallel),
                )
            }
            if (!form.parallel) {
                item {
                    SliderRow(
                        position = LocalCardListPosition.current,
                        spec =
                            SliderSpec(
                                title = I18n.get("command_delay_label"),
                                icon = PageIcons.DelayStep,
                                min = Command.MIN_STEP_DELAY_MS,
                                max = Command.MAX_STEP_DELAY_MS,
                                value = form.stepDelayMs,
                                default = Command.DEFAULT_STEP_DELAY_MS,
                                //  取值 10ms 一档（100~1500 之间 140 档）—— 手输与落盘按它；
                                //  **拖动落点吸到 50 的整数倍**：140 档铺在一根轨道上拖不准，粗拖 + 手输
                                //  才是这一行的用法（见 `SliderSpec.snapDrag`）。范围两端都是 50 的倍数，
                                //  于是拖动序列就是 100 / 150 / … / 1500
                                step = 10,
                                dragStep = 50,
                                enabled = enabled,
                            ),
                    ) { v ->
                        tick()
                        form.stepDelayMs = v
                        // 只改草稿、不落盘（随「保存」一起入库）—— 没有失败可言，恒 true。
                        true
                    }
                }
            }
        }
    }
}

/**
 * 一页的滚动骨架 —— 三样东西在整条链路上是**一起动**的，收成一个参数免得每次往下传三份：
 * 本页那份 [ScrollState]、大标题的折叠行为、以及顶栏那条固定带让出来的高度。
 */
internal class CommandPageScroll(
    /** 本页自己的那一份 —— 两页共用一份会让「切回来就滚不动」（见 `CommandScreen` 的注释）。 */
    val state: ScrollState,
    val behavior: ScrollBehavior,
    /** 顶栏那条类型选择器带的高度，内容顶上要让它出来。 */
    val tabBlockDp: Dp,
)

// 「自定义命令」表单页那**三层浮层**（全屏编辑 / 详情菜单 / 步骤菜单）—— 与页内正文分开一个文件：
// 它们都弹在页面那一层的 `Box` 里，不进滚动内容，改的理由也与表单各栏不同
// （它们跟着「怎么开、怎么关、开的时候摘不摘焦点」变，正文跟着字段变）。

/**
 * 三层浮层各自的开合位 —— **一页一份**（`remember` 在 [CommandPage] 里）。
 *
 *  收成一个小对象而不是三个 `remember { mutableStateOf(...) }`：三者一次只会开一个，
 *  `CommandPage` 里那些「点了就设哪一位」的回调也就只剩一件事，页面函数因此留给排版。
 *  与 `CommandUiState` 里那几个位不是一回事 —— 那几个跨页存活（命令卡菜单、确认窗），
 *  这三位跟着这一页的组合走（单条 / 多条各一份，互不影响）。
 */
internal class CommandPageOverlays {
    /** 「命令详情」那颗展开键 / 菜单项点开的全屏编辑弹窗（见 [CommandFullscreenDialog]）。 */
    var fullscreen by mutableStateOf(false)

    /** 「命令详情」小标题行尾那颗「更多」：菜单里是「全屏编辑 / 测试命令」。 */
    var detailMenu by mutableStateOf(false)

    /** 「命令列表」小标题行尾那颗「更多」弹出来的菜单。 */
    var listMenu by mutableStateOf(false)

    /**
     * 「添加命令」的跨页请求：菜单点下之后由步骤卡那一侧消费并复位。
     *
     *  用「一次性请求位」而不是直接在下标里开抽屉：菜单与步骤卡不在同一个组合里，
     *  而这个位住在页面级、切 tab 不会丢；不复位的话，切回来那一次重新组合会把抽屉又弹一遍。
     */
    var addStep by mutableStateOf(false)
}

/**
 * 把这三层摆进页面那一层 `Box` —— 那边只留「哪一栏画什么」，开关与回调在这里对齐。
 *
 * @param overlays 三层浮层的开合位（本页 `remember` 的那一份）
 * @param detailAnchor / @param listAnchor 两颗「更多」的锚点，浮层弹在按下的那一点
 */
@Composable
internal fun SettingsPage.CommandOverlayLayer(
    overlays: CommandPageOverlays,
    tick: () -> Unit,
    detailAnchor: PreciseClickState,
    listAnchor: PreciseClickState,
) {
    val focusManager = LocalFocusManager.current
    CommandFullscreenDialog(
        show = overlays.fullscreen,
        onDismiss = {
            //  再摘一次（主防线在开窗那一处，见 `CommandPage` 的 `openFullscreen`）：
            //  弹窗开着这段时间里输入框可能被重新聚焦（点空白 / 返回键的焦点回落），
            //  关窗时同样会发那一下 `bringIntoView`。
            focusManager.clearFocus()
            overlays.fullscreen = false
        },
    )
    DetailMenu(
        open = overlays.detailMenu,
        anchor = detailAnchor,
        tick = tick,
        onClose = { overlays.detailMenu = false },
        onFullscreen = {
            //  与页面那条入口同一条账：开之前先摘焦点，等关窗时它早就不是焦点
            focusManager.clearFocus()
            overlays.fullscreen = true
        },
    )
    StepListMenu(
        open = overlays.listMenu,
        anchor = listAnchor,
        tick = tick,
        onClose = { overlays.listMenu = false },
        onAddStep = { overlays.addStep = true },
    )
}
