package com.lookie.opluskey.core.model

import com.lookie.opluskey.core.TokenSyntax
import com.lookie.opluskey.core.i18n.Strings
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.rom.RomKeyFamilies

/** 一个动作类型。 */
sealed interface Action {
    /** 配置文件里的原始写法，回写配置时用。 */
    val token: String

    /**
     * 「打开应用」那一族的目标（[App] / [AppWindow] / [AppShortcut] 三档都是），其余为 `null`。
     *
     *  前两档的目标写法完全一样（`包名/Activity` 或 `包名`），差别只在「用哪种方式起」；
     *  [AppShortcut] 是「比应用更具体的一档」（`包名/快捷方式id`），它**也算这一族** ——
     *  否则绑定页那格「打开应用」认不出它（`isSelected` 为 false），焦点会退回第一格「无操作」。
     *
     *  界面上凡是「取一下目标」的地方都走这里，不再各写一遍 `when`。
     */
    val appTarget: String?
        get() =
            when (this) {
                is App -> target
                is AppWindow -> target
                is AppShortcut -> shortcutTarget(pkg, shortcutId, userId)
                else -> null
            }

    /** 是不是「打开应用」那一族（即 [appTarget] 非空）。 */
    val isAppOpen: Boolean
        get() = appTarget != null

    /**
     * 这一档**用不用得上「以 root 执行」那个开关** —— 全项目唯一判据。
     *
     *  ## 为什么只有 shell
     *
     *  「以 root 执行」（[com.lookie.opluskey.core.model.Command.root]）是**执行身份**，只对
     *  「要另起一个进程跑一段命令」那一档有意义：[Shell]。其余十几档都走模块自己的通道 ——
     *  注入按键、发广播、写 `Settings`、调 system_server 里的服务、让 SystemUI 弹一条提示 ——
     *  它们**从来不经过 shell**，那个开关开与关对它们一个字的影响都没有。
     *
     *  所以要按它显隐，而不是常驻：`toast:` / `notify:` / `keyevent:` 这类命令底下摆一个
     *  「以 root 执行」，用户会以为打开它能让那条命令变成另一回事，或者以为不开就跑不了 ——
     *  两种误解都会让人去动一个不起作用的开关。
     *
     *  ## 为什么「只看 Shell」不等于「只有 Shell 会动身份」—— 以及为什么这样就够
     *
     *  其余档**一律不起进程**：`proc:stop:` 把包名交给 `system_server`（uid 1000）去停、`bright:`
     *  只写公开的 `Settings` 键、`setting:` 转给注入侧 —— 没有任何一档读这个开关，给它们显示它
     *  就是一块假开关（拨到「只用 sh」什么也不会变）。
     *
     *  这些档也进不了自定义命令：[HANDWRITTEN] 是「命令详情」那一栏的闸，只有「支持的命令格式」
     *  卡上列的那几种写得进去（`proc:` / `bright:` / `setting:` / `vol:` / `timer:` 那几族是给
     *  绑定格与已存配置用的，见 [HANDWRITTEN] 那里的说明）。`Command.root` 挂在**自定义命令**上，
     *  正文里根本写不出这几条。
     *
     *  所以判据的完备性**依赖 [HANDWRITTEN] 那一份名单**：哪天有新的前缀被放进「命令详情」那一栏、
     *  并且它内部会起 shell，就得回来把这一支扩上。[HANDWRITTEN] 的注释里有反向指路。
     *
     *  ## shell 也只说「用得上」，不说「必须开」
     *
     *  `shell:` 里既有非跑 root 不可的（微信扫一扫：`am start -n` 要 `BAL` 那道检查过得去），
     *  也有不升权就行的（支付宝两条深链）。**哪一条属于哪种
     *  是命令自己知道的事**，模型层不猜 —— 这里只说「这一档该不该给用户看那个开关」，
     *  真正的取值由用户自己那一档（`Command.root`）决定。
     *
     *  与 `isBound` / `isBarePrefix` 同一个位置：判据收在 [Action] 上，界面显隐、落盘取舍、
     *  图标拼接三处共用同一份答案 —— 各写一遍 `when` 时，加一档动作就会有地方漏掉。
     */
    val usesRoot: Boolean
        get() = this is Shell

    /**
     * 这份动作**只有前缀、载荷是空的**（`cmd:` / `app:` / `shell:` 后面什么都没写）。
     *
     *  这种写法解析得出一个动作对象，但执行时必然落空：`cmd:` 变成 [Custom] 空名字 ⇒ 永远
     *  `NOT_FOUND`；`app:` / `window:` 变成空目标 ⇒ 解析不到界面；`shell:` 变成一条空命令；
     *  `intent:` 变成一个空 action 的广播。界面据此判断「这行字算不算一行能存的命令」
     *  （保存按钮不该为它亮），执行侧不必各自再猜一遍。
     */
    val isBarePrefix: Boolean
        get() =
            when (this) {
                None, Follow, is KeyEvent, is MiniWindow, Flashlight, PowerMenu, is Screenshot -> false

                is Shell -> command.isBlank()

                is Custom -> name.isBlank()

                is Intent -> action.isBlank()

                //  正文空着也发得出去（只有标题那条通知），那是正当写法，不算「只有前缀」
                is Notify -> false

                //  流体云没有正文就没什么可弹的（那颗胶囊本体就是那段字）⇒ 算「只有前缀」
                is Fluid -> message.isBlank()

                //  提示同样：一句话都没有就没什么可弹的
                is Toast -> message.isBlank()

                is App -> target.isBlank()

                is AppWindow -> target.isBlank()

                is AppShortcut -> pkg.isBlank() || shortcutId.isBlank()

                is Shortcut -> shortcutId.isBlank()

                is Ringer -> mode.isBlank()

                is Brightness -> false

                is Volume -> false

                is RingerVolume -> false

                is Oplus -> feature.isBlank()

                is Panel -> mode.isBlank()

                is Setting -> id.isBlank()

                //  包名在解析那一层就被校验过（`parseProcess` 认不出直接给 None），走到这里必然非空
                is Process -> false

                //  它**没有载荷**：目标是「按下那一刻最前面的那个应用」，执行时才问得出来
                is ProcessForeground -> false

                is VarSet -> name.isBlank()

                //  倒计时**本来就没有载荷**或载荷是可选的 —— 「只有前缀」正是它的完整写法，
                //  不算没写完。它不在手写格式里（见 [HANDWRITTEN]），但绑定格照样绑得出它。
                is Timer -> false
            }

    /**
     * 这一档**有没有绑东西** —— 全项目唯一判据。
     *
     *  以前这句话散在二十来处，各写成 `!is Action.None` / `== Action.None` / `is Action.None`。
     *  单看某一行都没问题，但它们是**同一条业务规则**：一条键有没有绑定。跟着它走的行为很多
     *  （要不要振动、要不要记「最后一次动作的时刻」、要不要进执行计划、提示弹不弹、组合键是否
     *  透传），而它们必须同时成立 —— 一半按「绑了」处理、一半按「没绑」处理时，表现是
     *  「振动了但没执行」这种没人看得懂的样子。
     *
     *  更要紧的是**以后**：一旦出现第二种「空」（占位动作、停用状态、条件不成立时也算空），
     *  那二十来处得一起改，而漏掉几处不会有任何编译错误。收成属性之后，那种改动只在这里发生。
     *
     *  ## 为什么叫 isBound 而不是 isEmpty
     *
     *  「空」在这套取值里已经有好几个意思：`Action.isBarePrefix` 说的是**写法不完整**
     *  （`app:` 后面没东西），与「什么都没绑」是两件事 —— 前者是坏配置，后者是正当配置。
     *  叫 `isEmpty` 会让这两件事看起来是一家人。
     */
    val isBound: Boolean
        get() = this !is None && this !is Follow

    /** 拦截按键，什么都不做。 */
    data object None : Action {
        override val token: String = Action.NONE
    }

    /**
     * **跟随默认** —— 「这一档不由这一块场景接管，还是走按键绑定里那一档绑的东西」。
     *
     *  只给**系统场景块**的三个槽位用（[com.lookie.opluskey.core.model.SceneRule]），
     *  也是那里每一档的**默认值**：加一块新场景时三档都是它，于是「没动过的档」保持原样，
     *  用户只需要给自己关心的那一档挑动作。
     *
     *  与 [None] 不是一回事：那个是「命中后这一档什么都不做」（明确的吞掉）。
     *  两者在判定侧的分叉只有一处（`pickAction`：见到 Follow 就继续往下找，最后落到默认绑定）。
     */
    data object Follow : Action {
        override val token: String = Action.FOLLOW
    }

    // 「交还系统」（`native` / `passthrough`）**整条已删**：
    //  判定手势必须先吞掉 DOWN，所以「只放行某一个手势」在原理上做不到 —— 一交还就是整键，
    //  同一把键上双击 / 长按的命令也跟着被系统吞掉。
    //  依据写在 `docs/runtime/key-to-gesture.md` 的「交还系统为什么不提供」。

    /** 注入一个按键事件，[keyCode] 是 `KeyEvent.KEYCODE_*` 的数值。 */
    data class KeyEvent(
        val keyCode: Int,
    ) : Action {
        override val token: String = Action.KEYEVENT_PREFIX + keyCode
    }

    /** 执行 shell 命令。 */
    data class Shell(
        val command: String,
    ) : Action {
        override val token: String = Action.SHELL_PREFIX + command
    }

