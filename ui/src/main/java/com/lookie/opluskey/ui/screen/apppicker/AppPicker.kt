package com.lookie.opluskey.ui.screen.apppicker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.command.platform.AppEntry
import com.lookie.opluskey.command.platform.MiniWindowSupport
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.AppTarget
import com.lookie.opluskey.core.model.appKeyOf
import com.lookie.opluskey.ui.Screen
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageCornerFab
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.input.AppInputField
import com.lookie.opluskey.ui.input.AppInputOptions
import com.lookie.opluskey.ui.model.page.PAGE_MARGIN
import com.lookie.opluskey.ui.model.page.PAGE_TOP_PADDING
import com.lookie.opluskey.ui.rememberAppPickerUiState
import com.lookie.opluskey.ui.state.picker.AppPickerUiState
import com.lookie.opluskey.ui.state.picker.PickedDetail
import com.lookie.opluskey.ui.state.signal.BandHeight
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 「打开应用」页：应用列表的加载、选择与提交。
//
// 这一页原来是一个 538 行的函数（状态、四段 effect、列表、两处空态、FAB、两张确认窗全在里面）。
// 现在按「状态 / 加载 / 列表 / 外框 / 弹窗」分到五个文件（点行只选中 + 进下一级，FAB 才写）：
//   · 本文件        —— 搜索带、页面骨架、三段 effect；
//   · `AppPickerUiState.kt` —— 这一趟的加载与选择状态（含派生清单）；
//   · `AppPickerList.kt`    —— 下拉刷新 + 列表 + 单行 + 进场定位；
//   · `AppPickerChrome.kt`  —— 两处空态、那句「为什么一条都没有」，以及右下角那颗确认键；
//   · `AppPickerDialogs.kt` —— 两张拦人的确认窗。

/**
 * 问一次框架「这个包支不支持小窗」—— **只在点 FAB 那一刻用**。
 *
 * 注意：读 [MiniWindowSupport] 的注释再用：这个问法**自带一条系统 toast**（判 `false` 时框架弹
 * 「此应用尚未支持浮窗」），所以只能一问一答地用在「用户刚按下确认」的时刻，
 * **绝不能**拿去整表轮询（那会一排一串 toast），也不能挂在「点行」上
 * （那一趟只是往下一级走，用户可能还要挑界面）。
 *
 * `cls` 现解一次：`AppEntry.resolve` 就 1~3 次 binder，而这里一次只问一个包。
 */
internal fun SettingsPage.querySmallWindowSupport(
    pkg: String,
    userId: Int,
): Boolean? {
    val entry =
        if (userId == 0) {
            AppEntry.resolve(context.packageManager, pkg)
        } else {
            AppEntry.resolveAsUser(pkg, userId)
        }
    return MiniWindowSupport.isSupported(
        pkg,
        entry?.component?.className,
        //  分身那一份要问那个用户：框架按 (包, userId) 判，传 0 会拿到主用户的结论；
        //  活动入口也从同一用户解析，避免用户级组件状态不同时拿主用户那份。
        userId,
    )
}

/** Xposed 模块自带的模块设置入口 category —— 「选择应用」页认模块的判据。 */
internal const val XPOSED_MODULE_SETTINGS_CATEGORY = "de.robv.android.xposed.category.MODULE_SETTINGS"

/**
 * 新式 libxposed 模块在清单里挂的那个 provider 的**类名**。
 *
 *  这一类模块不声明 [XPOSED_MODULE_SETTINGS_CATEGORY]，只靠这个 provider 注册自己
 *  （真机上的 `com.wizpizz.reddidnt` 2.0.0 即此），所以旧判据查不到它们。
 *  名字与 `io.github.libxposed.service` 那个包的实现类一一对应，不随模块变。
 */
internal const val LIBXPOSED_PROVIDER = "io.github.libxposed.service.XposedProvider"

/**
 * 两条搜索带最多收多少个字符。
 *
 *  这是**筛选用的一行字**，不是内容：100 个字早就够把任何一个应用名 / 组件名写完，再多的部分
 *  只会在框里挤成一条看不懂的长串（而且过滤照样什么都匹配不上）。超出的部分由 [AppInputField]
 *  按码点直接吃掉 —— 与别的输入框同一条账，不靠调用点自己截。
 *
 *  两页共用这一档：那两条带子是同一个组件（见 [PickerSearchBand]），限一个不限另一个，
 *  表现上就是「同一副长相、一个能打一百多字一个不能」。
 */
