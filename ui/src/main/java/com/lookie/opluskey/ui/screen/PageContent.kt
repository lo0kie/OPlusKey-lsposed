package com.lookie.opluskey.ui.screen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.lookie.opluskey.core.ProcClock
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.wire.ModuleWire
import com.lookie.opluskey.ui.PageDebugChannel
import com.lookie.opluskey.ui.RootShellKey
import com.lookie.opluskey.ui.RootTab
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.onDebugCommand
import com.lookie.opluskey.ui.feedback.LocalTick
import com.lookie.opluskey.ui.feedback.tickNow
import com.lookie.opluskey.ui.kit.dismissSwipeOnOutside
import com.lookie.opluskey.ui.model.icon.IconTint
import com.lookie.opluskey.ui.model.icon.PrewarmActionIcons
import com.lookie.opluskey.ui.model.theme.AppTheme
import com.lookie.opluskey.ui.model.theme.PAGE_TRANSITION
import com.lookie.opluskey.ui.model.theme.PagePalette
import com.lookie.opluskey.ui.model.theme.colorsOf
import com.lookie.opluskey.ui.screen.binding.bindingTargetsOf
import com.lookie.opluskey.ui.screen.command.COMMAND_LIST_PAGE
import com.lookie.opluskey.ui.screen.command.commandFormPage
import com.lookie.opluskey.ui.screen.command.draftCommand
import com.lookie.opluskey.ui.screen.command.sceneGesturePage
import com.lookie.opluskey.ui.screen.home.HomeLinkSelfCheck
import com.lookie.opluskey.ui.screen.update.UpdateDialog
import com.lookie.opluskey.ui.screen.update.UpdateSelfCheck
import com.lookie.opluskey.ui.state.host.InjectStatus
import com.lookie.opluskey.ui.state.page.CONFIG_IN_FLIGHT_GRACE_MS
import com.lookie.opluskey.ui.state.page.UiState
import com.lookie.opluskey.ui.style.LocalAppTheme
import com.lookie.opluskey.ui.style.LocalIconTint
import com.lookie.opluskey.ui.style.LocalMonetColors
import com.lookie.opluskey.ui.style.LocalReduceRowIcons
import com.lookie.opluskey.ui.style.MaterialBackdropProviderScope
import com.lookie.opluskey.ui.style.MaterialBlurProviderScope
import com.lookie.opluskey.ui.style.SyncToHost
import com.lookie.opluskey.ui.wire.registerLocalReceiver
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.nav.core.NavCornerClipMode
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.NavDisplayEffects
import io.github.suqi8.coui.kmp.nav.core.NavEntryBuilder
import io.github.suqi8.coui.kmp.overlay.OverlayLoadingDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUIPopupUtils.Companion.COUIPopupHost
import kotlinx.coroutines.delay

// 整页渲染 —— 主题、根 Scaffold、页面栈的壳，以及页面级的**副作用**。
//
// 从 `PageRoot.kt` 拆出来，按「谁管哪一段」分成三个文件：
//   · `PageContent.kt` 本文件 —— 主题 / Scaffold / 页面栈 / 页面级的副作用；
//   · `PageEntry.kt`   一页一份的东西（滚动行为、磨砂取样源）与「这一页画哪一块」；
//   · `PageTopBar.kt`  顶栏的标题 / 副标题 / 右上角动作 / 底下那条固定带。
//
// 拆的判据不是行数，是**生命周期**：副作用的挂/摘时机与内容的重组时机不是一回事，
// 混在一个函数里时「为什么这段只在进页时跑一次」要靠读注释才知道；现在靠函数边界就知道。

/**
 * 整页 —— 主题、根 Scaffold、以及那条按 `Screen` 分派的页面栈。
 *
 * 两个分页状态（[PagerState]）建在这一层而不是各页里：顶栏那条**固定带**与页内内容分处两棵树，
 * 只能共用同一份；而三页的手势绑定页共用一个 pager。详见 `ui/state/page/PageState.kt` 里那几条注释。
 */