    /** 自定义命令动作，[name] 是命令库里的命令名。 */
    data class Custom(
        val name: String,
    ) : Action {
        override val token: String = "${Command.PREFIX}$name"
    }

    /** 发出广播。 */
    data class Intent(
        val action: String,
    ) : Action {
        override val token: String = Action.INTENT_PREFIX + action
    }

    /**
     * 以**宿主应用的身份**发一条通知（`notify:正文`）—— 通知中心里那一条，不是屏幕上闪一下的提示。
     *
     *  为什么挂在宿主名下：动作在宿主进程里执行（AGENTS 五之二、6），`NotificationManager` 用哪个
     *  Context 发，通知就挂在哪个包名下 —— 这里拿到的就是宿主（`com.oplus.gesture`）那一份。
     *  模块自己那个包在宿主进程里既没有通知渠道也没有界面，所以标题用宿主应用名，正文就是
     *  [message]。「以宿主的身份」说的正是这件事。
     *
     *  正文只有一段：标题留给宿主应用名（系统把它显示在通知头部与分组上），再往 token 里塞一个
     *  自定义标题，配置里就多出一段几乎没人会改的字段。
     */
    data class Notify(
        val message: String,
    ) : Action {
        override val token: String = Action.NOTIFY_PREFIX + message
    }

    /**
     * 弹一条**流体云**（`fluid:正文`，带图标时 `fluid:<图标 id>|正文`）—— 状态栏 / AOD 上那颗胶囊，
     * 通知中心里不留记录。
     *
     *  流体云只有「Seedling 卡片」一条实现，载荷只有三段（`initData{title, logo, showA}`），
     *  业务 action 固定 `pantanal.intent.business.app.system.ACTION_KEY`；宿主自己弹响铃 / 截屏
     *  胶囊走的就是这套。模块在宿主进程里借它的 SDK 发（`host/action/FluidAction`），
     *  所以**文字能换、模板换不了**（反编译见 `docs/device/actions/feedback.md` 四十二）。
     *
     *  [icon] 是**界面层那批 Tabler 字形里的 id**（`ui/model/icon/FluidIcons`），空串 = 不给图标。
     *  它不进 `logo` 字段本身（那里放的是 `content://`），只是「该渲染哪一张」的键。
     *
     *  与 [Notify] 是两件事：这条几秒后自己收起来，不会在通知中心留一条。
     */
    data class Fluid(
        val message: String,
        val icon: String = "",
    ) : Action {
        override val token: String =
            //  图标 id **一律小写**（解析时已经 lowercase）：不同大小写构造出来的同一条动作
            //  必须落在同一个 token 上，否则「同一条命令」在两处比较时判不相等、图标也会各存一份。
            Action.FLUID_PREFIX +
                (if (icon.isEmpty()) "" else icon.lowercase() + Action.FLUID_ICON_SEP) + message

        companion object {
            /**
             * `fluid:` 后面那段正文 → 一条动作。
             *
             *  切法与 [Action.parse] 里那一支**同一份**：`|` 左边要长得像图标 id（小写字母 /
             *  数字 / 连字符），否则整段都算正文 —— 老命令 `fluid:现在14:30` 里不会凭空多出图标。
             */
            fun parse(text: String): Fluid {
                val cut = text.indexOf(Action.FLUID_ICON_SEP)
                if (cut <= 0) return Fluid(text.trim())
                val icon = text.substring(0, cut).trim().lowercase()
                val looksLikeId = icon.isNotEmpty() && icon.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
                if (!looksLikeId) return Fluid(text.trim())
                return Fluid(text.substring(cut + Action.FLUID_ICON_SEP.length).trim(), icon)
            }
        }
    }

    /**
     * 弹一条**提示**（`toast:正文`）—— 屏幕下方闪一下就走，通知中心 / 状态栏都不留东西。
     *
     *  这是 [Notify] / [Fluid] 之外的第三个落点，三者按「留不留得下」区分：
     *  [Notify] 进通知中心能留着、[Fluid] 在状态栏挂几秒、这一档说完就没了。
     *
     *  执行走的是模块**唯一那条提示出口**（`host/action/CommandFailure.requestSystemToast`）：
     *  宿主发一条广播请注入侧弹（`inject/SystemToast`），由注入侧用系统身份（包名 `android`）发话。
     *  为什么绕这一圈：宿主自己的包受系统按包限流（3 条 / 20 秒，见 `docs/device/actions/feedback.md`
     *  四十），连按几下之后后面那些会被 `NotificationService` 直接丢掉 —— 真机表现就是「按了没提示」。
     *
     *  ## 为什么没有图标
     *
     *  与 [Fluid] 不一样：那边能塞 png（`logo` 收 `content://`），这边塞不进任何东西。
     *  Android 11 起带自定义视图的 toast（`Toast.setView`）会被系统按「后台应用 + targetSdk ≥ 30」
     *  拦掉（`W/NotificationService: Blocking custom toast from package …`）；文字 toast 由 SystemUI
     *  自己画，`getView()` 直接返回 null。要在提示里带图标只能用自绘浮层（要悬浮窗权限），那是另一件事。
     */
    data class Toast(
        val message: String,
    ) : Action {
        override val token: String = Action.TOAST_PREFIX + message
    }

    /**
     * 拉起一个界面，[target] 形如 `包名/Activity` 或 `包名`。
     *
     * [stockAnim] 为真时用**原版侧键那套启动包裹**起（token 里带 [STOCK_ANIM_MARK]）：
     * 补原版的启动标志与 `key_position` / `android_action_key_launch_type`，并给
     * `startActivityAsUser` 传一个 `ActivityOptions`，让 ROM 自己那层启动转场照常播
     * （技术文档 `docs/features/launch-animation.md` 第 2.4 / 5 节）。
     *
     *  **与小窗互斥**：[AppWindow] 走 ColorOS 的小窗配方，塞不进这套包裹 —— 同一格只能二选一。
     */
    data class App(
        val target: String,
        val stockAnim: Boolean = false,
    ) : Action {
        override val token: String =
            Action.APP_PREFIX + (if (stockAnim) STOCK_ANIM_MARK else "") + target
    }

    /** 同 [App]，但用 ColorOS 的小窗起（`window:目标`）。 */
    data class AppWindow(
        val target: String,
    ) : Action {
        override val token: String = Action.WINDOW_PREFIX + target
    }

    /**
     * 应用的**快捷方式**（长按桌面图标弹出来的那几个：扫一扫 / 收付款）。
     *
     *  与 [Shortcut] **不是一回事**：那条是 ColorOS 的小布快捷指令（`com.coloros.shortcuts`），
     *  这条是某个应用自己注册的 `ShortcutInfo`，执行时走 `LauncherApps.startShortcut` ——
     *  那条 intent 里往往只有 action + `PersistableBundle`，按普通 intent 起会把参数丢掉、
     *  退化成「打开应用」。
     *
     *  **不带显示名**：名字单独存在 `Config.appNames`（见 `AppTarget` 的类注释）。这条动作的
     *  名字是「扫一扫」这类**快捷方式自己的名字**，与应用的显示名不是一回事，所以由落盘那一侧
     *  按这一条的身份（`999@包名/id`）分别记。
     */
    data class AppShortcut(
        val pkg: String,
        val shortcutId: String,
        val userId: Int = 0,
        /** 用小窗起（`appshortcut:w:…`）—— 与 [AppWindow] 同一档意思，只是目标是快捷方式。 */
        val window: Boolean = false,
    ) : Action {
        /**
         * 目标那一段（**不带**动作前缀）：`999@包名/id`。
         *
         *  界面要拿它跟「选择界面」二级页的行做身份比较（`AppTarget.same`）—— 与 [token] 同源，
         *  拼两套的话，改了一处另一处就对不上，那一行会永远不点亮。
         */
        val plainTarget: String =
            shortcutTarget(pkg, shortcutId, userId)

        override val token: String =
            Action.APP_SHORTCUT_PREFIX +
                (if (window) WINDOW_MARK else "") +
                plainTarget
    }

    /**
     * 把**前台**那个应用收成小窗（`zoom:mini` / `zoom:mini:collapse`）。
     *
     * 与 [AppWindow] 走同一族接口，只差目标：那条按包名解析入口，这条取当前前台活动 ——
     * 所以小窗起不来时它不会退成普通打开（前台那个本来就占着屏，重开一次等于什么都没发生）。
     *
     * [collapsed] 选尺寸档（`ActivityOptions` 里的 `android:activity.mZoomLaunchFlags`，服务端据此分流）：
     *  · `false` = **展开**的普通小窗（居中大面积，`windowType=1`，flags=`2`）；
     *  · `true`  = **收起**的最小化窗（右上角一条，`windowType=2`，flags=`32`）。
     *
     * 收起档的几何由服务端自己算；展开档走 system_server 那条时要**由我们预置**展开档几何
     * （`bridge/FlexibleWindowBridge` 的 `EXPANDED_BOUNDS`），拿收起档的值喂进去会把窗口
     * 缩成右上角一条。取值与判据见 `docs/features/zoom-window/api.md` §17.6.3 的尺寸档对照表。
     */
    data class MiniWindow(
        val collapsed: Boolean = false,
    ) : Action {
        override val token: String = if (collapsed) Action.ZOOM_MINI_COLLAPSE else Action.ZOOM_MINI
    }

    /** 执行 ColorOS 小布快捷指令（`com.coloros.shortcuts`），[shortcutId] 是那条指令的 ID。 */
    data class Shortcut(
        val shortcutId: String,
    ) : Action {
        override val token: String = Action.SHORTCUT_PREFIX + shortcutId
    }