internal const val PICKER_QUERY_MAX_LENGTH = 100

/**
 * 「选择应用」页那条搜索带（固定搜索框）—— 挂在顶栏的 `bottomContent` 里。
 *
 * 位置是折叠栏底边（顶栏自己排的），底色 / 模糊 / 下沿细线都由顶栏那层负责。搜索词是页面级
 * 状态 [SettingsPage.picker]；高度报给 [SettingsPage.bands]，列表顶上那个
 * 占位 Spacer 读它。
 */
@Composable
internal fun SettingsPage.AppSearchBand() {
    PickerSearchBand(
        query = picker.filter.value,
        onQueryChange = { next ->
            // 空表时**不接受空白开头的输入**：打一个空格等于没打（否则搜索框里先出现一个看不见的
            //  空格，后面打的字全带着它，看着像「搜了但没结果」）。
            //  一旦已经有内容就**照收**：应用名里可能真要空格（`We Chat` 那种），拦掉就打不进去。
            picker.filter.value = if (picker.filter.value.isEmpty()) next.trimStart() else next
        },
        label = I18n.get(Strings.APP_PICKER_SEARCH_APP),
        height = bands[Screen.APP_PICKER],
        //  空着搜索框时把「列出来几行」写上（那两个显示开关算过、搜索词不算 —— 空着时两者一样）
        count = appPickerUi.shown.size,
    )
}

/**
 * 「选择界面」页那条搜索带 —— 与「选择应用」页**同一份**（同一个位置、同一档边距），
 * 只是搜索词与上报的高度各归各的。
 */
@Composable
internal fun SettingsPage.ActivitySearchBand() {
    PickerSearchBand(
        query = picker.activityFilter.value,
        onQueryChange = { next ->
            picker.activityFilter.value =
                if (picker.activityFilter.value.isEmpty()) next.trimStart() else next
        },
        label = I18n.get(Strings.APP_PICKER_SEARCH_ACTIVITY),
        height = bands[Screen.ACTIVITY_PICKER],
        //  这一页的清单是页面里 `remember` 出来的（见 `ActivityPickerList`），顶栏这条带子读不到 ——
        //  由那一页把条数交到页面对象上（`AppPickerState.entryCount`，两节合计）
        count = picker.entryCount.value,
    )
}

/**
 * 两条搜索带共用的那一份 —— 位置、边距、高度上报只有这一处。
 *
 *  两页的搜索框长得必须一样（用户在这两页之间来回跳），所以参数只留「搜什么」「量到哪」
 *  与「现在有多少条」，尺寸、边距与字数上限（[PICKER_QUERY_MAX_LENGTH]）都写死在这里。
 *
 * @param count 把当前列出来的条数写进占位文案（`搜索应用 (42)`）。
 *   只在**搜索框空着**时才加：一旦有输入，占位本来就该说的是「你在搜什么」，再挂个数字
 *   反而让人以为那是搜出来的条数。`null` / 0 一律不加（清单还没读到时不摆一个 `(0)`）。
 */
@Composable
internal fun SettingsPage.PickerSearchBand(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    height: BandHeight,
    count: Int? = null,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { height.report(it.height) },
    ) {
        //  **走项目那层**（[AppInputField]）而不是直接用库的 `InputField`：换行折在那一层 ——
        //  搜索词是页面级的，粘一段带换行的字进来在框里同样一个字都看不见。
        //  `expanded` / `onExpandedChange` / `onSearch` 由那一层定死（不展开、搜索键不做事）：
        //  库那套展开态是「点搜索框撑开一页结果」用的，本页本身就是结果列表；而且
        //  `expanded = true` 会让 `label` 一直不显示，占位文案就没了。
        //  上下两档与别处同一套，且两档同值（都是 [PAGE_TOP_PADDING]）。
        AppInputField(
            query = query,
            onQueryChange = onQueryChange,
            modifier =
                Modifier
                    .fillMaxWidth()
                    // 左右与顶栏标题同一条线（都是 [PAGE_MARGIN]）—— 搜索框、下面那些卡片、上面
                    //  的大标题左对齐；顶栏那三个 padding 也是这一档（见 `PageHeader`）。
                    // 纵向只带下边一档（[PAGE_TOP_PADDING]）：带子贴着折叠栏下沿，
                    // 下边这一档就是带子与内容之间的间距，各页同一档。
                    .padding(
                        start = PAGE_MARGIN,
                        end = PAGE_MARGIN,
                        bottom = PAGE_TOP_PADDING,
                    ),
            label = labeledCount(label, count, query),
            // 搜索词只是一行筛选用字，不给人往框里塞一篇 —— 见 [PICKER_QUERY_MAX_LENGTH]
            options = AppInputOptions(maxLength = PICKER_QUERY_MAX_LENGTH),
        )
    }
}