@Composable
internal fun SettingsPage.PageContent() {
    val night = chrome.dark
    //  COUI 的浮层菜单（`OverlayListPopup`）内部走 `NavigationBackHandler`，
    // 而后者要求 composition 里有 `LocalNavigationEventDispatcherOwner` ——
    // 宿主那棵树上没有（我们只补了 Lifecycle / ViewModelStore / SavedState）。
    // 缺了会当场 `IllegalStateException: No NavigationEventDispatcher was provided`（真机崩溃实证）。
    // `parent = null` 是官方指定的「自建根 dispatcher」用法（见其 KDoc）。
    val navOwner = rememberNavigationEventDispatcherOwner(parent = null)

    //  系统配色：配置里存的是 id 字符串（共用层不认识色板清单），认不出就落回默认档。
    //  读的是 `configState.config`，所以选完色当场重组、整页配色跟着换 —— 不需要重进页面。
    val palette = PagePalette.ofId(configState.config.value.global.palette)
    //  深浅那一档（跟随系统 / 浅色 / 深色）也在这里读：它决定 `night` 与状态栏的明暗。
    val theme = AppTheme.ofCode(configState.config.value.global.theme)
    //  用不用 Monet 配色是**另一格**（外观卡里紧挨着「主题」那一行的开关）：开了整页换那套
    //  系统按壁纸生成的色板（见 `colorsOf`），与深浅正交。
    val monet = configState.config.value.global.monetColors

    // 页面大小只由「界面缩放」一档决定，**不再跟随系统的「显示大小」**：
    //  基准取宿主这一份 `LocalDensity`（宿主 Activity 的 resources，即本页 100% 时的样子），
    //  再乘 `pageScale / 100`。系统那一档（`Resources.getSystem().displayMetrics`）随 ROM /
    //  机型差得太多，而它又不可能只对模块这一页生效 —— 所以不参与这里的计算。
    //
    //  乘的是 `Density.density` ⇒ dp 与 sp 一起缩（字号也跟着变，这才是「缩放」而不是「只缩间距」）；
    //  字号那一半仍取宿主这份的 `fontScale`（系统的「字体大小」照旧跟随）。
    //  只包这一棵页面树：宿主自己的顶栏 / 状态栏不归我们管，也不该跟着变。
    val global = configState.config.value.global
    val hostDensity = LocalDensity.current
    val pageDensity =
        remember(hostDensity, global.pageScale) {
            val factor = global.pageScale / 100f
            // 100% 时原样返回：否则每重组一次都会换一个新 `Density` 实例，
            //  下面那层 `CompositionLocalProvider` 就得把整棵页面树重画一遍。
            if (factor == 1f) hostDensity else Density(hostDensity.density * factor, hostDensity.fontScale)
        }
    val iconTint = rememberIconTint(global.iconTintSeed, night)
    //  提示条那一层是 SubcomposeLayout 另起的子组合，读不到页面级的窗口 inset；在这里按页密度量好传下去。
    val statusBarTop = with(pageDensity) { WindowInsets.statusBars.getTop(this).toDp() }
    COUITheme(
        colors = colorsOf(night, palette, monet, LocalContext.current),
    ) {
        CompositionLocalProvider(
            LocalDensity provides pageDensity,
            //  主题与 Monet 配色继续下传给页面内容；弹层底色 / 模糊由 COUI 材质按当前深浅处理。
            LocalAppTheme provides theme,
            LocalMonetColors provides monet,
            LocalNavigationEventDispatcherOwner provides navOwner,
            //  能点的行默认振一下（见 `LocalTick`）：控件层拿不到页面实例，走这一条下来。
            //  `remember` 住同一个理由：每次重组换新实例会让读它的控件白白重组。
            LocalTick provides remember { { tickNow() } },
            //  图标配色（见上面那段）：关着时是恒 `null` 的一支
            LocalIconTint provides iconTint,
            //  「减少界面图标」：纯显示项，拨完整页当场重画
            LocalReduceRowIcons provides global.reduceIcons,
        ) {
            val snackbarBackdrop =
                rememberLayerBackdrop(backgroundColor = COUITheme.colorScheme.backgroundWithCard)
            Box(Modifier.fillMaxSize().dismissSwipeOnOutside(chrome.swipe)) {
                Scaffold(
                    containerColor = COUITheme.colorScheme.backgroundWithCard,
                    //  整页**边到边**，insets 一概不加：状态栏那一条由页面自己画
                    // （顶栏 107dp 含状态栏 inset，底色铺到 y=0），所以顶栏的模糊、
                    // 浮层的 dim 都自然作用到它 —— 之前那条盖着 hook 侧的
                    // 实心遮罩，模糊 / dim 都到不了，只能一个个单独处理（已删）。
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    //  提示条挂**浮层槽**、排在弹窗宿主**之后**：
                    //   · 内容之上、不随滚动 —— 挂进页内就得跟着列表滚，而各页都是滚动容器；
                    //   · 位置与叠放由页面提示队列统一管理，胶囊的模糊与跑马灯使用 COUI 实现。
                    //   · 排在 `COUIPopupHost` 之后，弹窗开着时的提示照样看得见。
                    popupHost = {
                        COUIPopupHost()
                        //  全屏 loading（导出日志跨进程收集 / 手动检查更新）—— 走 COUI 的 OverlayLoadingDialog，
                        //  接页面级浮窗账（系统返回先收这一层、关页一并收掉）。
                        //  材质 provider 只包这一处，不包根 Scaffold：后者会让 COUI 判定 popupHost 在
                        //  取样层内，把所有菜单的模糊一并关掉（见 Scaffold.hostInsideBackdrop）。
                        val loadingText =
                            when {
                                updateCheckLoading -> I18n.get("update_checking")
                                logExportLoading -> I18n.get("toast_log_collecting")
                                else -> null
                            }
                        val loading = loadingText != null
                        OverlayCloser(show = loading) {
                            logExportLoading = false
                            updateCheckLoading = false
                        }
                        MaterialBlurProviderScope(chrome.pageBackdrop) {
                            OverlayLoadingDialog(
                                show = loading,
                                text = loadingText,
                                onDismissRequest = {
                                    logExportLoading = false
                                    updateCheckLoading = false
                                },
                            )
                        }
                        //  提示条叠在顶栏上，取样层必须包含整页（含顶栏）；pageBackdrop 只录页内容。
                        MaterialBackdropProviderScope(snackbarBackdrop) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                PageSnackbars(statusBarTop)
                            }
                        }
                    },
                ) { padding ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(padding)
                            //  裁掉转场出画的部分：push/pop 时旧页滑出、新页滑入，
                            .clipToBounds(),
                    ) {
                        //  分页器一次建好、打成一个包往下传（见 [rememberPagePagers]）
                        val pagers = rememberPagePagers()
                        MaterialBlurProviderScope(chrome.pageBackdrop) {
                            PageEffects(navOwner, pagers)
                        }
                        Box(Modifier.fillMaxSize().layerBackdrop(snackbarBackdrop)) {
                            PageBackStack(pagers)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 页面级的**副作用**，进页时各挂一次、离开时各摘一次 —— 与「此刻画哪一页」无关。
 *
 *  这一组全放在同一个函数里，是因为它们的挂/摘时机是同一件事（进/出这个页面），
 *  而不是因为它们相关：混在内容树里写时，每次改「这一页画什么」都得重新确认
 *  「这几条 effect 是不是还在同一个组合位置上」。
 */
@Composable
private fun SettingsPage.PageEffects(
    navOwner: NavigationEventDispatcherOwner,
    pagers: PagePagers,
) {
    // 深浅变化同步给 hook 侧（只挂一次，不随子页重复挂）
    SyncToHost()
    // 换页（往深走 / 往浅走 / 清栈回首页）时**先收掉所有浮窗** ——
    // 浮窗渲染在根 Scaffold 的 `popupHost` 里、不跟着页面转场走
    // （见 [closeOverlays]），不收的话它会**钉在屏幕上**：页面滑走了它还在，
    // 要等那一页出栈才跟着消失。
    LaunchedEffect(screen) { closeOverlays("换页 → $screen") }
    //  模糊取样源跟着**栈顶页**走（理由见 [pageBackdrop]）：往回退（pop）时下面
    //  那一页不会重新组合，只有这个 effect 能把取样源摆回去。
    //
    //  但它**单独用不够**：新页的 entry 可能比它晚一帧才组合，那一刻 [backdropsByPage]
    //  里还没有那一页 ⇒ 取样源被摆成 null，紧接着打开的提示条 / 根级浮窗就没有模糊
    // （真机反馈「所有带菜单的页首次进入、开菜单都没糊」，日志里那一行是
    //  「浮层模糊跳过：页面取样层未就绪」）。所以各页组合时还各自兜一次底，
    //  见 [PageEntry] 里那个 `LaunchedEffect(s)`。
    LaunchedEffect(screen) {
        val top = screen
        val picked = chrome.backdropsByPage[top]
        if (picked != null) {
            chrome.pageBackdrop = picked
        } else {
            // 正常路径不会走到（那一页组合时自己会兜一次底，见 [PageEntry]）。
            // 真走到这里说明取样源还是空的 —— 接着开的浮层不会有模糊，留一行凭据。
            XLog.w("模糊取样源查不到：${top.name} 那一页还没登记取样状态")
        }
    }
    DebugChannelBridge()
    LinkCheckBridge()
    //  「执行时提示走流体云」要用动作自己的图标，而图只能在这边画 —— 配置一变就补画新的那几张
    //  （见 `ui/model/icon/ActionCardArt`）。**草稿也递进去**：`测试命令` 跑的是草稿，
    //  它可能带着还没保存的「以 Shizuku 执行」，图名里的身份得按草稿那份算，否则胶囊落到通用图。
    PrewarmActionIcons(draft = draftCommand())
    // 「自己刚写下去的那一份还在路上」的**到期**：回包一到就提前结束（见 `onInjectReady`），
    //  一直等不到就在宽限期满时摘掉这一位 —— 页面随即按真实结论判「未同步」。
    //  少了这条到期，乐观态会一直挂着，注入侧真出问题时页面上看不出来。
    LaunchedEffect(link.pendingConfigSince) {
        val since = link.pendingConfigSince
        if (since == 0L) return@LaunchedEffect
        delay(CONFIG_IN_FLIGHT_GRACE_MS)
        if (link.pendingConfigSince == since) link.clearConfigPending()
    }
    // —— 平台返回 → 页面栈 ——
    //
    //  预测返回：hook 侧的 `OnBackAnimationCallback` 拿到系统手势的进度后调
    // [navBackInput] 的方法；这里把那个 input 挂到 dispatcher 上才有人接
    // （coui-nav 的浮层与 [NavDisplay] 也都往同一个 dispatcher 挂 handler，
    // 「谁先消费」由它仲裁）。页面销毁自动摘掉。
    DisposableEffect(navOwner) {
        val dispatcher = navOwner.navigationEventDispatcher
        dispatcher.addInput(navBackInput)
        onDispose { dispatcher.removeInput(navBackInput) }
    }
    // —— 「这一退还要不要自己接」回报给 hook 侧 ——
    //
    //  进 / 出子页、浮层开合都会改这个答案（见 [needsBackInterception]），
    //  hook 侧据此在宿主上注册 / 注销返回回调：首页那一档**不注册**，系统才会
    //  给「关掉整个设置页」那一下做跟手动画。首帧也会跑一次（重同步，无害）。
    //  注意：浮层那个计数是在 `DisposableEffect` 里加减的、与这里差一帧，所以「刚开 /
    //  刚关浮层那一瞬」的注册时机晚一帧 —— 手速到不了那一帧，不必额外对账。
    val interceptBack = needsBackInterception()
    LaunchedEffect(interceptBack) {
        hooks.onBackInterceptionChanged?.invoke()
    }
    DebugGestureSwitch(pagers.gestures)
    PushResetsPagers(pagers)
    //  链路自检在页面级：它要把 `injectChecked` 置 true，而那一位正是一堆判据的门
    //  （「系统侧还是旧版」「页面还在检查」都等它）。挂在首页时一离开那一页就被取消 ——
    //  于是「留在首页才看得到提示」，与本意（一趟进程只说一次）相反。
    HomeLinkSelfCheck()
    //  检查更新也在这一层、也是「一趟进程一次」：与链路自检同一类事（打开页面时问一句外面），
    //  而且同样只在**有结论**时才出声（见 `UpdateState`）。
    UpdateSelfCheck()
    UpdateDialog()
}

/**
 * 调试通道的接收器 —— 只有 debug 源集有实现，release 是同名空壳（`register` 恒 null，
 * 这里就是死代码）。让 `am broadcast` 能直接驱动这个页面，省掉「dump 找坐标 → 模拟点击 →
 * 打字被输入法吃掉」那一套。
 */
@Composable
private fun SettingsPage.DebugChannelBridge() {
    DisposableEffect(Unit) {
        val receiver = PageDebugChannel.register(context) { onDebugCommand(it) }
        onDispose { receiver?.let { runCatching { context.unregisterReceiver(it) } } }
    }
}

/**
 * 两条「链路自检」的回音 —— 一个接收器兼收，省一份注册 / 注销的壳：
 *  · 宿主侧报活（[ModuleWire.ACTION_HOST_SERVICE_UP]）：模块加载好了。
 *    首页据此把「模块未生效」的提示收掉、解除整页禁用。**正式通道，release 也有**。
 *  · 注入侧回包（[ModuleWire.ACTION_INJECT_READY]）：注入侧那套装上没、配置到没到。
 *    发送方是 system_server（uid 1000），`NOT_EXPORTED` 照样可达。
 */
@Composable
private fun SettingsPage.LinkCheckBridge() {
    DisposableEffect(Unit) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    c: Context?,
                    intent: Intent?,
                ) {
                    // 先判空再分派：`when (intent?.action)` 那几个分支里 `intent` 仍是可空的，
                    // 到了处理函数还得再兜一次。
                    if (intent == null) return
                    when (intent.action) {
                        ModuleWire.ACTION_HOST_SERVICE_UP -> onHostServiceUp(intent)
                        ModuleWire.ACTION_INJECT_READY -> onInjectReady(intent)
                    }
                }
            }
        //  **注册失败要说出来**：这一条收的是「模块活没活」的两条回音，收不到就一直显示
        //  「模块未生效」、整页控件全灰 —— 而用户唯一的自救动作是重开这一页（不再是点某颗键）。
        //  以前返回值没人看，页面上只多一行日志，读起来像模块坏了。
        context.registerLocalReceiver(
            "链路自检（链路会一直显示未就绪）",
            receiver,
            ModuleWire.ACTION_HOST_SERVICE_UP,
            ModuleWire.ACTION_INJECT_READY,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
}

/** 宿主侧模块报活 —— 首页据此解除禁用（见 [LinkCheckBridge]）。 */
private fun SettingsPage.onHostServiceUp(intent: Intent) {
    XLog.w("宿主侧模块报活（收到广播）⇒ 首页解除禁用")
    link.hostServiceUp = true
    link.hostAliveToken++
    // 报活里带的两条诊断字段（链路自检用）
    //  缺省 false：报活里没带这一位（老宿主）时不该据此声称「已启用」，
    //  宁可显示未启用 —— 那一档只是首页一条诊断行，谎报会让人以为模块开着却没生效。
    link.hostEnabled = intent.getBooleanExtra(ModuleWire.EXTRA_HOST_ENABLED, false)
    //  缺省 **true**（与上面那一位相反）：这一位是本版新加的，老宿主的报活里没有它 ——
    //  缺省 false 会把「老宿主」凭空报成「配置读取失败」。宁可少报一条诊断，也不谎报故障。
    link.hostConfigReadable = intent.getBooleanExtra(ModuleWire.EXTRA_HOST_CONFIG_READABLE, true)
    link.hostLastActionAt = intent.getLongExtra(ModuleWire.EXTRA_HOST_LAST_ACTION_AT, 0L)
    link.hostProcStart = intent.getLongExtra(ModuleWire.EXTRA_HOST_PROC_START, 0L)
}

/** 注入侧自检回包 —— 链路自检那一段据此显示「接管点 / 配置送达 / 指纹」。 */
private fun SettingsPage.onInjectReady(intent: Intent) {
    val status =
        InjectStatus(
            hooks = intent.getIntExtra(ModuleWire.EXTRA_INJECT_HOOKS, 0),
            configOk = intent.getBooleanExtra(ModuleWire.EXTRA_INJECT_CONFIG_OK, false),
            configTag = intent.getStringExtra(ModuleWire.EXTRA_INJECT_CONFIG_TAG).orEmpty(),
            lastGestureAt = intent.getLongExtra(ModuleWire.EXTRA_INJECT_LAST_GESTURE_AT, 0L),
            buildId = intent.getStringExtra(ModuleWire.EXTRA_INJECT_BUILD_ID).orEmpty(),
            procStart = intent.getLongExtra(ModuleWire.EXTRA_INJECT_PROC_START, 0L),
        )
    XLog.w(
        "注入侧自检回包：接管点=${status.hooks} " +
            "配置已送达=${status.configOk} " +
            "指纹=${status.configTag.ifEmpty { "无" }}",
    )
    // 判据级：这一侧**跑的是不是盘上这份包**。判据就是「进程启动时刻 vs 包更新时间」——
    //  只在真的判成旧包时才写一行，正常机器上一条都不会有。
    if (link.installedAt > 0 && status.procStart > 0 && link.installedAt > status.procStart) {
        XLog.w(
            "注入侧跑的可能是旧包：进程起于 ${status.procStart}，" +
                "包更新于 ${link.installedAt} ⇒ 要整机重启",
        )
    }
    // 「它跑起来过」这件事只增不减 —— 用来把「从没用过」与「用过、这次没起来」分开。
    //  落盘只在值真的变时才发生（见 `noteInjectAlive`）；写盘本身挪到后台线程：
    //  这里是广播回调（宿主主线程），一次几十字节不值得占首帧。
    link.noteInjectAlive(ProcClock.bootWall()) { boot ->
        Thread { UiState.writeInjectAlive(boot) }.start()
        true
    }
    link.injectStatus = status
    // 回包带回来的正是我们刚写下去的那一份 ⇒ 「在途」到此结束（见 `HostLinkState.configPending`）
    if (status.configTag == link.pendingConfigTag) link.clearConfigPending()
    link.injectAliveToken++
}

/**
 * 「外观 → 随机图标配色」的那一支 —— 种子 `0` = 关（返回恒 `null` 的 lambda，控件照旧跟主题走）。
 *
 *  `remember` 住：每次重组换一个新 lambda，所有读 [LocalIconTint] 的图标都会白白重组一遍。
 */
@Composable
private fun rememberIconTint(
    seed: Int,
    night: Boolean,
): (ImageVector) -> Color? =
    remember(seed, night) {
        if (seed == 0) {
            { _: ImageVector -> null }
        } else {
            { icon: ImageVector -> IconTint.colorOf(seed, icon.name, night) }
        }
    }

/**
 * 调试通道要切手势 tab —— `pagerState` 活在组合里，只能这样接：
 * 看到请求就滚过去、然后清掉（见 [debugGesture]）。release 包里没人写那个位，恒为 null。
 */
@Composable
private fun SettingsPage.DebugGestureSwitch(pagerState: PagerState) {
    LaunchedEffect(debugGesture.value) {
        debugGesture.value?.let {
            //  档位 → 页号按**这一页当前的清单**换算（`bindingTargetsOf` 那一份，随开关三页或五页）：
            //  `it.ordinal` 只在三值枚举时代与页号一致，三击 / 四击加进来之后不再一致。
            val slots = bindingTargetsOf(Screen.BINDING).orEmpty().map { t -> t.gesture }
            pagerState.scrollToPage(slots.indexOf(it).coerceAtLeast(0))
            debugGesture.value = null
        }
    }
}

/**
 * push 时把**目标页**的分页状态拨回它该在的那一档。
 *
 *  两个分页状态是**页面级**的、不随页面出栈注销（见 [PageContent]）⇒「出栈的页整个销毁、
 *  重新进来是新的一份」这条栈语义得手动补上：退回首页再进「按键绑定」，手势 tab 会停在
 *  上次那一档（真机反馈过）。
 *  判据取**栈深变深** —— 那就是 push。**pop 不重置**：往回退时下面是原来那一页，状态本来
 *  就该原样留着（「打开应用」挑完退回「按键绑定」，还得停在**刚才那个手势**上）。
 */
@Composable
private fun SettingsPage.PushResetsPagers(pagers: PagePagers) {
    var previous by remember { mutableStateOf<Triple<Int, Screen, RootTab>?>(null) }
    LaunchedEffect(navStack.size, screen) {
        val now = Triple(navStack.size, screen, rootTabState)
        val old = previous
        previous = now
        //  压栈是深度变大; 底栏切根页是深度不变、栈顶换人; 从子页跳到另一个根页
        //  深度反而变小、但栈底换了 —— 三者都算「刚进这一页」。
        //  只有同一根页下的出栈(深度变小、栈底没变)才保留原分页位置。
        val entered =
            old == null ||
                now.third != old.third ||
                now.first > old.first ||
                (now.first == old.first && now.second != old.second)
        if (!entered) return@LaunchedEffect
        when (screen) {
            Screen.BINDING -> {
                pagers.gestures.scrollToPage(0)
            }

            // 组合键编辑页每次都从「短按」那一档开始 —— 上一组停在长按，换一组进来还停在长按，
            //  看着像「这一组没有短按的网格」
            Screen.COMBO_EDIT -> {
                pagers.combos.scrollToPage(0)
            }

            //  场景动作页每次按**点进来的那一档**落页（点「长按」那一行进来就停在长按）——
            //  页号由手势换算（组合键的场景块只有两档，见 `sceneGesturePage`）。
            Screen.SCENE_BINDING -> {
                pagers.scenes.scrollToPage(sceneGesturePage())
            }

            Screen.COMMANDS -> {
                val page =
                    if (commandDraft.consumeOpenListPage()) {
                        COMMAND_LIST_PAGE
                    } else {
                        commandFormPage(commandDraft.draft.kind)
                    }
                pagers.commands.scrollToPage(page)
            }

            else -> {
                // 其余页不归这个分页器管
            }
        }
    }
}

/**
 * 页面栈。栈底固定是 [RootShellKey]（四个一级页共用的根壳 + 持久底栏），
 * 二级页按 [Screen] 压在它上面；两类 key 各注册一次，库按 key 的**运行时类**取注册。
 */
@Composable
private fun SettingsPage.PageBackStack(pagers: PagePagers) {
    //  这份 DSL **必须稳住身份**：库那边的写法是 `remember(content) { entryProvider(content) }`
    //  （`NavDisplay.kt`），键就是这枚 lambda 的引用。每次重组换一个新 lambda，库就会把 entry 表
    //  整份重建 ⇒ **每一页的内容都被销毁重建**。真机上的代价：
    //   · 页内的 `remember` 全没了（正在播的动画被从中间掐掉、滑杆 / 滚动位置复位）；
    //   · 库的 `animateXxAsState` 那一族在新组合里从目标值起步 ⇒ 拨开关时滑块刚动一点就被重置成
    //     终值，看着就是「这颗开关没有动画」（「随机图标配色」那颗正是因为它的写盘会重组合本页）。
    //  键只需 `pagers`：它是页面级 `remember` 出来的，其余都是稳定值。
    val routes: NavEntryBuilder.() -> Unit =
        remember(pagers) {
            {
                entry<RootShellKey> {
                    RootShell(pagers)
                }
                entry<Screen> { s ->
                    PageEntry(s, pagers)
                }
            }
        }
    NavDisplay(
        backStack = navStack,
        //  系统返回那条链在本集成方式下是断的（见 [navStack] 的注释），这个回调
        // 只在 dispatcher 真收到事件时兜底 —— 语义与 [goBack] 一致。
        onBack = { goBack() },
        transition = PAGE_TRANSITION,
        //  圆角裁剪与转场屏蔽输入全开；压暗不传，沿用 COUI 默认的 0.5f。
        //  返回方向会跟随滑动边缘翻转，`Leading` 只按布局方向固定切左侧圆角，右缘返回时会切在屏外；
        //  用 `All` 让两侧都切：滑动页总有一侧在屏外，实际露出来的仍是正确那一侧的圆角。
        effects =
            NavDisplayEffects(
                enableCornerClip = true,
                cornerClipMode = NavCornerClipMode.All,
                //  转场中途两页都处于半动画状态：底栏现在挂在根页里, 根页被推走的途中仍露在左侧;
                //  不拦住输入的话, 点到露出那一截会切根页并把正在进行的 push / pop 转场截断。
                blockInputDuringTransition = true,
            ),
        modifier = Modifier.fillMaxSize(),
        content = routes,
    )
}