    /**
     * 结束一个**应用**（`proc:stop:[userId@]包名`）—— 由「结束应用」那一格挑出来绑到按键上。
     *
     *  与 [App] 不是一回事：那一档要的是「把某个界面拉起来」，这一档管的是**这个应用还在不在**。
     *  执行侧是整包范围：系统的强行停止（`am force-stop`）+ 把残留的子进程一起收掉，
     *  `:push` / `:service` 那几份一起走 —— 所以它**没有「只结束某一条进程」这一档**。
     *  **只存应用身份、不存 PID**：PID 每次开机都变，绑定时取的那个数过一夜就是别人的进程。
     *  [userId] 区分同包名的主应用与分身；老配置里没有前缀的写法按主用户解析。
     */
    data class Process(
        val pkg: String,
        val userId: Int = 0,
    ) : Action {
        /** 这个动作在用户维度上的完整目标。 */
        val identity: AppIdentity = AppIdentity(pkg, userId)

        override val token: String = Action.PROCESS_PREFIX + Action.STOP_SUFFIX + identity.key
    }

    /**
     * 结束**前台**那个应用（`proc:stop:foreground`）—— 目标不是挑出来的，是按下那一刻最前面的那一个。
     *
     *  「应用控制」菜单的第三档（打开应用 / 结束应用 / 结束前台应用）：前两档都要当场挑一个应用，
     *  这一档不用挑 —— 它管的是「我正在看的这个」，与 `zoom:mini`（把前台收成小窗）同一个视角。
     *
     *  ## 为什么是独立一档，而不是 `Process` 存一个特殊包名
     *
     *  包名是**配置里的身份**：界面上要念「结束应用: 微信」、要按包名查图标与名字，`Process` 那一族
     *  处处都假设 `pkg` 是一个真包名。塞一个占位串进去，那些地方要么念出占位串、要么各自加一次
     *  「是不是占位」的判断。独立一档之后，那些 `when` 由编译器点名，一处都不会漏。
     *
     *  代价是**没有可预知的成功**：谁在最前面只有执行那一刻才知道，宿主读不到前台应用时这一下
     *  只能报失败（不猜一个包名去停）。
     */
    data object ProcessForeground : Action {
        override val token: String = Action.PROCESS_FOREGROUND
    }

    /** 切换手电筒（`flashlight`）：走 CameraManager 的 torch 接口而非 `/sys/class/leds`（后者需要 root）。 */
    data object Flashlight : Action {
        override val token: String = Action.FLASHLIGHT
    }

    /**
     * 屏幕截取（`screenshot:full` / `screenshot:area`）—— 「屏幕截取」入口格下的两档。
     *
     *  与旧的 `shell:service call color_screenshot 1` 分开：那串是 KSU 预设原文，既不该出现在
     *  配置里，也不该让「区域截屏」跟着它一起长出一个分支。老配置里的 shell 别名仍然可执行，
     *  界面也仍按「截取全屏」认领（见 `ActionCatalog.isBound`）。
     *
     *  [area] 只区分这两档；真正的落点由执行侧决定：全屏走注入 `KEYCODE_SYSRQ`，
     *  区域走 ColorOS 的 `OplusScreenshotManager`（`systemQuickTileArea`，见 `docs/device/actions/capture.md`）。
     */
    data class Screenshot(
        val area: Boolean,
    ) : Action {
        override val token: String = if (area) SCREENSHOT_AREA else SCREENSHOT_FULL
    }

    /**
     * **开始**倒计时（`timer:<秒>`；`timer:` 只把倒计时页调出来、由用户自己拨）。
     *
     *  [seconds] 非空 = 直接开始，**不弹确认页**（`AlarmClock.ACTION_SET_TIMER` +
     *  `EXTRA_SKIP_UI`）；为空 = 只打开页面 —— 那一档没有时长可开始，只能等用户按。
     *  两种落点不一样：带秒数那条走标准 API（`exported` 的 `HandleApiActivity`），
     *  不带的那条得落到时钟自己的页面上（不导出，见 `ClockAction`）。
     *
     *  **秒表没有对应的动作**：ColorOS 没给秒表任何外部入口（清单里那条 action 没有任何代码读它，
     *  真正起秒表的是个不导出的服务，且只处理已有会话），结论写在 `ClockCatalog` 的类注释里。
     */
    data class Timer(
        val seconds: Int?,
    ) : Action {
        override val token: String = Action.TIMER_PREFIX + (seconds?.toString().orEmpty())
    }

    /**
     * 把响铃档位切到指定档（`ringer:模式`）；[mode] 取 `normal` / `vibrate` / `silent`，
     * 认不出的值执行侧只记日志、不做任何事。
     */
    data class Ringer(
        val mode: String,
    ) : Action {
        override val token: String = Action.RINGER_PREFIX + mode

        companion object {
            /**
             * 三个档位名 —— 配置里 `ringer:<名>` 的 `<名>`，与执行侧（`bridge/host/RingerController`）
             * 认的档位一一对应。清单表与图标表都从这一处取，不再各写一遍字符串。
             */
            const val NORMAL = "normal"
            const val VIBRATE = "vibrate"
            const val SILENT = "silent"
        }
    }

    /**
     * 调屏幕亮度（`bright:50` / `bright:+10` / `bright:-10`）。
     *
     *  百分比说的是**亮度条上的位置**（`(raw − min) / (max − min)`），不是框架那个 HLG 感知
     *  百分比；量程、换算与写入见 `host/action/BrightnessAction` 与
     *  `docs/device/actions/brightness.md` 三十八、38.2。
     *
     *  [Mode.FIX] 是绝对值，[Mode.ADD] / [Mode.SUB] 在当前值上加减。三个档的百分比都按**量程**
     *  算（`span * percent / 100`），不是按当前值的比例；越界夹到量程两端，不报错。
     */
    data class Brightness(
        val mode: Mode,
        val percent: Int,
    ) : Action {
        enum class Mode { FIX, ADD, SUB }

        /**
         * token 里的百分比**夹在 0..100** —— 与解析侧（`splitPercent`）同一个区间。
         *
         *  不夹的话：`percent < 0` 的 FIX 会写出一串 `bright:-5`，读回来被解析成「减 5」
         *  （另一个档）；`percent > 100` 则解析失败回落成 `none`，绑定静默失效。
         *  夹在这里而不是构造时抛：界面滑杆出界不该让整个动作列表崩掉。
         */
        override val token: String =
            when (mode) {
                Mode.FIX -> "$BRIGHT_PREFIX${percent.coerceIn(0, 100)}"
                Mode.ADD -> "$BRIGHT_PREFIX+${percent.coerceIn(0, 100)}"
                Mode.SUB -> "$BRIGHT_PREFIX-${percent.coerceIn(0, 100)}"
            }
    }

    /**
     * 调媒体音量（`volume:50` / `volume:+10` / `volume:-10`）。
     *
     *  百分比说的是**音量条上的位置**（`当前档 / 最大档`），与亮度那一档同一套口径：三个档都按
     *  **整条量程**算（`max * percent / 100`），不是按当前值的比例；越界夹到两端，不报错。
     *  落在哪一路流（本机是媒体流）与写入见 `host/action/VolumeAction`。
     *
     *  与 `keyevent:24` / `keyevent:25`（注入一次音量键）的区别：那两条走的是系统自己的「按一下」，
     *  一次一格；这一条是「按百分比一段」，与屏幕亮度那一档成对。
     */
    data class Volume(
        val mode: Mode,
        val percent: Int,
    ) : Action {
        enum class Mode { FIX, ADD, SUB }

        /** 与 [Brightness] 同一条：token 里的百分比夹在 0..100，越界值不会变成另一个档。 */
        override val token: String =
            when (mode) {
                Mode.FIX -> "$VOLUME_PREFIX${percent.coerceIn(0, 100)}"
                Mode.ADD -> "$VOLUME_PREFIX+${percent.coerceIn(0, 100)}"
                Mode.SUB -> "$VOLUME_PREFIX-${percent.coerceIn(0, 100)}"
            }
    }

    /**
     * 铃声音量（`ringervolume:50` / `ringervolume:+10` / `ringervolume:-10`）—— 与 [Volume]
     * **两条独立命令**：写的是 `STREAM_RING`，不是媒体流。
     *
     *  为什么分开：通话、来电、闹钟走的都不是媒体流，媒体音量拉满与「手机响不响」是两件事。
     *  ColorOS 自己的小布指令也把这两档做成两个任务（`MediaVolumeTask` / `AudioRingProxy`），
     *  这里跟着拆开。
     *
     *  与 [Ringer]（响铃 / 振动 / 静音**模式**）不是一回事：那个换的是模式，这个调的是铃声那一格的音量。
     */
    data class RingerVolume(
        /** 与 [Volume] 共用同一组档位 —— 两个动作的三档是同一件事，只是写的流不同。 */
        val mode: Volume.Mode,
        val percent: Int,
    ) : Action {
        override val token: String =
            when (mode) {
                Volume.Mode.FIX -> "$RINGER_VOLUME_PREFIX${percent.coerceIn(0, 100)}"
                Volume.Mode.ADD -> "$RINGER_VOLUME_PREFIX+${percent.coerceIn(0, 100)}"
                Volume.Mode.SUB -> "$RINGER_VOLUME_PREFIX-${percent.coerceIn(0, 100)}"
            }
    }