/**
 * 占位文案带上条数：`搜索应用` → `搜索应用 (42)`。
 *
 *  三个条件全满足才加：给了数字、数字大于 0、**搜索框是空的**（有输入时那行占位读的是
 *  「你在搜什么」，挂个数字会被当成搜索结果条数）。句式收在 [Strings.COMMON_SEARCH_COUNT_FORMAT]：
 *  两个语言档同一写法，只有 `label` 那一截不同。
 */
private fun labeledCount(
    label: String,
    count: Int?,
    query: String,
): String =
    if (count != null && count > 0 && query.isEmpty()) {
        I18n.format(Strings.COMMON_SEARCH_COUNT_FORMAT, label, count)
    } else {
        label
    }

/**
 * 「打开应用」页 —— 列出本机可启动的应用。
 *
 * 用 `LazyColumn` 而不是 `verticalScroll + Card`：这一页可能有 200+ 行，`verticalScroll`
 * 会把所有行都组合一遍（200+ 次组合，每行还要排标签、单选圈与图标格子），首帧直接卡住。
 * 每行各自一张卡。
 *
 * **点**某一行进二级页（`Screen.ACTIVITY_PICKER`）挑这个应用里的具体界面 —— 这一页
 * 不再有「先点选、再按确认」的中间态：点一行就是往下一级走，选完在那一页就写下去。
 * 行尾恒是右箭头（画的是「点进去还有下一级」）；哪一行是**当前绑定**由内框 + 标题上色说。
 *
 * **例外是给「前台应用」条件挑的那一趟**（[AppPickerState.branchTarget]）：那一支只存应用身份
 * （主用户裸包名、分身带用户前缀），
 * 没有「里面哪个界面」这回事。所以那一趟**点一行就是选中它**（那一行亮起内框、标题转主题色），
 * 右下角那颗确认键才把选择交出去；顶栏那颗「以小窗口打开」也不出现（那一趟不读 `window:`）。
 *
 * 那一趟还**可以多选**：一条条件存的是 `包1||包2`，**任一在前台即通过**，所以点一行是**切换**、
 * 可以亮好几行（见 [AppPickerState.pickedApps]）。
 *
 * 给**场景块某一档**挑（`sceneAt`）不在此列：那一支就是一个普通动作，
 * 与网格里绑的那一份没有区别 —— 照常点行进二级页挑组件 / 快捷方式，也能开小窗。它仍是单选。
 */
