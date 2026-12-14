package com.lookie.opluskey.core.present

import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.AppIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 动作字符串的**往返**判据。
 *
 *  这一族的错误都是静默的：`Action.parse` 认不出前缀时按 `None` 处理（不执行、只留一行日志），
 *  所以一条写坏的动作在界面上照样能选中、能保存，按下去什么也不发生；而界面显示的名字来自
 *  [ActionCatalog] 那一份清单、执行看的是 `token` —— 两份只要有一条对不上，界面上写「手电筒」、
 *  按下去却是别的动作，同样不报错。
 *
 *  下面两张名单是**有意**分开的：清单里除了真正的动作，还有一批「只作菜单 / 格子标记」的 token
 *  （`nav:` 开系统导航菜单、`lock:` 开锁屏菜单那一类）—— 它们本来就不该能执行，也不该被写进配置。
 *  名单写死在这里，等于把「哪些是标记、哪些是动作」这个约定变成一条会红的判据：新加一个标记
 *  却没登记，测试当场失败。
 */
class ActionTokenTest {
    /** 清单里只作标记、解析不出动作的 token。加一个标记要**同时**改这里。 */
    private val menuOnly =
        setOf(
            "nav:",
            "key:",
            "lock:",
            "zoom:",
            "appctl:",
            "ai:",
            "ai:recording",
            "ai:screen_record",
            // 「屏幕翻译」那一格：点它弹「打开 / 关闭」两行单选，落成 `oplus:screen_translate`
            //  与 `oplus:screen_translate_stop`。标记本身与上面那两个 `ai:` 同类，永不写进配置。
            "ai:screen_translate",
            // 「计时」那一格：点它弹「倒计时」那一行，挑完时长落成 `timer:<秒>`。
            //  标记本身永不写进配置（`Action.parse("clock:")` 认不出 ⇒ `none`）。
            "clock:",
            // 「屏幕截取」那一格：点它弹「截取全屏 / 区域截屏」两行。
            //  标记本身永不写进配置；两行才是真动作（`screenshot:full` / `screenshot:area`）。
            "screenshot:",
        )

    /**
     * 能解析、但 `token` 会被归一成别的一档（组的表头那一行：`bright:` 进「亮度」菜单）。
     *
     *  `volume:` / `ringervolume:` 是音量那两族的**标记格**：它们只用来弹「增加 / 减少 / 设置为」
     *  三行，本身不落盘，解析出来是 `none` —— 与 `bright:` 同一档。
     */
    private val notRoundTrip = menuOnly + setOf("bright:", "volume:", "ringervolume:")

    private val tokens = ActionCatalog.ALL.map { it.token }.distinct()

    @Test
    fun catalogTokensArePartitionedTheWayTheParserSeesThem() {
        //  「命令详情」那一栏**只放行列表里那六种前缀**（用户口径：只允许填列表里的）。
        //  其余 token 都是格子 / 菜单选出来的内置动作：解析器照样认（绑定与已存配置要能跑），
        //  但手写不进这一栏。这条判据两头都管 —— 清单里冒出一个能手写的动作、或者列表里
        //  列了一个过不了闸的前缀，都在这里红。
        val writable = listOf("shell:", "keyevent:", "intent:", "notify:", "fluid:", "shortcut:")
        //  `none`（无操作）也算过闸：它是「这一格有值、但什么都不做」，不是「还没写」。
        val expected = tokens.filter { t -> t == Action.NONE || writable.any { t.startsWith(it) } }.toSet()
        assertEquals(
            "「命令详情」只该放行列表里那六种前缀",
            expected,
            tokens.filter { Action.hasSupportedFormat(it) }.toSet(),
        )
        assertEquals("解析器与清单漂移了（界面显示的动作 ≠ 实际执行的动作）", notRoundTrip, tokens.filter { Action.parse(it).token != it }.toSet())
    }