    /**
     * 弹系统电源菜单（关机 / 重启 / 紧急呼叫）：执行侧在 system_server 里直接调
     * `PhoneWindowManager.showGlobalActions()`，不注入电源键、没有长按等待。
     */
    data object PowerMenu : Action {
        override val token: String = Action.POWER_MENU
    }

    /**
     * ColorOS 系统能力（`oplus:功能名`），取值见 `core/model/RomProfile` —— 是不是「侧键场景表」
     * 里的那一档、调哪个组件，都照抄系统自己的记录。
     */
    data class Oplus(
        val feature: String,
    ) : Action {
        override val token: String = Action.OPLUS_PREFIX + feature
    }

    /**
     * 拉下系统面板（`panel:control_center`）：在 system_server 里调 `IStatusBarService`
     * （见 `bridge/StatusBarBridge`），与「通知中心」（`keyevent:83`）同一条通道。
     *
     *  为什么不把「通知中心」也并进这一族：它写的 `keyevent:83` 是**历史写法**，改掉会让用户
     * 配置里已有的绑定失效 —— 那边只是显示名从「通知栏」改成「通知中心」，取值不动。
     */
    data class Panel(
        val mode: String,
    ) : Action {
        override val token: String = Action.PANEL_PREFIX + mode

        companion object {
            /**
             * 控制中心（拉下快捷设置那一块）—— 目前唯一一档。
             *
             * 名字照搬系统自己侧键动作表里的 `control_center`（`docs/device/side-key.md` §五），
             * 但**调用目标不是场景表那份**：那张表里没有这一行，落点是我们自己在 system_server 里试的
             * （候选与判据见 [com.lookie.opluskey.bridge.StatusBarBridge]）。
             */
            const val CONTROL_CENTER = "control_center"
        }
    }

    /**
     * 切一个**系统开关**（`setting:wifi` / `setting:rotation` / `setting:powersave` …）。
     *
     *  `id` 就是清单里那一节的短名，清单本体见 [SystemSwitches]。执行**不走 shell**：宿主读状态
     *  算目标值（`host/action/SettingSwitch`），写状态要么直接落 `Settings.Global`，要么交给
     *  system_server 反射调服务（`bridge/SettingCalls`）。模块不碰 SystemUI，也不需要
     *  把这些开关先加进控制中心。
     *
     *  [on] 是**目标状态**，三档各写一个 token：
     *   · `null` → `setting:wifi`（切换，老写法）；
     *   · `true` → `setting:wifi:on`；
     *   · `false` → `setting:wifi:off`。
     *  切换那一档仍要宿主先读当前状态（读不到就不动），明确的开 / 关不需要读。
     */
    data class Setting(
        val id: String,
        val on: Boolean? = null,
    ) : Action {
        override val token: String =
            when (on) {
                true -> "${Action.SETTING_PREFIX}$id$ON_SUFFIX"
                false -> "${Action.SETTING_PREFIX}$id$OFF_SUFFIX"
                null -> Action.SETTING_PREFIX + id
            }
    }

    /**
     * 改一个**自定义变量**（`setvar:计数+=1`）—— 变量那一套见 [Variable] / [Vars]。
     *
     *  [op] 决定怎么改（赋值 / 相加 / 相减 / 取反），[value] 是符号右边那一段原文：里面可以写
     *  `${其它变量}`，执行时才展开。**变量必须已经存在**：类型在新建那一刻定死，命令不能顺手造
     *  一个出来（那会让「类型不许改」这条约束在运行时被绕过去）。
     */
    data class VarSet(
        val name: String,
        val op: VarOp,
        val value: String = "",
    ) : Action {
        override val token: String = Action.SETVAR_PREFIX + name + op.symbol + value
    }