@Composable
internal fun SettingsPage.AppPickerScreen(
    /** 点 FAB 确认：按这个**完整目标**写下去（不含界面时就是「打开应用」那一档）。 */
    onPick: (PickedDetail, Boolean) -> Unit,
    /** 点某一行：进二级页看这个应用能打开哪些界面。 */
    onOpenActivities: (String) -> Unit,
    scrollBehavior: ScrollBehavior,
) {
    val ui = rememberAppPickerUiState()
    //  **进页先回加载态**（用户口径：拿全才显示）：`ui` 是页面级的（`appPickerUi` 跨进页保留），
    //  `loaded` 里还留着上一次那份清单 —— 不清的话再进来会先看到旧列表，既不新、也不是「等回来才显示」。
    //  下拉刷新不经过这里（它只 `refreshTick++`），所以刷新时列表不会被抹掉。
    LaunchedEffect(Unit) {
        ui.loaded = null
        ui.failed = false
    }
    AppListLoader(ui)
    SelectionPrune(ui)

    val searchBandDp = bands[Screen.APP_PICKER].dp()
    Column(Modifier.fillMaxSize()) {
        // 列表区（含加载提示）—— 两种状态占同一块地方：加载时不留白、加载完不跳一下。
        //
        // 右下角那颗「确定选择」也挂在这个盒子里：盒子就是「页面顶 → 页面底」那一整块，
        // 它的 `BottomEnd` 正好是页面右下角，与「按键绑定」页那颗 FAB 同一个落点。
        Box(Modifier.fillMaxSize()) {
            AppPickerList(ui, onOpenActivities, scrollBehavior)

            // —— 除列表外的三种形态（一条都没查到 / 被搜索词筛没了 / 还在加载）——
            // 它们都挂在列表**外面**（同一层浮层），而不是当列表第一项：列表项一多，
            // 按下标滚到当前绑定应用的偏移就错一行。空态只在查完之后才有意义。
            //
            // 单独一层（[AppPickerPlaceholders]）：里面要读「当前顶栏高度」，而那条读会让
            // 读取者每帧重组 —— 留在这个函数体里就等于整页跟着滚动抖（二级页踩过，见
            // `ActivityEmptyState` 的注释）。
            AppPickerPlaceholders(ui, scrollBehavior, searchBandDp)

            // 这一页唯一的写入入口。**点行不写**（点行只是进下一级去挑界面；给「条件执行」
            // 挑的那一趟是「选中」），所以「就绑这个应用、不挑界面」这条路只能走它。
            //
            // 显隐跟**选中项**走（用户口径「有选中才显示，编辑 / 新增都一样」）：没有选中时
            // 它没有可确认的东西，摆在那儿只会让人按一下、再读一句「先从列表里选一个应用」。
            // 滑入滑出交给 [PageCornerFab] 自己那套 `AnimatedVisibility`。
            //  **给条件挑前台应用那一趟常驻**（`picker.forBranch`）：那一趟是多选，把勾全点掉之后
            //  `pending` 会变回 `null`（见 `pickRow` 里 `next.firstOrNull()`）—— 只按 `pending`
            //  判的话 FAB 会当场消失，用户就被困在「想清空重选，却连确认都按不了」里
            //  （真机口径）。这一趟按下它时若一条都没勾，会由 `AppConfirmFab` 说一句
            //  「至少选择一个应用」，不写任何东西。
            PageCornerFab(visible = ui.loaded != null && (ui.pending != null || picker.forBranch)) {
                AppConfirmFab(ui, onPick)
            }

            AppPickerDialogs(ui, onPick)
        }
    }
}

/**
 * 两句空态 + 加载态那一层 —— 只为一件事：把「当前顶栏高度」那条订阅关在这里。
 *
 *  [currentHeaderHeight] 读 `scrollBehavior.state.heightOffset`，它逐帧都变；在谁的作用域里读，
 *  谁就每帧重组。原先这句写在 [AppPickerScreen] 的组合体里，代价是本页每帧重组一遍 ——
 *  列表那棵树因为参数全稳被跳过了（所以只是略费），但空态文案（[emptyHint] 里那次
 *  `apps.any { … }` 遍历）会跟着每帧算一次。
 *
 *  包 `Box` 是因为两个空态都是 `BoxScope` 扩展（靠 `align` 定位），本函数却要 `SettingsPage`。
 */
@Composable
private fun SettingsPage.AppPickerPlaceholders(
    ui: AppPickerUiState,
    scrollBehavior: ScrollBehavior,
    searchBandDp: Dp,
) {
    Box(Modifier.fillMaxSize()) {
        val topInset = currentHeaderHeight(scrollBehavior) + searchBandDp
        //  空态不在这里 —— 它铺在**列表里**（见 `AppPickerList`），这样拖动时它跟着一起弹。
        //
        //  这里要盖住**两种**「没有列表可铺」的情形，少一种就是整页空白：
        //   · 还在查：转圈 + 「正在加载应用…」；
        //   · 查失败了（`loaded` 仍为 null）：列表那边只在 `loaded != null` 时铺，所以失败那一档
        //     若什么都不画，用户看到的就是一片空白 —— 连「没读出来」那句话都没有。
        //     失败态自己一句（与 `emptyHint` 里那一档同一句），不必退回上一页再猜。
        PickListLoadingState(
            visible = ui.loaded == null && !ui.failed,
            topInset = topInset,
            text = I18n.get(Strings.APP_PICKER_LOADING_APPS),
        )
        PickListFailedState(
            visible = ui.loaded == null && ui.failed,
            topInset = topInset,
        )
    }
}