    @Test
    fun everyActionTokenSurvivesARoundTrip() {
        val actions = tokens.filterNot { it in notRoundTrip }
        val broken = actions.filter { Action.parse(it).token != it }
        assertEquals("这些动作 token 往返之后变了形", emptyList<String>(), broken)
    }

    @Test
    fun followIsNamedInsteadOfItsRawToken() {
        //  「跟随默认」只在 `BRANCH_GROUPS` 里（不在 `ALL`），而「这个动作叫什么」走的是那张扁平表 ——
        //  漏了它，回执就退回原始 token（「已绑定「follow」」，真机反馈）。
        //  单测里没有字典，`label` 给的是**键本身**；所以这里判「查到了哪条键」，
        //  而不是判中文那四个字。
        assertEquals(
            "「跟随默认」必须念得出名字，不能退回 token",
            Strings.COMMAND_BRANCH_ACTION_FOLLOW,
            ActionCatalog.label(Action.Follow),
        )
        assertNotEquals("follow", ActionCatalog.label(Action.Follow))
    }

    @Test
    fun unsupportedTextFallsBackToNoneInsteadOfShell() {
        // 历史写法（裸命令）静默不执行 —— 宁可不跑，也不把一段不知名的字符串交给 shell
        assertTrue(Action.parse("am start -n a/b") is Action.None)
        assertTrue(Action.parse("") is Action.None)
    }

    @Test
    fun prefixedTokensKeepTheirOwnType() {
        // 这四档都曾经会掉进 shell 兜底（`cmd:` / `window:` / `zoom:` 是前缀顺序问题，`setting:` 同理）
        assertTrue(Action.parse("cmd:重启网络") is Action.Custom)
        assertTrue(Action.parse("window:com.example") is Action.AppWindow)
        assertTrue(Action.parse("zoom:mini") is Action.MiniWindow)
        assertTrue(Action.parse("setting:bt") is Action.Setting)
    }

    @Test
    fun foregroundStopKeepsItsOwnTypeAndToken() {
        //  `proc:stop:foreground` 不是「包名叫 foreground」—— 占位包名会在取应用名 / 图标那几处
        //  各加一遍判断。它是独立的一类动作，往返之后仍得是它自己。
        assertTrue(Action.parse(Action.PROCESS_FOREGROUND) is Action.ProcessForeground)
        assertEquals(Action.PROCESS_FOREGROUND, Action.parse(Action.PROCESS_FOREGROUND).token)
        //  带包名的那一族不能被它吞掉
        assertTrue(Action.parse("proc:stop:com.example") is Action.Process)
    }

    @Test
    fun processStopKeepsTheTargetUser() {
        val clone = Action.parse("proc:stop:999@com.example").let { it as Action.Process }
        assertEquals("com.example", clone.pkg)
        assertEquals(999, clone.userId)
        assertEquals("proc:stop:999@com.example", clone.token)

        val main = Action.parse("proc:stop:com.example").let { it as Action.Process }
        assertEquals(0, main.userId)
        assertEquals("proc:stop:com.example", main.token)
    }

    @Test
    fun processStopRejectsComponentsAndLabels() {
        assertTrue(Action.parse("proc:stop:999@com.example/.Main") is Action.None)
        assertTrue(Action.parse("proc:stop:999@com.example|微信") is Action.None)
        assertTrue(Action.parse("proc:stop:99999999999@com.example") is Action.None)
    }

    @Test
    fun appIdentityKeepsPackageAndUser() {
        val identity = AppIdentity.of("999@com.example/.Main")
        assertEquals(AppIdentity("com.example", 999), identity)
        assertEquals("999@com.example", identity.key)
        assertEquals("com.example", AppIdentity.of("com.example").key)
    }