    companion object {
        // 各 token 的前缀与整串取值 —— **全项目只在这里写**。别处（`Action.parse`、界面层的
        //  图标表 / 文案表 / 清单表、日志脱敏）一律引用这些常量，不许再写字面量：同一个前缀散在
        //  几个文件里时，改一处而漏另一处的表现是「配置读出来是另一档」，而编译器不会提醒。
        //  前缀之外的「入口格标记」（`nav:` / `key:` / `zoom:`）不是动作取值、永不写进配置，
        //  它们归 `core/model/ActionCatalog`（那里是清单层）。

        /** 「无操作」。 */
        const val NONE = "none"

        /** 「跟随默认」的写法 —— 只出现在系统场景块的三个槽位里（见 [Follow]）。 */
        const val FOLLOW = "follow"

        /** 注入一次按键，后接 `KeyEvent.KEYCODE_*` 的数值。 */
        const val KEYEVENT_PREFIX = "keyevent:"

        /** 执行 shell 命令（手写时可省这个前缀，见 [parse] 的兜底）。 */
        const val SHELL_PREFIX = TokenSyntax.SHELL_PREFIX

        /** 发出广播。 */
        const val INTENT_PREFIX = TokenSyntax.INTENT_PREFIX

        /**
         * 发一条通知（`notify:正文`）—— 走宿主应用自己的通知渠道，见 [Notify]。
         *
         *  与「提示」不是一回事：那条是屏幕上闪一下的 toast（`ModuleWire.ACTION_TOAST`），
         *  这条是通知中心里能留着的通知。
         */
        const val NOTIFY_PREFIX = "notify:"

        /**
         * 弹一条流体云（`fluid:正文`）—— 状态栏 / AOD 上那颗胶囊，见 [Fluid]。
         *
         *  与 [NOTIFY_PREFIX] 是两件事：那条进通知中心、能留着；这条几秒就收起来。
         */
        const val FLUID_PREFIX = "fluid:"

        /**
         * `fluid:` 里图标与正文的分隔符：`fluid:<图标 id>|正文`。
         *
         *  选 `|` 而不是 `:`，因为正文自己就常带冒号（`fluid:现在是14:30`），用冒号切会把时间劈开。
         *  没有这个符号 ⇒ 整段都是正文（旧配置照常读，图标走默认那颗）。
         */
        const val FLUID_ICON_SEP = "|"

        /**
         * 弹一条提示（`toast:正文`）—— 屏幕上闪一下就没了，见 [Toast]。
         *
         *  与 [NOTIFY_PREFIX] / [FLUID_PREFIX] 是同一件事（让用户看见一句话）的三个落点：
         *  通知中心里留一条 / 状态栏挂几秒 / 说完就没。这一档**没有图标**（理由见 [Toast]）。
         */
        const val TOAST_PREFIX = "toast:"

        /** 拉起一个界面。 */
        const val APP_PREFIX = "app:"

        /** 用小窗起一个界面。 */
        const val WINDOW_PREFIX = "window:"

        /** 小布快捷指令。 */
        const val SHORTCUT_PREFIX = "shortcut:"

        /**
         * **倒计时**（`timer:<秒>`；只写 `timer:` 就只打开倒计时页）。
         *
         *  带秒数时走标准 `AlarmClock.ACTION_SET_TIMER`（ColorOS 的 `HandleApiActivity` 接它，
         *  那个是导出的）；不带秒数才需要落到那个不导出的页面上。
         */
        const val TIMER_PREFIX = "timer:"

        /** 倒计时的最大秒数 —— 24 小时。再长就不是「倒计时」了，写错一位也不至于等到明年。 */
        const val TIMER_MAX_SECONDS = 24 * 60 * 60

        /**
         * 应用的快捷方式（长按桌面图标那几个）。
         *
         *  与 [SHORTCUT_PREFIX] **只差开头四个字母**，`startsWith` 判定时谁先谁后都行
         *  （`appshortcut:` 不以 `shortcut:` 开头），但两支含义完全不同，别顺手合并。
         */
        const val APP_SHORTCUT_PREFIX = "appshortcut:"

        /** 快捷方式用小窗起 —— 紧跟在 [APP_SHORTCUT_PREFIX] 之后（`appshortcut:w:…`）。 */
        const val WINDOW_MARK = "w:"

        /**
         * 「打开应用」时用**原版启动包裹** —— 紧跟在 [APP_PREFIX] 之后（`app:a:目标`）。
         *
         *  为什么是**标记位**而不是另一个前缀（像 `window:` 那样）：这两档是同一件事（按包名/组件
         *  拉起一个界面）的两种起法，目标是同一串 `包名[/Activity]`、解析、命名、图标全都要复用；
         *  拆成两个前缀就得在两处各写一份「取目标」的推导。与小窗那一档的写法也一致
         *  （[WINDOW_MARK] 就是这么放的）。
         *
         *  `a` 是 animation；与小窗的 `w` 一样只占一个字母，省下的宽度都留给目标。
         */
        const val STOCK_ANIM_MARK = "a:"

        /**
         * 结束一个应用（`proc:stop:[userId@]包名`）—— 见 [Action.Process]。
         *
         *  与「结束应用」那一行**不是同一个东西**：那一行是 `ActionCatalog.APP_CONTROL_STOP`
         *  （进挑应用那一页的关卡，永不写进配置），这一档是**真动作**，可以绑到按键上。
         */
        const val PROCESS_PREFIX = "proc:"

        /**
         * [PROCESS_PREFIX] 之后那一档 —— **只认「结束」**。
         *
         *  原来还有一档 `start:`（按 launcher 入口把应用拉起来）；它与「打开应用」（`app:`）做的是
         *  同一件事，两格并排只会让人以为「启动进程」和「打开应用」有区别，所以撤掉了。
         *  老配置里残留的 `proc:start:` 由 [parseProcess] 按「认不出」处理（落 `None`，不凭空执行）。
         */
        const val STOP_SUFFIX = "stop:"

        /** [PROCESS_FOREGROUND] 的目标那一段 —— 「最前面那个」，不是包名。 */
        const val FOREGROUND_TARGET = "foreground"

        /**
         * 结束**前台**应用（`proc:stop:foreground`）—— 见 [Action.ProcessForeground]。
         *
         *  目标那一段写 `foreground` 而不是包名：包名至少两段（见 [isPackageName]），所以它不会
         *  与任何真应用撞名；而它读起来就是这件事本身，手改配置的人不必去查一张对照表。
         */
        const val PROCESS_FOREGROUND = "$PROCESS_PREFIX$STOP_SUFFIX$FOREGROUND_TARGET"

        /** 切换手电筒。 */
        const val FLASHLIGHT = "flashlight"

        /**
         * 「屏幕截取」的两档动作 —— 入口格 `screenshot:` 只是菜单标记，不写进配置。
         *
         *  **不要把它们改回 `shell:` 写法**：那会把 ColorOS 的 service 命令带进配置与界面，
         *  也让「区域截屏」没有自己的身份。
         */
        const val SCREENSHOT_FULL = "screenshot:full"
        const val SCREENSHOT_AREA = "screenshot:area"

        /** 切响铃档位，后接档位名。 */
        const val RINGER_PREFIX = "ringer:"

        /**
         * 铃声音量（`ringervolume:50` / `+10` / `-10`）—— 与 [RINGER_PREFIX] 是两件事：
         * 那个换「响铃 / 振动 / 静音」模式，这个调铃声那一格的**音量**。
         *
         *  前缀**不能**写成 `ringer:volume`：那会落进 [RINGER_PREFIX] 的分支被当成一个认不出的模式。
         */
        const val RINGER_VOLUME_PREFIX = "ringervolume:"

        /** 弹系统电源菜单。 */
        const val POWER_MENU = "power:menu"

        /** 把前台应用收成小窗（展开档）。 */
        const val ZOOM_MINI = "zoom:mini"

        /** 同上，收起档（前缀与展开档相同，解析时**必须排在它前面**）。 */
        const val ZOOM_MINI_COLLAPSE = "zoom:mini:collapse"

        /** ColorOS 系统能力，后接功能名。 */
        const val OPLUS_PREFIX = "oplus:"

        /** 拉下系统面板，后接面板名。 */
        const val PANEL_PREFIX = "panel:"

        /** 系统开关（`setting:wifi`）—— 与「系统开关」那一格的清单一一对应。 */
        const val SETTING_PREFIX = "setting:"

        /**
         * 调屏幕亮度，后接百分比：`bright:50`（设为 50%）、`bright:+10` / `bright:-10`
         * （在当前值上按量程加减 10 个百分点）。
         */
        const val BRIGHT_PREFIX = "bright:"

        /**
         * 调媒体音量，后接百分比：`volume:50`（设为 50%）、`volume:+10` / `volume:-10`
         * （在当前值上按整条量程加减 10 个百分点）。
         */
        const val VOLUME_PREFIX = "volume:"

        /**
         * 改一个自定义变量（`setvar:<名字><符号><值>`）。
         *
         *  与 [SETTING_PREFIX] 一样是「认不出载荷就不落 shell」的那一类：名字 / 符号解析不出来时
         *  返回 [None]，不把一段看不懂的字交给 shell。
         */
        const val SETVAR_PREFIX = "setvar:"

        /** 系统开关后接「打开」这一档（`setting:wifi:on`）。 */
        const val ON_SUFFIX = ":on"

        /** 系统开关后接「关闭」这一档（`setting:wifi:off`）。 */
        const val OFF_SUFFIX = ":off"

        /**
         * `keyevent:<码>` 的拼法 —— 键码本体在 [KeyId] 一处（一、5），这里只负责拼成 token。
         * 清单里那些按键档位一律走它，不许再把数字写进字符串字面量。
         */
        fun keyToken(keyCode: Int): String = "$KEYEVENT_PREFIX$keyCode"

        /**
         * 解析一个动作字符串。
         *
         *  **必须带支持的前缀**（见 [hasSupportedFormat]）：认不出的写法按 [None] 处理、不执行 ——
         *  不再「默认当 shell」（手写省 `shell:` 那种写法已经取消）。
         *  不兼容 KSU 的按键名写法（`keyevent:KEYCODE_HOME`），只认数值。
         */
        fun parse(raw: String?): Action {
            val text = raw?.trim().orEmpty()
            //  几条**没有参数**的短词（`flashlight` 与时钟那两条）先走一支：见 [parseTiny]。
            //  放在 `return when` 外面是为了不占那个 `when` 的分支配额（它贴着 detekt 上限）。
            parseTiny(text)?.let { return it }
            return when {
                text.isEmpty() || text == NONE -> None

                text == FOLLOW -> Follow

                text.startsWith(KEYEVENT_PREFIX) -> parseKeyEvent(text)

                text.startsWith(SHELL_PREFIX) -> Shell(text.removePrefix(SHELL_PREFIX).trim())

                // 必须排在兜底之前，否则 `cmd:` 会被当成 shell 命令执行
                text.startsWith(Command.PREFIX) -> Custom(text.removePrefix(Command.PREFIX).trim())

                text.startsWith(INTENT_PREFIX) -> Intent(text.removePrefix(INTENT_PREFIX).trim())

                // 发通知（`notify:正文`）：同样必须排在兜底之前，否则会被当成 shell 命令
                text.startsWith(NOTIFY_PREFIX) -> Notify(text.removePrefix(NOTIFY_PREFIX).trim())

                // 流体云（`fluid:正文` / `fluid:<图标 id>|正文`）：同上
                text.startsWith(FLUID_PREFIX) -> parseFluid(text.removePrefix(FLUID_PREFIX))

                // 提示（`toast:正文`）：同上，必须先于兜底
                text.startsWith(TOAST_PREFIX) -> Toast(text.removePrefix(TOAST_PREFIX).trim())

                text.startsWith(APP_PREFIX) -> parseAppToken(text)

                // 必须排在兜底之前，否则 `window:` 会被当成 shell 命令执行
                text.startsWith(WINDOW_PREFIX) -> AppWindow(text.removePrefix(WINDOW_PREFIX).trim())

                // 同理：`appshortcut:` 认不出也得先落在这里，别掉进 shell 兜底
                text.startsWith(APP_SHORTCUT_PREFIX) -> parseAppShortcut(text)

                text.startsWith(SHORTCUT_PREFIX) -> Shortcut(text.removePrefix(SHORTCUT_PREFIX).trim())

                // 进程控制（旧 `proc:start:` / `proc:stop:[userId@]包名`）：认不出就按不支持处理，不落 shell
                text.startsWith(PROCESS_PREFIX) -> parseProcess(text)

                // 必须排在兜底之前，否则 `ringer:` 会被当成 shell 命令执行
                text.startsWith(RINGER_PREFIX) -> Ringer(text.removePrefix(RINGER_PREFIX).trim())

                // 同上：认不出的前缀会落到 shell 兜底
                text == POWER_MENU -> PowerMenu

                // 同上：`zoom:` 也是认不出就落到 shell 兜底的那一类。
                // 两档都是**精确比较**（`zoom:mini` 与 `zoom:mini:collapse` 互不相等），所以这两支
                // 之间**没有顺序要求**；这里真正要守的是它们都排在 `else -> Shell` 兜底之前。
                text == ZOOM_MINI_COLLAPSE -> MiniWindow(collapsed = true)

                text == ZOOM_MINI -> MiniWindow(collapsed = false)

                text.startsWith(OPLUS_PREFIX) -> Oplus(text.removePrefix(OPLUS_PREFIX).trim())

                // 同上：`panel:` 也是认不出就落到 shell 兜底的那一类
                text.startsWith(PANEL_PREFIX) -> Panel(text.removePrefix(PANEL_PREFIX).trim())

                // 系统开关（`setting:<id>` / `setting:<id>:on` / `setting:<id>:off`）：
                //  `id` 认不出时交给执行侧报「没接执行」，不落 shell
                text.startsWith(SETTING_PREFIX) -> parseSetting(text)

                // 屏幕亮度（`bright:50` / `bright:+10`）：百分比认不出就按不支持处理，不落 shell
                text.startsWith(BRIGHT_PREFIX) -> parseBrightness(text)

                // 媒体音量（`volume:50` / `volume:+10`）：与亮度同一套百分比写法
                text.startsWith(VOLUME_PREFIX) -> parseVolume(text)

                // 铃声音量（`ringervolume:50` / `+10`）：与媒体音量同一套写法，写的是 STREAM_RING
                text.startsWith(RINGER_VOLUME_PREFIX) -> parseRingerVolume(text)

                // 自定义变量（`setvar:计数+=1`）：认不出就按不支持处理，不落 shell
                text.startsWith(SETVAR_PREFIX) -> parseVarSet(text)

                // **不再默认按 shell 执行**（原先这里是 `Shell(text)`，手写命令可省 `shell:`）。
                //  现在「命令详情」必须显式带前缀，界面那一栏已经拦住（见 [hasSupportedFormat]）；
                //  这里兜的是手改配置文件 / 老版本存下来的裸写法 —— 静默不执行，只留一行日志。
                //  宁可不跑，也不把一段不知道是什么的字符串交给 shell。
                //  独立成 [unsupported] 是为了让本函数留在 `LongMethod` 之内。
                else -> unsupported(text)
            }
        }

        /**
         * [parse] 的兜底：认不出格式的写法**不执行**，留一行日志便于排查旧配置。
         *
         *  日志里把**后果**也写出来：这条写法在模型里就是 `none`，用户下次在界面上动一下配置、
         *  整份文件被重新序列化时，原文就没了（手改文件是本项目支持过的工作流，所以这行必须说清）。
         *  不做「原样保留」是**有意的**：那要新增一个动作类型，属动作契约变更（AGENTS.md 一、4），
         *  而收益只是保住一条本来就执行不了的写法。
         */
        private fun unsupported(text: String): Action {
            XLog.w(
                "动作解析：这条写法没有支持的前缀，不执行；下次保存会归一成 none：" +
                    //  **脱敏**：这段正文可能是用户粘贴的一整条命令（带令牌 / 密码），日志会随导出包外发
                    XLog.redactCommand(text),
            )
            return None
        }

        /**
         * 这段文本**是不是以支持的格式开头** —— 「命令详情」那一栏的硬性要求。
         *
         *  早先认不出前缀的写法一律按 shell 执行（手写命令可省 `shell:`），「命令格式」那张卡
         *  第一行也就写着「默认为 shell 命令」。现在取消这个默认：命令必须显式带前缀，
         *  否则既不保存、也不执行（用户口径「去掉默认为 shell 和 `cmd:`，对命令详情限制，
         *  必须以支持的格式开头」）。
         *
         *  判据就是 [HANDWRITTEN] 那一份名单 —— **「支持的命令格式」卡上列的那几种**，不是 [parse]
         *  认的全部（`app:` / `timer:` 那些格子选得出来、但不许手写）。加一种格式只改那一处：
         *  闸与卡同时变，不会再出现「能执行但存不进去」或「列表填得进去、闸不认」。
         */
        fun hasSupportedFormat(raw: String?): Boolean {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return false
            //  `none` 也过闸：它是「这一格有值、但什么都不做」，与「还没写」不是一回事
            //  （能不能存另有一道 `isBound` 的判据，见 `singlePayloadBlockedReason`）。
            if (text == NONE) return true
            if (PREFIXES.none { text.startsWith(it) }) return false
            //  **前缀认得、正文还要解析得出来**：`setvar:计数` 少了 `=` 时前缀照样命中，
            //  但 [parse] 会回 [None] —— 那种命令能存进去、点测试什么都不发生，
            //  症状与「没写」一模一样。格式闸在这里就拦下，别等执行时才静默。
            return parse(text).isBound
        }

        /**
         * 前缀后面还有没有正文 —— 「只写了 `shell:`」这种不算内容。
         *
         *  与 [hasSupportedFormat] 分工：那个只回答「前缀认不认得」，这个回答「认得之后还有没有
         *  东西可执行」。**两道一起用**才是「这条命令能不能测」的完整判据：只写前缀的文本
         *  过了格式闸，派下去却是一条空命令 —— 用户看到的是「点了测试、什么都没发生」。
         *
         *  `none` 这类没有前缀的字面量按非空处理：它表达的是「有值但不做」，不是「没写」。
         */
        fun hasBody(raw: String?): Boolean {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return false
            //  认不出前缀的文本按「有正文」处理：它过不了 [hasSupportedFormat] 那道闸，
            //  轮不到这一条来判；这里只负责「前缀认得之后后面还有没有东西」。
            val prefix = prefixOf(text) ?: return true
            return text.removePrefix(prefix).trim().isNotEmpty()
        }

        /**
         * 这段文本开头那个**支持的前缀**（`shell:` / `keyevent:` …）；没有前缀、认不出时返回 `null`。
         *
         *  与 [hasSupportedFormat] 同一份 [HANDWRITTEN]：格式列表点一下要「只换前缀、正文留着」时，
         *  靠它找到该被换掉的那一段 —— 自己再列一遍前缀就会与闸漂移。
         */
        fun prefixOf(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            return PREFIXES.firstOrNull { text.startsWith(it) }
        }

        /**
         * 「支持的命令格式」那一份清单 —— **闸与界面那张卡共用这一份**。
         *
         *  判据只有一条（用户口径）：**只有列在「支持的命令格式」卡上的写法才算手写命令**。
         *  所以这份清单不再与界面各写一遍：`hasSupportedFormat` / `prefixOf` 直接读它，
         *  界面那张卡也从它生成（文案两列取 [HandwrittenFormat.label] / [HandwrittenFormat.desc]）。
         *  加一种格式 = 在这里加一行，闸与卡同时变；两处各写一遍那种漂移不会再发生。
         *
         *  ## 为什么不是 [parse] 认的全部
         *
         *  [parse] 还认 `app:` / `window:` / `appshortcut:` / `ringer:` / `oplus:` / `panel:` /
         *  `setting:` / `bright:` / `volume:` / `ringervolume:` / `setvar:` / `proc:` / `timer:`，
         *  以及 `cmd:` —— 那些是**格子 / 菜单选出来的**动作，载荷是内部 id（`oplus:flash_memory`、
         *  `setting:wifi`、`proc:stop:<包名>`、`timer:300`），手写既记不住也不该记；写错了不会报错，
         *  只会静默不执行。[parse] 必须继续认它们（绑定那几格与已存配置都要能解析出来），
         *  只是「命令详情」这一栏不再接受手写。
         *
         *  **有图形入口的一律不在这一列**（`timer:` 就是这一档）：格子里挑得出来，不代表能手写；
         *  想让它也能当单条命令的正文，就得先给它一行卡片（= 改这一份清单），没有第二条路。
         *
         *  ## 加新格式时要一并检查 [Action.usesRoot]
         *
         *  那份判据（「以 root 执行」那个开关该不该出现）就建在这张名单上：它的结论是
         *  「自定义命令只可能是这几种，其中只有 `shell:` 经过 shell」。**往这里加一个内部会起
         *  shell 的前缀**（`proc:` 那种）时，那一支必须跟着扩 —— 否则新前缀的命令既不会显示那个
         *  开关、也不会把 `root` 落盘，用户没法控制它到底以谁的身份跑。
         */
        val HANDWRITTEN: List<HandwrittenFormat> =
            listOf(
                HandwrittenFormat(SHELL_PREFIX, Strings.COMMAND_FORMAT_SHELL, Strings.COMMAND_FORMAT_SHELL_DESC),
                HandwrittenFormat(KEYEVENT_PREFIX, Strings.COMMAND_FORMAT_KEYEVENT, Strings.COMMAND_FORMAT_KEYEVENT_DESC),
                HandwrittenFormat(INTENT_PREFIX, Strings.COMMAND_FORMAT_INTENT, Strings.COMMAND_FORMAT_INTENT_DESC),
                HandwrittenFormat(NOTIFY_PREFIX, Strings.COMMAND_FORMAT_NOTIFY, Strings.COMMAND_FORMAT_NOTIFY_DESC),
                HandwrittenFormat(FLUID_PREFIX, Strings.COMMAND_FORMAT_FLUID, Strings.COMMAND_FORMAT_FLUID_DESC),
                HandwrittenFormat(TOAST_PREFIX, Strings.COMMAND_FORMAT_TOAST, Strings.COMMAND_FORMAT_TOAST_DESC),
                HandwrittenFormat(SHORTCUT_PREFIX, Strings.COMMAND_FORMAT_SHORTCUT, Strings.COMMAND_FORMAT_SHORTCUT_DESC),
            )

        /** 手写格式的前缀 —— [hasSupportedFormat] / [prefixOf] 的唯一依据（名单见 [HANDWRITTEN]）。 */
        private val PREFIXES: List<String> = HANDWRITTEN.map { it.prefix }

        /**
         * 这段字能不能当**包名**用 —— 至少两段、每段字母开头、只含标识符字符。
         *
         *  只挡两类东西：`ps` 里那些不是应用的进程名（`/system/bin/…`、`init`），
         *  以及**拼进 shell 之前**那道注入校验（`proc:` 与进程控制页共用这一把尺子）。
         */
        fun isPackageName(text: String): Boolean = PACKAGE_NAME.matches(text)

        /** 见 [isPackageName]。 */
        private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

        /**
         * `setting:<id>[:on|:off]` 那一支 —— 与 [parseKeyEvent] 同一个理由（[parse] 贴着长度上限）。
         *
         *  后缀只在**最后一段**上认：`id` 里不带冒号，所以认不出后缀时整段原样当 id
         *  （老配置与将来新增的 id 都不会被这条规则伤到）。
         */
        private fun parseSetting(text: String): Action {
            val body = text.removePrefix(SETTING_PREFIX).trim()
            val cut = body.lastIndexOf(':')
            if (cut < 0) return Setting(body)
            val id = body.substring(0, cut).trim()
            return when (body.substring(cut + 1).trim()) {
                "on" -> Setting(id, on = true)
                "off" -> Setting(id, on = false)
                else -> Setting(body)
            }
        }

        /**
         * `setvar:<名字><符号><值>` 那一支 —— 与 [parseSetting] 同一个理由（[parse] 贴着长度上限）。
         *
         *  名字 / 符号 / 值任何一段认不出都按 [None] 处理（不执行、留一行日志）：这是「写配置」的
         *  动作，猜错的后果比不执行大。
         */
        private fun parseVarSet(text: String): Action {
            val body = text.removePrefix(SETVAR_PREFIX).trim()
            val (name, op, value) =
                VarOp.split(body) ?: run {
                    //  **只记脱敏后的形状**：这段正文是「名字 + 值」，值可能就是用户存的密码
                    XLog.w("动作 setvar: 的写法认不出（按 none 处理）：${XLog.redactCommand(text)}")
                    return None
                }
            //  名字要在**建的时候**就合法（见 `VariableName`）：这里只是提前挡一道，
            //  真正「有没有这一颗」由执行侧的变量表判
            if (VariableName.normalize(name) == null) {
                //  名字是判据（要照着改），**值不记** —— `VarOp` 已经切出了三段，只打前两段
                XLog.w("动作 setvar: 的变量名不合法（按 none 处理）：$name${op.symbol}")
                return None
            }
            return VarSet(name, op, value)
        }

        /**
         * 几条**没有参数**（或参数可省）的短词 —— `flashlight`、`timer:<秒>`。
         *
         *  **从 [parse] 的 `when` 里挪出来的**：那个 `when` 贴着 detekt 的
         *  `CyclomaticComplexMethod` 上限（每加一格分支 +1，连 `||` 也算），再添几条当场压线。
         *  这几条本来就同属一类（写不写载荷都成立），合一支正好。
         *
         *  不认识返回 `null`，交回 [parse] 的 `when` 继续按别的规则认。
         *  放在 `when` 之前跑，天然满足「排在 shell 兜底之前」那条要求。
         */
        private fun parseTiny(text: String): Action? =
            when {
                text == FLASHLIGHT -> Flashlight
                text == SCREENSHOT_FULL -> Screenshot(area = false)
                text == SCREENSHOT_AREA -> Screenshot(area = true)
                text.startsWith(TIMER_PREFIX) -> parseTimer(text)
                else -> null
            }

        /**
         * `timer:<秒>` 那一支 —— 与 [parseSetting] 同一个理由（[parse] 贴着长度上限）。
         *
         *  什么都不写 = [Timer] 的 `seconds` 为空（只打开倒计时页）；写了但不是正整数、
         *  或超过 [TIMER_MAX_SECONDS]，按「认不出」处理（[None]，不执行、留一行日志）——
         *  这是「起一个计时」的动作，猜错的后果（起一个时长离谱的倒计时）比不执行大。
         */
        private fun parseTimer(text: String): Action {
            val body = text.removePrefix(TIMER_PREFIX).trim()
            if (body.isEmpty()) return Timer(null)
            val seconds = body.toIntOrNull()
            if (seconds == null || seconds <= 0) {
                XLog.w("动作 timer: 的秒数认不出（按 none 处理）：${XLog.redactToken(text)}")
                return None
            }
            //  **超上限按「认不出」处理**（与本函数 KDoc 同一条）：以前静默夹到 24h，
            //  于是 `timer:999999` 会变成「悄悄起了一个 24 小时计时」—— 猜错的代价比不执行大。
            if (seconds > TIMER_MAX_SECONDS) {
                XLog.w("动作 timer: 的秒数超过上限 $TIMER_MAX_SECONDS（按 none 处理）：${XLog.redactToken(text)}")
                return None
            }
            return Timer(seconds)
        }

        /**
         * `keyevent:<码>` 那一支 —— 与 [parseAppShortcut] 拆出来的理由相同（[parse] 贴着长度上限）。
         */
        private fun parseKeyEvent(text: String): Action {
            val body = text.removePrefix(KEYEVENT_PREFIX).trim()
            if (body.isEmpty()) return None
            val code = body.toIntOrNull()
            return when {
                code == null -> {
                    XLog.w("动作 keyevent: 的按键无法识别（按 none 处理）：${XLog.redactToken(text)}")
                    None
                }

                //  侧键那一族码（735 / 780 / 781 / 782）**不许注入**：拦截器按
                //  `acceptedKeyCodes` 认领它们，注入出去会再走一遍这条路径 ⇒ 自己触发自己，
                //  而且是**在 system_server 里**每 ~100ms 一轮的自持循环（`isSynthetic` 那道
                //  放行判据只认 `INJECTABLE_CODES`，这几个码不在表里）。
                //  别的码（含音量 / 电源 / 媒体）照旧放行：它们注入的那一下由 `isSynthetic` 认出来。
                //  族码（压感拍照键那类）同样是模块认领的码 —— 漏了这一条，写 `keyevent:767`
                //  绑给那颗键就是自持循环。
                //  「认不认这个码」只有 [KeyId.claimsBuiltin] 一份答案：注入前复核
                //  （`ActionRunner.claimedByModule`）问的是同一句，两处各摊一遍就会漂。
                KeyId.claimsBuiltin(code) || RomKeyFamilies.isFamilyCode(code) -> {
                    XLog.w("动作 keyevent:$code 是模块自己认领的键码（会自持循环，按 none 处理）：${XLog.redactToken(text)}")
                    None
                }

                else -> {
                    KeyEvent(code)
                }
            }
        }

        /**
         * `appshortcut:包名/快捷方式id` 那一支。
         *
         *  写法与 [AppShortcut] 的 token 同源：`AppTarget.format("包名/id", userId)` ——
         *  用户前缀按 `AppTarget` 的口径剥。老配置里可能还跟在 `|名字` 后面（那时名字是塞在
         *  token 里的），`withoutUser` 会一并剥掉，所以那些值照读。
         *
         *  缺包名或 id 的一律按「认不出」处理（[None]），不猜。
         */
        private fun parseAppShortcut(text: String): Action {
            val raw = text.removePrefix(APP_SHORTCUT_PREFIX).trim()
            val window = raw.startsWith(WINDOW_MARK)
            val body = if (window) raw.removePrefix(WINDOW_MARK) else raw
            val plain = AppTarget.withoutUser(body)
            val pkg = plain.substringBefore('/')
            //  id 那一段是转义过的（见 `shortcutIdEscape`）：`/` 与 `|` 由 `%2F` / `%7C` 表示，
            //  不转义时 id 里带这两种字符的快捷方式绑上一次就再也读不回来。
            val id = shortcutIdUnescape(plain.substringAfter('/', ""))
            if (pkg.isEmpty() || id.isEmpty()) {
                if (plain.isNotEmpty()) {
                    XLog.w("动作 appshortcut: 缺包名或快捷方式 id（按 none 处理）：${XLog.redactToken(text)}")
                }
                return None
            }
            return AppShortcut(pkg, id, AppTarget.userId(body), window)
        }
    }
}