/**
 * 取清单 —— 进页一次、下拉刷新一次。
 *
 * ## 为什么不再有「取法」这一档
 *
 *  上一版按「显示系统应用 / 显示失效应用」分两种取法（`includeAll`）：拨开关 = 换一种查询 +
 *  把清单打回加载态 + 换成那一档的缓存。这套账有三处会跨趟留下痕迹 —— 上一趟的取法
 *  （`ui.lastMode`）、缓存是哪一档查的（`cachedAppsIncludeAll`）、以及重查失败那一次没人看得见的
 *  日志 —— 任一处错位，用户看到的就是**开关按了没反应**。而「结束应用」那一趟更直接：
 *  `stopApp` 没进取法，它拿到的仍是「只有启动图标的那批」，于是要停那些没有图标的应用时
 *  清单里压根没有它们。
 *
 *  现在清单**一次取全**，两个开关纯过滤（见 [AppPickerUiState.shown]）。这一段只剩两件事：
 *  查一遍 → 覆盖（**不再先铺缓存**：拿全才显示，之前一律加载态 —— 见下面的注释）。
 *  查的那一遍分两档交回来：默认档（有启动图标的 + 模块 + 分身）与其余应用。
 *  **前一档要不要先上屏，取决于这一页用不用得上后一档**（见 `AppListLoader` 里的 `waitForAll`）。
 *
 *  代价原本在「全量取法要几百个 label + 逐包问入口」，现在入口那半已经换成一次问全机
 *  （见 `AppEntry.launchablePackages`），整段仍在 IO 上跑，主线程一行都没有。
 */
@Composable
private fun SettingsPage.AppListLoader(ui: AppPickerUiState) {
    LaunchedEffect(ui.refreshTick) {
        //  刷新也算「这一页重新铺一遍」：重取排序快照，当前选中的重新排到最前
        //  （页里点选期间不重排，见 `AppPickerUiState.refreshVisitOrder`）。
        ui.refreshVisitOrder()
        //  重查之前先把上一次的失败摘掉：加载态的判据要求 `!failed`（见 `AppPickerChrome`），
        //  不清的话重试时界面还挂着「查询失败」，连转圈都不出现 —— 看起来像按了没反应。
        ui.failed = false
        //  **拿全才显示，之前一律加载态**（用户口径）：这里不再先把缓存铺上去。
        //  先铺旧清单再换新的，会先闪一下上一次的内容，而那时的行与这一趟的过滤还可能对不上；
        //  缓存现在只当「这一趟查失败」时的兜底（见下面 `fresh == null` 那一支）。
        val cached = picker.cachedApps.value
        // 整段查询都在后台调度器上，一行都不许落在主线程：里面有 `getInstalledApplications`、
        // 三次 bulk 意图查询与每个包的 label 加载，全是阻塞式的。用 `IO` 而非 `Default`：这些活
        // 是 IO 型，而 `Default` 是按 CPU 核数限流的共享池，压满它会拖住别的 Default 任务
        // （转场、各页动画）。
        //  图标不在这一轮：它是按行按需取的（见 [AppIcon]）。
        XLog.w("选择应用页：取列表（缓存 ${cached?.size ?: 0} 条，只作失败兜底）")
        //  这一趟要不要**等全量再上屏**：勾着「显示系统应用 / 显示失效应用」（以及「结束应用」
        //  那一趟，它两位都为真）时，其余那几百个应用就是页面上要看的内容之一 ——
        //  先铺默认档会让列表先短后长地闪一下（用户口径：那两档开着时不要先显示已经拿到的那部分）。
        //  两档都关着时，默认档就是这一页要显示的全部，先上屏反而是收益。
        val waitForAll = picker.includesIconless || picker.includesUnopenable
        val fresh =
            withContext(Dispatchers.IO) {
                loadLaunchableApps(context) { tier ->
                    // **默认档先到就先上屏**（仅当用不到其余那批时）：回调里切回主线程再写状态，
                    //  顺序确定 —— 先上屏、再算其余，不会被后到的全量盖回加载态。
                    if (!waitForAll) withContext(Dispatchers.Main) { ui.loaded = tier }
                }
            }
        // 查失败（null）不覆盖缓存，也不把当前列表打回空态：那是「这次没查到」，
        //  不是「没有应用可挑」。缓存里那份仍然可用，留着比清空强；
        //  真要一份空清单，[loadLaunchableApps] 会正常返回 emptyList()。
        if (fresh == null) {
            XLog.w("选择应用：这次没查到（保留上一份清单 ${picker.cachedApps.value?.size ?: 0} 条）")
            ui.failed = true
        } else {
            //  图标缓存只在**清单真的变了**时才清（理由见 `APP_ICON_CACHE_SLOTS`：换图标包 / 换主题
            //  之后要重新取）。每次查询成功都清的话，一次下拉刷新会把滚过的几十个 `Drawable` 全丢掉，
            //  滚动回去又逐个问一遍 `PackageManager` —— 而清单没变时一个图标都不会变。
            if (fresh != picker.cachedApps.value) picker.iconCache.clear()
            picker.cachedApps.value = fresh
            ui.loaded = fresh
            ui.failed = false
        }
        // 刷新收尾（成功失败都收）：`isRefreshing` 置回 false ⇒ 指示器结束并播完成动画。
        //  放在这里而不是 onRefresh 里等一个回调：这一段查询就是「刷新」本身，它跑完就算完。
        ui.refreshing = false
    }
}