    @Test
    fun appControlForegroundRowIsARealAction() {
        //  「应用控制」菜单第三行点下去要直接落盘。它的 token 必须是动作本身，不能是标记：
        //  标记会被 `Action.parse` 归一成 `none`，界面来回一趟就变成「选不上」。
        val row = ActionCatalog.APP_CONTROL_MODES.first { it.token == ActionCatalog.APP_CONTROL_STOP_FOREGROUND }
        assertEquals(Action.PROCESS_FOREGROUND, row.token)
        val action = Action.parse(row.token)
        assertTrue(action is Action.ProcessForeground)
        //  选中之后菜单那一行要打勾 —— 这一步曾经因为 token 不是动作而永远不亮。
        assertTrue(ActionCatalog.isBound(row, action))
    }

    @Test
    fun appControlRowsUseDistinctGlyphs() {
        //  随机图标配色按 `ImageVector.name` 取色：三行共用一颗字形就会永远同色。
        //  这里锁住「三行各有各的图标身份」，同色问题不会从清单层再漏回来。
        assertEquals(
            "应用控制三行的图标身份必须互不相同",
            3,
            ActionCatalog.APP_CONTROL_MODES
                .map { it.glyph }
                .toSet()
                .size,
        )
    }

    @Test
    fun screenCaptureRowsAreDirectActionsWithDistinctGlyphs() {
        //  「屏幕截取」是一层菜单，不是两档状态：两行点下去都该直接落盘（DIRECT），
        //  并有各自的图标身份（随机配色按图标取色，共用一颗会永远同色）。
        assertEquals(2, ActionCatalog.SCREENSHOT_MODES.size)
        assertEquals(
            "屏幕截取两行的图标身份必须互不相同",
            2,
            ActionCatalog.SCREENSHOT_MODES
                .map { it.glyph }
                .toSet()
                .size,
        )
        assertTrue(
            ActionCatalog.SCREENSHOT_MODES.all { ActionCatalog.clickKind(it) == ActionCatalog.ClickKind.DIRECT },
        )
        val parsed = ActionCatalog.SCREENSHOT_MODES.map { Action.parse(it.token) }
        assertTrue(parsed.all { it is Action.Screenshot })
        assertEquals(
            ActionCatalog.SCREENSHOT_MODES.map { it.token },
            parsed.map { it.token },
        )
    }

    @Test
    fun legacyScreenshotShellStillReadsAsFullScreen() {
        //  老配置里的 KSU 写法不迁移、照旧执行；界面必须仍认成「屏幕截取: 截取全屏」，
        //  否则升级后那一格会显示成没绑，用户会以为绑定丢了。
        val legacy = Action.parse("shell:service call color_screenshot 1")
        assertTrue(legacy is Action.Shell)
        val row = ActionCatalog.SCREENSHOT_MODES.first { it.token == Action.SCREENSHOT_FULL }
        assertTrue(ActionCatalog.isBound(row, legacy))
        assertEquals(ActionCatalog.SCREENSHOT_TILE, ActionCatalog.modeHitOf(legacy)?.tile?.token)
    }

    @Test
    fun emptyPayloadNeverBecomesRunnable() {
        // 只有前缀、载荷为空：要么解析成 `None`，要么解析成一个「空壳」动作（`isBarePrefix`）。
        //  两种都不可执行，也都不该让保存按钮亮起来 —— 判据是「不许变成一条能跑的东西」。
        val bare = listOf("cmd:", "app:", "window:", "shell:", "intent:", "setvar:", "nosuchprefix:")
        val runnable =
            bare.filter { token ->
                val action = Action.parse(token)
                action !is Action.None && !action.isBarePrefix
            }
        assertEquals("这些空载荷写法解析成了可执行动作", emptyList<String>(), runnable)
    }

    @Test
    fun nonEmptyPayloadIsAlwaysRunnable() {
        // 反向判据：载荷非空时必须解析成真动作（否则界面能存、执行侧什么都不做）
        assertNotEquals(Action.None, Action.parse("cmd:ok"))
        assertTrue(!Action.parse("cmd:ok").isBarePrefix)
    }
}