/**
 * 「支持的命令格式」里的一行 —— 前缀 + 两列文案的字典键。
 *
 *  它只带**文案的键**、不带译好的字：模型层不认语言，界面那一层拿到键再 `I18n.get`。
 *  清单本体在 [Action.HANDWRITTEN]，那一份同时是 `hasSupportedFormat` 的判据 ——
 *  闸与卡读同一份，这是这张类型存在的全部理由（见那边的注释）。
 *
 *  @param prefix 写法开头那一段（`shell:` 这种，带冒号）
 *  @param label 左列「写法」那一行的字典键
 *  @param desc 右列「它干什么」那一行的字典键
 */
data class HandwrittenFormat(
    val prefix: String,
    val label: String,
    val desc: String,
)

/**
 * `<前缀>[+|-]<百分比>` 拆成「符号 + 数值」；认不出（空 / 不是数字 / 不在 `0..100`）返回 `null`。
 *
 *  亮度与音量两族共用这一处：同一段解析抄两遍，改一处漏一处是迟早的事。
 *  放在文件级而不是 [Action.Companion] 里：它不碰任何 token 取值，只是纯字符串拆分，
 *  塞进那个伴生对象只会让它的函数数一路涨（见 `config/detekt` 的 `TooManyFunctions`）。
 */