/**
 * 已选的应用被这一趟的显示开关藏起来时，把选中清空。
 *
 *  「藏起来」有两种来源：拨开了「显示失效应用」（选中的正好点不开）、关着「显示系统应用」
 *  （选中的是没有启动图标的那一批）；以及「显示系统应用」一翻，清单来源也变了 ——
 *  这些情况都是「行没了、可右下角那颗 FAB 还亮着」，按下去就把一个**已经看不见**的应用写进绑定。
 *  结束那一趟一律全列，两档都不生效。
 *
 *  注意：判据必须用 [AppTarget.sameApp]（只比用户 + 包名）：`pending` 可能是
 *  `包名/类名`（从二级页挑完退回来时就是），拿 [AppTarget.same] 去和「只有包名的应用行」比
 *  永远不相等 ⇒ 每次挑完界面回到本页，选中就被这里清掉：内框与标题上色全退、FAB 消失，
 *  再点一次应用还会因为「没有选中」而落到默认档位上（真机踩到：「每次都是主应用」）。
 *
 *  注意：判据里**不含搜索词**（[AppPickerState.filter]）：搜索是临时找东西用的，被它筛掉就清空
 *  选中反而莫名其妙 —— 换个词那条又会回来。所以这里不复用 `shown`，只复用它的两条显示判据。
 *  注意：清单还没到手时**不判**（`loaded == null`，含进页那一次重查之前的加载态）：那时
 *  手里没有清单，判了就是把「还没查完」当成「没有这个应用」。
 */
@Composable
private fun SettingsPage.SelectionPrune(ui: AppPickerUiState) {
    //  与 `AppPickerUiState.shown` 同一口径的两条显示判据（各管一维，见 `AppPickerState.includesIconless`）
    val showIconless = picker.includesIconless
    val showInvalid = picker.includesUnopenable
    LaunchedEffect(showInvalid, showIconless, ui.apps, ui.pending) {
        val pending = ui.pending?.target ?: return@LaunchedEffect
        if (ui.loaded == null) return@LaunchedEffect
        val kept =
            ui.apps.any { app ->
                AppTarget.sameApp(app.target, pending) &&
                    (showIconless || app.byDefault) &&
                    (showInvalid || app.launchable)
            }
        if (!kept) {
            XLog.w(
                "选择应用：选中的应用被这一趟的显示挡在外面" +
                    "（显示失效=$showInvalid、显示无图标=$showIconless）⇒ 清空选中",
            )
            //  给**条件**挑的那一趟按集合记选中（可多选）：只清 `pending` 会让集合里留着
            //  一个「看不见却还算选着」的包名 —— FAB 消失、确认时却仍把它写进去。
            //  摘掉这一个，剩下的继续亮着。
            //  与 `pickRow` 同一个键（含用户维度，见 `appKeyOf`）—— 只减裸包名会摘不掉分身那一格
            val rest = picker.pickedApps.value - appKeyOf(pending)
            picker.pickedApps.value = rest
            ui.pending = rest.firstOrNull()?.let { PickedDetail(it, shortcutId = null) }
        }
    }
}

/** 下拉刷新那四句 —— 库默认是英文（"Pull down to refresh" …），这一页是中文界面。 */
internal fun pickerRefreshTexts(): List<String> =
    listOf(
        I18n.get(Strings.APP_PICKER_PULL_REFRESH),
        I18n.get(Strings.APP_PICKER_RELEASE_REFRESH),
        I18n.get(Strings.APP_PICKER_REFRESHING),
        I18n.get(Strings.APP_PICKER_REFRESH_DONE),
    )