private fun splitPercent(
    text: String,
    prefix: String,
): Pair<Char, Int>? {
    val body = text.removePrefix(prefix).trim()
    if (body.isEmpty()) return null
    val sign = body.first()
    val rest = if (sign == '+' || sign == '-') body.substring(1) else body
    val percent = rest.trim().toIntOrNull() ?: return null
    return if (percent in 0..100) sign to percent else null
}

/**
 * `proc:stop:<包名>` 那一支 —— 与 [parseBrightness] 同一个理由
 * （[Action.parse] 贴着长度上限，所以摊到文件级）。
 *
 *  认不出包名/用户、或档位不是 `stop:`（包括老配置里的 `start:`）都按 `None` 处理：包名会被拼进
 *  shell（`am force-stop <包名>`），猜错就是把一段看不懂的东西交给 root shell。
 *
 *  唯一的例外是整串等于 [Action.PROCESS_FOREGROUND]（`proc:stop:foreground`）：那一档的目标
 *  不是包名，而是「按下那一刻最前面的应用」，所以不走包名校验。
 */
private fun parseProcess(text: String): Action {
    //  「结束前台应用」整串是一个固定写法，目标那一段不是包名 —— 必须先认掉，否则会掉进下面
    //  「包名不像包名」那一支（`foreground` 只有一段，`isPackageName` 判不过）。
    if (text == Action.PROCESS_FOREGROUND) return Action.ProcessForeground
    val body = text.removePrefix(Action.PROCESS_PREFIX).trim()
    if (!body.startsWith(Action.STOP_SUFFIX)) {
        XLog.w("动作 proc: 的档位认不出（只认 stop:，按 none 处理）：${XLog.redactToken(text)}")
        return Action.None
    }
    val target = body.removePrefix(Action.STOP_SUFFIX).trim()
    //  包动作只认「可选的用户前缀 + 包名」，不接受组件 / 显示名后缀；先拦住分隔符，
    //  免得 AppTarget 把 `/Activity` 或老 `|名字` 悄悄剥掉后只剩一个看似合法的包名。
    val pkg = AppTarget.pkg(target)
    if ('/' in target || '|' in target || !Action.isPackageName(pkg)) {
        XLog.w("动作 proc: 的包名不像包名（按 none 处理）：${XLog.redactToken(text)}")
        return Action.None
    }
    return Action.Process(pkg, AppTarget.userId(target))
}

/**
 * `bright:<百分比>` / `bright:+<百分比>` / `bright:-<百分比>` 那一支 —— 与 [parseSetting]
 * 同一个理由（[parse] 贴着长度上限）。
 *
 *  百分比只收 `0..100` 的整数：这是**人写的**一档，超出量程的写法（`bright:300`）几乎都是
 *  笔误，按「认不出」处理比悄悄夹到 100 更像话。加减档的符号就是前缀后面那一个字符，
 *  其余一律当绝对档。
 */
private fun parseBrightness(text: String): Action {
    val (sign, percent) =
        splitPercent(text, Action.BRIGHT_PREFIX) ?: run {
            XLog.w("动作 bright: 的百分比认不出（按 none 处理）：${XLog.redactToken(text)}")
            return Action.None
        }
    return when (sign) {
        '+' -> Action.Brightness(Action.Brightness.Mode.ADD, percent)
        '-' -> Action.Brightness(Action.Brightness.Mode.SUB, percent)
        else -> Action.Brightness(Action.Brightness.Mode.FIX, percent)
    }
}

/**
 * `volume:<百分比>` / `volume:+<百分比>` / `volume:-<百分比>` 那一支 —— 写法与
 * [parseBrightness] 完全一致，拆法共用 [splitPercent]。
 */
private fun parseVolume(text: String): Action {
    val (sign, percent) =
        splitPercent(text, Action.VOLUME_PREFIX) ?: run {
            XLog.w("动作 volume: 的百分比认不出（按 none 处理）：${XLog.redactToken(text)}")
            return Action.None
        }
    return when (sign) {
        '+' -> Action.Volume(Action.Volume.Mode.ADD, percent)
        '-' -> Action.Volume(Action.Volume.Mode.SUB, percent)
        else -> Action.Volume(Action.Volume.Mode.FIX, percent)
    }
}

/**
 * `ringervolume:<百分比>` / `+` / `-` 那一支 —— 与 [parseVolume] 同构，只是写的是铃声流。
 */
private fun parseRingerVolume(text: String): Action {
    val (sign, percent) =
        splitPercent(text, Action.RINGER_VOLUME_PREFIX) ?: run {
            XLog.w("动作 ringervolume: 的百分比认不出（按 none 处理）：${XLog.redactToken(text)}")
            return Action.None
        }
    return when (sign) {
        '+' -> Action.RingerVolume(Action.Volume.Mode.ADD, percent)
        '-' -> Action.RingerVolume(Action.Volume.Mode.SUB, percent)
        else -> Action.RingerVolume(Action.Volume.Mode.FIX, percent)
    }
}

/**
 * `fluid:<图标 id>|正文` → [Action.Fluid]。
 *
 *  分隔符用 [Action.FLUID_ICON_SEP]（`|`）而不是冒号：正文自己常带冒号（`fluid:现在是14:30`），
 *  用冒号切会把时间劈成两半。没有分隔符 ⇒ 整段都是正文、图标留空（旧配置就长这样）。
 *
 *  分隔符前那一段**只认小写字母 / 数字 / 连字符**：认不出（比如正文里本身带一个 `|`）就把整段
 *  当正文 —— 宁可少切一刀，也不把用户的字吃掉一截。
 *
 *  写成**顶层**函数而不是 `Companion` 的成员：那个伴生对象已经顶着 detekt 的函数数阈值。
 */
private fun parseFluid(text: String): Action.Fluid = Action.Fluid.parse(text)

/**
 * `app:目标` / `app:a:目标` 那一支 —— `Action.parse` 的一个分支。
 *
 *  写法与 [Action.App] 的 token 同源：[Action.STOCK_ANIM_MARK] 是夹在前缀与目标之间的标记位，
 *  目标本体**不含**这个标记 —— `AppTarget.pkg`、命名、图标、同一性判据那一整套才不用各认一遍。
 *
 *  目标为空（`app:` 后面什么都没有、或只有那个标记）按「认不出」处理（[Action.None]）：
 *  与 `parseAppShortcut` 同一条口径，不猜。
 *
 *  写成**顶层**函数而不是 `Companion` 的成员：那个伴生对象已经顶着 detekt 的函数数阈值
 *  （`TooManyFunctions`），而它只吃一个字符串、不碰任何状态。
 */
private fun parseAppToken(text: String): Action {
    val raw = text.removePrefix(Action.APP_PREFIX).trim()
    val stockAnim = raw.startsWith(Action.STOCK_ANIM_MARK)
    val body = if (stockAnim) raw.removePrefix(Action.STOCK_ANIM_MARK).trim() else raw
    if (body.isEmpty()) {
        if (raw.isNotEmpty()) XLog.w("动作 app: 缺目标（按 none 处理）：${XLog.redactToken(text)}")
        return Action.None
    }
    return Action.App(body, stockAnim)
}

// 「某条动作在配置里被哪些地方引用」这一件事 —— 目前只有一处要用：移除一条常用命令。
//
//  **为什么不写进 `Config.kt`**：那边已经过千行（见 `tools/ratchet.txt`），而这几支纯是
//  「逐档过一遍」的机械映射，塞回去只会让那个文件更难读。

/**
 * 把 [token] 这条动作从**这份配置里所有引用它的地方**清掉，换成「无操作」（[Action.None]）。
 *
 * ## 为什么移除常用命令要顺手清引用
 *
 *  常用命令只是**指向一条动作的指针**（`cmd:common.*`）。清单里删掉它之后那个 token 就再也念不出
 *  名字：绑着它的按键照样按那串字执行，而界面上那一格只会写一串 `cmd:common.wechat_scan`。
 *  用户按的是「移除」，期待的是「这一条不再存在」—— 留着比清掉更让人困惑。
 *
 * ## 为什么清成「无操作」而不是把那一格从绑定里抹掉
 *
 *  槽位是各自的：清空一档不影响同一颗键的其它档，也不需要判断「这颗键还剩不剩东西」——
 *  清完什么都不剩的键本来就等于没配。多击那张表里被清成「无操作」的那一格**从表里删掉**，
 *  与 `KeyConfig.withAction` 的写侧同一个口径（那边写成无操作时也是删格，不存一条 `none`）。
 *
 * ## 清哪些地方
 *
 *  单键的每一档（含两个松手槽）、多击表、场景块（含它自己的两个松手槽），以及**组合键**那一族
 *  —— 它们都能绑 `cmd:` 那一族的动作，漏掉一处就是「移除之后那颗键还在悄悄执行它」。
 *
 *  **只清这份配置里的绑定**：命令库里的命令正文不引用别的命令（见 `CommandLibrary` 的说明），
 *  这一层没有别的引用点。
 */
fun Config.withoutAction(token: String): Config =
    copy(
        keys = keys.mapValues { (_, key) -> key.withoutAction(token) },
        combos = combos.map { it.withoutAction(token) },
    )

/** 这一条若就是 [token]，换成「无操作」；其余原样。 */
private fun Action.without(token: String): Action = if (this.token == token) Action.None else this

/** 这颗键的每一档（清单见 [Config.withoutAction]）。 */
private fun KeyConfig.withoutAction(token: String): KeyConfig =
    copy(
        single = single.without(token),
        double = double.without(token),
        long = long.without(token),
        longRelease = longRelease.without(token),
        clickThenLong = clickThenLong.without(token),
        clickThenLongRelease = clickThenLongRelease.without(token),
        doubleThenLong = doubleThenLong.without(token),
        doubleThenLongRelease = doubleThenLongRelease.without(token),
        tripleThenLong = tripleThenLong.without(token),
        tripleThenLongRelease = tripleThenLongRelease.without(token),
        extraClicks =
            extraClicks
                .mapValues { (_, action) -> action.without(token) }
                .filterNot { (_, action) -> action is Action.None },
        scenes = scenes.map { it.withoutAction(token) },
    )

/** 一块场景：档位表 + 它自己的两个松手槽（`release` / `chainRelease`）。 */
private fun SceneRule.withoutAction(token: String): SceneRule =
    copy(
        actions = actions.mapValues { (_, action) -> action.without(token) },
        release = release.without(token),
        chainRelease = chainRelease.without(token),
    )

/** 一组组合键：只有短按 / 长按两档，外加松手槽与它自己的场景表。 */
private fun ComboKey.withoutAction(token: String): ComboKey =
    copy(
        single = single.without(token),
        long = long.without(token),
        longRelease = longRelease.without(token),
        memberDouble = memberDouble.without(token),
        memberClicks = memberClicks.mapValues { (_, action) -> action.without(token) },
        memberClickThenLong = memberClickThenLong.without(token),
        memberClickThenLongRelease = memberClickThenLongRelease.without(token),
        memberDoubleThenLong = memberDoubleThenLong.without(token),
        memberDoubleThenLongRelease = memberDoubleThenLongRelease.without(token),
        memberTripleThenLong = memberTripleThenLong.without(token),
        memberTripleThenLongRelease = memberTripleThenLongRelease.without(token),
        scenes = scenes.map { it.withoutAction(token) },
    )
