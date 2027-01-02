package com.lookie.opluskey.core.rom

import android.content.Intent
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Gesture
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.model.KsuCompat

/**
 * **一档 ROM 的适配事实** —— 内置命令的落点 + 反射面（ColorOS 私有类名 / 方法名 / 字段名）。
 *
 * 一版 ROM 一个 [Profile]，适配新版本 / 新机型时**只加一个条目**。表在 [PROFILES]，选档按
 * [DeviceSupport.currentRomSeries]（`17.0.0` 这种，与适配清单同一个口径、同一个输入）。
 *
 * ## 为什么按 ROM 系列分档，不按机型
 *
 * 这些名字由 ROM 决定（同一版 ROM 在不同机型上相同），机型只在适配闸里起作用。
 *
 * ## 加一档要做什么
 *
 * 1. 在 [PROFILES] 里加一个 [Profile]：`romSeries` + `label` + `verified` + [Profile.builtIns] +
 *    [Profile.reflection]，**逐项填满**（少填的项 = 那一处反射落空、记 `w` 后跳过）；
 * 2. 在 [DeviceSupport.ADAPTED] 里加这一版 ROM 那一行（那道闸管「能不能注入」，与本表各管一件事）；
 * 3. 真机验一遍：接管点、内置命令落点、反射面各验一轮。
 *
 * 第 1、2 步是「加表」，第 3 步本来就免不掉。
 *
 * ## 没验过的 ROM 照「基准实现」跑
 *
 * [PROFILES] 末尾那一档就是**基准实现**：本机 ROM 不在表里时，落点与反射面都照它试，各打一行 `w`
 * 说清「现在照哪一档跑」。这条路上**不拦、不灰** —— 起不来由执行侧收尾（toast 一句「这次没执行成功」），
 * 反射落空则逐处记 `w` 后跳过（与接管点候选同一条降级纪律）。
 * 验过一版新 ROM 之后再往 [PROFILES] 里加一档，把那一版的落点与反射面钉住。
 *
 * ## 接管点候选不在这张表里
 *
 * Hook 面的候选类名 / 方法名写在 `bridge/Framework.kt` 的候选表里（一、7 要求），那边**也是按
 * `romSeries` 分档的**（见它的 `HookSet`）。所以「适配一版新 ROM」要碰的表一共**两张**：
 * 本文件（执行落点 + 反射面）与 `bridge/Framework.kt`（接管点候选），两张都用同一个 ROM 键。
 */
object RomProfile {
    /**
     * 一个内置命令的调用落点。
     *
     * @param owner 场景表里的 `scene_owner`
     * @param service 场景表里的 `click_action_info`（完整类名）
     * @param action 该服务在清单里声明的 action；`null` = 只按组件起
     * @param extras 除 action 外还要带的 extra（`Int` / `String`）
     * @param foreground 目标在清单里声明了 special-use 前台类型 —— 决定先试哪种起法
     * @param activity 目标是**界面**（场景表 `*_action_type=activity`）—— 用 `startActivity` 起
     * @param message Messenger 绑定型服务要发的 `Message.what`（1=单击 / 2=长按）；
     *   `null` = 走 `startService`。这类服务没有 `onStartCommand`，起服务对它们是空操作
     *
     *  参数多正是「一个落点要说清的那些事」：拆成几个小类只会让「加一档」从「填一个条目」
     *  变成「改好几处」，正是本文件要消灭的东西（`LongParameterList` 因此就地抑制）。
     */
    class BuiltIn(
        val owner: String,
        val service: String,
        val action: String? = null,
        val extras: Map<String, Any> = emptyMap(),
        val foreground: Boolean = false,
        val activity: Boolean = false,
        val message: Int? = null,
        /**
         * 这一档的**绑定式**起停通道（[AidlControl]，此刻只有录音那一族用）。
         *
         *  非空时执行侧先问一次真实状态再决定这一下怎么动：`TOGGLE` 在录就停、没录才继续往下走
         *  那些起法；`START` 在录就什么都不做；`STOP` 没在录就什么都不做。为什么非要有这一层：
         *  录音机那条意图**自己就是开关**（「只开始」直接发它等于把在录的停掉），而「没有采集的
         *  停止」会让它把收尾流程走一遍（真机上是凭空一张录音的流体云）。
         */
        val aidl: AidlControl? = null,
        /**
         * 「再点一次要关」那一档的**停止广播** —— 非空时这一档是**开关**，不是一次性的动作。
         *
         *  宿主没有 `MANAGE_MEDIA_PROJECTION`，查不到系统那边有没有投影会话，所以「现在是开还是关」
         *  只能自己记账（见 `AppLauncher` 里的进程内状态）：起过一次、没发过停止 ⇒ 下一次按是关。
         *  用户自己从通知里停掉时这本账会落后一步 —— 那时按一下先发一条停止广播（空转），
         *  再按一下才重新开始。
         */
        val stopAction: String? = null,
        /**
         * 「只停」那一档：这一条 feature 唯一要做的事，是把 [service] 那条**已经起着的**服务停掉。
         *
         *  与 [stopAction] 不是一回事：广播是对方自己留的出口，停不停由它决定（翻译那条广播真机
         *  发出去 `result=0`、胶囊照旧）；这一档走 `Context.stopService`，服务直接销毁 ——
         *  真机验过：停完之后 `ScreenTranslationToolCapsule` / `ScreenTranslationFullImageHolder`
         *  两扇窗一起消失。
         *
         *  能不能停看**目标服务声明的权限调用方有没有**：翻译那条要求
         *  `com.oplus.permission.safe.AI_APP`，宿主持有；`shell`（uid 2000）没有，`am stop-service`
         *  会直接报 `Permission Denial`（真机日志）。
         */
        val stop: Boolean = false,
        /**
         * 「只在锁屏上带」的 extra —— 起这一档时若停在安全锁屏上才并进 Intent（见 [NAME_CAMERA]）。
         *
         *  与 [extras] 分开的理由：相机那两个来源标记说的是「这一屏是从锁屏进来的」，它据此收界面。
         *  解锁状态下按同一颗键就是一次普通启动，不能这么说 —— 那不叫降级，叫说谎。
         */
        val keyguardExtras: Map<String, Any> = emptyMap(),
        /**
         * 起这一档之前先把屏幕点亮（`false` = 不动屏幕状态）。
         *
         *  只给「让用户当场看见」的那两档（[NAME_CAMERA] / [NAME_CALCULATOR]）：侧键在**熄屏**时
         *  也照常被拦住，而 `startActivity` 本身不会点亮屏幕 —— 不补这一下，界面在熄屏上起来了，
         *  用户看到的仍是黑屏。录屏那一档不用它：按它不是为了看那一屏。
         */
        val wakeScreen: Boolean = false,
        /**
         * 起**界面**时额外挂的 `Intent` flag（服务型目标不读它）。
         *
         *  只登记「与系统自己起法不同就能看出差别」的那几位，例如 [NAME_CAMERA] / [NAME_CALCULATOR]
         *  要的 `FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS`（从锁屏打开的那一屏不进最近任务）。
         *  `FLAG_ACTIVITY_NEW_TASK` **不写在这里**：界面型目标由执行侧统一挂（非 Activity 的
         *  Context 起界面必须带），写进表里会让人以为哪几档不用带。
         */
        val flags: Int = 0,
        /**
         * 同一能力在**别的代 / 别的包**上的落点 —— 主落点在本机解析不到时顺着这条链往下退。
         *
         *  为什么需要它：ColorOS 把一批能力搬过家（`voice_memory` 17 在 `com.oplus.aimemory`，
         *  16 在 `com.oplus.gleanerservice`，再往下还有 `com.coloros.colordirectservice`），
         *  但**旧代机器一样能用**，只是宿主包不同。落点表按 `romSeries` 分档要求「每一版都验过」，
         *  而这类「同一份实现换了宿主包」的迁移不该逼着给每个旧版本各开一档 —— 让执行侧
         *  **按包解析挑一个**更省事。
         *
         *  **可以串成链**：执行侧（`AppLauncher.pickLanding`）会一级一级 `resolves`，直到命中；
         *  一串都没命中也照主落点试，由起法那边报失败（日志里能看到整条候选链）。
         *  链尾允许是**降级落点**（例如「打开对应 App」），但那要在注释里写明「这一档已经做不到原本的事」。
         *
         *  只用于「同一能力、同一套 extras」的代际改名；载荷不同的落点不要塞在这里。
         */
        val fallback: BuiltIn? = null,
    )

    /**
     * 一档能力的**绑定式起停通道**（此刻只有录音）。
     *
     * ## 为什么录音必须是 AIDL
     *
     *  录音机**没有任何「停止录音」的广播**（全 dex 跟录音有关的 action 只有三条 `START_*`）；
     *  唯一的外部停止 / 查状态通道是导出服务 `RecordStateService` 上的
     *  `ISoundRecordInterface`（`queryStatus` / `stopRecord` / `pauseRecord` / `resumeRecord`）。
     *  服务本身与每个事务都要求 `oplus.permission.OPLUS_COMPONENT_SAFE`（宿主持有）。
     *  取证与事务号见 `docs/device/actions/capture.md` 十七之七。
     *
     * ## 为什么只记名字与事务号
     *
     *  与 [Reflection] 同一条纪律：那个 AIDL 的 Stub / Parcelable 都在录音机自己的包路径下，
     *  直接引用就是跨包类型依赖。这里只留描述符 + 事务号，执行侧自己拼 `Parcel`
     *  （`IBinder.transact`），不碰目标类的任何类型。
     *
     * @param service 导出服务的类名（与 [BuiltIn.owner] 拼成组件）
     * @param descriptor 写进 Parcel 的接口描述符（服务端 `Parcel.enforceInterface` 用它）
     * @param queryTransact `queryStatus` 的事务号（回包：存在位 + 4 个 int，首个是当前状态）
     * @param stopTransact `stopRecord` 的事务号
     * @param busyStates `queryStatus` 回包里哪几个取值算「正在录」（含暂停档）
     * @param mode 这一档按下去该怎么动 —— 三档只在这一点上不同
     */
    class AidlControl(
        val service: String,
        val descriptor: String,
        val queryTransact: Int,
        val stopTransact: Int,
        val busyStates: Set<Int>,
        val mode: Mode,
    ) {
        /** 「切换 / 只开始 / 只结束」——三档共用一个通道，差别只在这一位。 */
        enum class Mode {
            /** 在录就停，没录就起（老配置里那条 `oplus:recording`）。 */
            TOGGLE,

            /** 只开始：在录就什么都不做。 */
            START,

            /** 只结束：在录就停；没在录什么都不做（那一下会让录音机走一遍收尾，真机上会弹出流体云）。 */
            STOP,
        }
    }

    /**
     * 一档 ROM 的**反射面** —— 注入侧与宿主侧按名字反射时要用的那些名字。
     *
     * 全部是**字符串**（不引用宿主框架的类型，一、1）：类名 / 方法名 / 字段名 / 枚举值。
     * 默认值一律为空串 —— 漏填的那一项查找必然落空、记 `w` 后跳过，**不会**悄悄用上一档的名字
     * （那是「本机用着别版的类名」，比明确失败更难查）。
     */
    class Reflection(
        /**
         * `OplusActivityManager` —— `startZoomWindow` 等接口挂它。
         *
         *  下面到 [resizeModeField] 为止是**宿主进程侧**用的那一组（ColorOS 自己的小窗 AIDL 门面）。
         */
        val zoomManager: String = "",
        /** `OplusActivityTaskManager` —— 「原地收成小窗」那一支挂它，**不在** `zoomManager` 上。 */
        val zoomTaskManager: String = "",
        /** `OplusZoomWindowManager` —— 判「这个应用支不支持小窗」与取 `zoomRect`。 */
        val zoomSupportManager: String = "",
        /** 取当前小窗状态（→ `OplusZoomWindowInfo`）。 */
        val zoomStateMethod: String = "",
        /** `OplusZoomWindowInfo` 上那个**屏幕矩形**字段（乘过 scale 的，不是 `appBounds`）。 */
        val zoomStateRectField: String = "",
        /** 判支持性的方法名。 */
        val zoomSupportMethod: String = "",
        /** 起小窗的方法名。 */
        val zoomStartMethod: String = "",
        /** 「原地收成小窗」的方法名。 */
        val zoomRecentsMethod: String = "",
        /** 上面那个方法的形参个数。 */
        val zoomRecentsArgs: Int = 0,
        /** 取各屏前台应用信息的方法名（→ `List<OplusAppInfo>`）。 */
        val zoomTopAppInfosMethod: String = "",
        /** `ActivityInfo` 上的尺寸可调性字段（编译期 stub 里没有，只能按名字读）。 */
        val resizeModeField: String = "",
        /**
         * `com.oplus.flexiblewindow.FlexibleWindowManager` —— 应用侧「全屏 ↔ 小窗」切换的门面
         * （计算器首页那颗按钮走的就是它）。
         */
        val flexibleAppManager: String = "",
        /** 上面那支的切换方法名（`toggleFlexibleWindow(Activity, int, boolean, boolean)`）。 */
        val flexibleToggleMethod: String = "",
        /** 通知既有柔性任务事件的方法名（`notifyFlexibleTaskEvent(int, int, Bundle)`）。 */
        val flexibleNotifyMethod: String = "",
        /**
         * 小窗服务门面。
         *
         *  下面到 [reasonMiniAnim] 为止是**注入侧**（system_server）用的那一组。
         */
        val flexibleWindowService: String = "",
        /** 取 `FlexibleTaskController` 的方法名。 */
        val flexibleControllerGetter: String = "",
        /** 「全屏 → 小窗」原生动画的方法名。 */
        val miniAnimMethod: String = "",
        /** 首选动画入口（无 `isInTransition` 过滤）。 */
        val springAnimMethod: String = "",
        /** 动画回调类名。 */
        val animCallbackClass: String = "",
        /** 动画参数对象的 Builder 类名。 */
        val animInfoBuilderClass: String = "",
        /** `FlexibleAnimationInfo.type` 要等于这个值才会走「结束上一段」分支。 */
        val animTypeTransitIme: Int = 0,
        /** 动画器用来选「过渡中」那一档过滤的 reason 串。 */
        val reasonMiniAnim: String = "",
    )

    /**
     * 一档 ROM 的全部适配事实。
     *
     * @param romSeries 适用的 ROM 系列（与 `DeviceSupport.romSeriesOf` 同一口径）
     * @param label 给人看的档位名（安装期判据行与「适配清单」页用它）
     * @param verified **真机验证记录**（机型 + 日期）—— 「这一档是谁在哪台机器上验的」。
     *   空串 = 还没验过（那就别指望它是对的）
     * @param builtIns 功能名（[NAME_FLASH_MEMORY] 那几条）→ 落点
     * @param reflection 反射面
     */
    class Profile(
        val romSeries: String,
        val label: String,
        val verified: String,
        val builtIns: Map<String, BuiltIn>,
        val reflection: Reflection,
    )

    // 配置里的功能名（`oplus:<名>` 的 `<名>`）—— 清单层拼 token 与本表的分派共用这一处，
    //  两处各写一遍时加一档只会漏掉其中一边。

    /** 一键闪记。 */
    const val NAME_FLASH_MEMORY = "flash_memory"

    /**
     * 灵感语音 —— **开始**采集（AI 记忆的录音）。
     *
     *  真机取证见 `docs/device/actions/voice.md` 四十六：这条服务只有「开始 / 结束」两个事件，
     *  **重入的开始会被它自己忽略**（`reentrant collect.`），所以「切换」只能由模块按状态拼，
     *  这里不提供。
     */
    const val NAME_VOICE_MEMORY = "voice_memory"

    /**
     * 灵感语音 —— **结束**采集（与 [NAME_VOICE_MEMORY] 是同一条服务的另一个事件）。
     *
     *  两者是**平级的两个动作**：用户绑哪一档就发哪一条，松手不再替用户收尾。
     *  取值 `longPressEventType` 的判据见 `docs/device/actions/voice.md` 四十六。
     */
    const val NAME_VOICE_MEMORY_STOP = "voice_memory_stop"

    /** 免打扰。 */
    const val NAME_NO_DISTURB = "no_disturb"

    /**
     * 录音 —— **切换**。
     *
     *  取值不能改：老配置里绑的就是这一串。ROM 那条意图自己也是开关
     *  （`TransparentActivity.saveRecordInfo` → `RecorderService.q(…, true, 6)`），但它停不停还要看
     *  「录音页在不在前台 / 是不是从通知下拉进来的」—— 所以这一档现在**先问一次真实状态**
     *  （[AidlControl]），问到了就按状态走，问不到才退回 ROM 自己那套。
     */
    const val NAME_RECORDING = "recording"

    /**
     * 录音 —— **只开始**。
     *
     *  必须挡一道：同一个意图在录音中会被 ROM 判成「再按一次」而**停录**
     *  （见 `docs/device/actions/capture.md` 十七之七），所以「只开始」要先查状态，在录就什么都不做。
     */
    const val NAME_RECORDING_START = "recording_start"

    /**
     * 录音 —— **只结束**。
     *
     *  没有启动落点：录音机没有任何「停止录音」的广播，唯一的外部停止通道是
     *  `RecordStateService` 上那条 AIDL（[AidlControl]）。
     */
    const val NAME_RECORDING_STOP = "recording_stop"

    /** 小布识屏（**不在侧键场景表里**，见下面那一档的说明）。 */
    const val NAME_SCREEN_OCR = "screen_ocr"

    /**
     * 唤醒小布（语音助手）—— **这一档没有 [BuiltIn] 落点**。
     *
     *  它不是「起一个组件」那么直白：ROM 里走长按电源键时，`PhoneWindowManagerExtImpl.startSpeech`
     *  用**自己 system_server 的身份**去 `startForegroundServiceAsUser`（外加 `caller_package=android`、
     *  `start_type` 两个 extra）。宿主 `com.oplus.gesture` 未必有那个签名级权限，所以这一档不放给宿主起，
     *  由注入侧在 system_server 里照同一条配方起 —— 见 `bridge/StatusBarBridge` 的 `voice_assist` 指令。
     *  取证与配方原文见 `docs/device/actions/voice.md` 第三十节。
     */
    const val NAME_VOICE_ASSIST = "voice_assist"

    /** 侧键专属手电筒服务。 */
    const val NAME_KEY_FLASHLIGHT = "key_flashlight"

    /**
     * 录屏（ColorOS 自带的屏幕录制）。
     *
     *  **不是「开关」而是一次「开始录制」**：这一档起的是录屏应用自己的 `JumpActivity`，
     *  它一起就进录制（真机实测：状态栏立刻出现红点、通知栏是「屏幕录制 正在录屏…」）。
     *  停录仍走录屏应用自己那颗浮动停止键 / 通知里的停止 —— 模块不碰它（那是它自己的会话状态，
     *  从外面硬停会把文件写成半截）。
     */
    const val NAME_SCREEN_RECORD = "screen_record"

    /**
     * 录屏 —— **只开始**（`oplus:screen_record_start`）。
     *
     *  与 [NAME_SCREEN_RECORD]（开关）起的是同一个界面，差别只在**不登记停止广播**：
     *  那一档的语义是「起一次」，第二次按还是起（已经录着时 ROM 自己会忽略）。
     */
    const val NAME_SCREEN_RECORD_START = "screen_record_start"

    /**
     * 录屏 —— **只停止**（`oplus:screen_record_stop`）。
     *
     *  没有启动落点（[BuiltIn.service] 是空串），执行侧只发 [BuiltIn.stopAction] 那条广播 ——
     *  真机验过：发完之后 `dumpsys media_projection` 立刻变 null。
     */
    const val NAME_SCREEN_RECORD_STOP = "screen_record_stop"

    /**
     * 屏幕翻译（ColorOS「智能侧边栏」里那一项）—— 把当前整屏文字认出来翻掉，浮一层胶囊在屏上。
     *
     *  **不是** `com.coloros.translate` 的某个界面：它是一条**前台服务**
     *  （`ScreenTranslationService`，清单里声明 special-use 前台类型），起了就出悬浮窗。
     *  侧边栏那一项走的就是这条路（反编译 `com.coloros.smartsidebar` 的
     *  `GlobalTranslationTool.handle()` 逐字抄的配方）。
     */
    const val NAME_SCREEN_TRANSLATE = "screen_translate"

    /**
     * 屏幕翻译 —— **关闭**（`oplus:screen_translate_stop`）。
     *
     *  与 [NAME_SCREEN_TRANSLATE] 是**两个动作**：一个起服务、一个停服务。它俩合起来才是
     *  「开关」，但各自是一个能单独绑的取值（界面上收在「屏幕翻译」那一格后面，
     *  见 `ActionCatalog.SCREEN_TRANSLATE_MODES`），所以不在这里替谁补另一半。
     *
     *  停的是**同一条服务**（同一个 action、同一个包），只是走 `stopService` 而不是
     *  `startForegroundService`（见 [BuiltIn.stop]）。
     */
    const val NAME_SCREEN_TRANSLATE_STOP = "screen_translate_stop"

    /**
     * 相机 —— **不是侧键场景表里的条目**，抄的是锁屏左下 / 右下角那颗「相机」快捷功能的入口
     * （见下面 [CAMERA]）。
     */
    const val NAME_CAMERA = "camera"

    /** 计算器 —— 同上，抄的是锁屏那颗「计算器」快捷功能的入口（见 [CALCULATOR]）。 */
    const val NAME_CALCULATOR = "calculator"

    /**
     * 相机那次启动用的「来源」extra —— 系统自己（SystemUI）发的就是这一个键。
     *
     *  相机读它来判断「这一屏是不是从锁屏进来的」，据此收起一部分只在解锁后才该出现的界面。
     */
    private const val CAMERA_LAUNCH_SOURCE = "com.android.systemui.camera_launch_source"

    /** [CAMERA_LAUNCH_SOURCE] 表示「锁屏」的那一档（SystemUI 的 `CAMERA_SOURCE_KEYGUARD`）。 */
    private const val CAMERA_SOURCE_KEYGUARD = 3

    /**
     * 一键闪记（场景表 `flash_memory`）。`triggerType=1` 是它的 `TriggerType.MAGIC_KEY`。
     *
     * 落点取 Gleaner 自己那份 `DataCollectService`：场景表写的那个 `scene_owner` 已经过期，
     * 那份服务一进去就自己 `stopSelf`（它认「Gleaner 已安装 ⇒ 我不干」）。
     */
    private val FLASH_MEMORY =
        BuiltIn(
            owner = "com.oplus.gleanerservice",
            service = "com.oplus.gleanerservice.flashnotes.business.service.DataCollectService",
            action = "oplus.gleanerservice.intent.action.COLLECT_DATA",
            extras = mapOf("triggerType" to 1),
            foreground = true,
        )

    /**
     * 灵感语音在**没有采集服务**的机器上（ColorOS 16 那代）的退路：**打开「小布记忆」**。
     *
     * ## 为什么不退「上一代的采集服务」
     *
     *  16 上 `com.coloros.colordirectservice` 的 `flashnotes…DataCollectService` 确实存在 ——
     *  manifest 里 `exported=true`、`permission=com.oplus.permission.safe.SECURITY`（宿主有），
     *  发 `COLLECT_DATA` 出去系统也接受（真机日志：`startForegroundService(...)` 之后没有异常）。
     *  但它在 `onStartCommand` 里先过一道 `foundation.d.c()` = `OplusBuild.VERSION.SDK_VERSION > 37`，
     *  不满足就 `stopSelf()`、一帧界面都没有；16 那代 `com.oplus.aimemory` 16.10.1 又没有任何
     *  「开始录音」的对外入口（30 个导出组件全是界面，且挂 `PRIVATE`）。
     *  **两头都没有 headless 入口**，硬发下去只会得到「按了、什么都没发生」。
     *
     * ## 为什么这一发能成
     *
     *  `MainActivity` 在清单里是 `exported=true` + `permission=com.oppo.permission.safe.PRIVATE`，
     *  宿主没有 PRIVATE，但持有 `android.permission.START_ANY_ACTIVITY`（真机 `granted=true`）——
     *  这颗权限的定义就是「不看导出状态、不看目标声明的权限，起任何一个 Activity」。
     *
     *  退成「进 App」而不是报错：用户按一下至少落到小布记忆里，能手动点录音；
     *  这条能力在 16 上本来就没有免界面的实现。取证见 `docs/device/actions/voice.md` 四十七、四十八。
     */
    private val VOICE_MEMORY_OPEN_APP =
        BuiltIn(
            owner = "com.oplus.aimemory",
            service = "com.oplus.aimemory.MainActivity",
            activity = true,
        )

    /** 灵感语音 —— **结束**那一档的 16 代落点（与 17 那份同一条服务，事件号 2）。 */
    private val VOICE_MEMORY_STOP_LEGACY =
        BuiltIn(
            owner = "com.coloros.colordirectservice",
            service = "com.oplus.directservice.flashnotes.business.service.DataCollectService",
            action = "coloros.colordirectservice.intent.action.COLLECT_DATA",
            extras = mapOf("triggerType" to 1, "longPressEventType" to 2),
            foreground = true,
        )

    /**
     * 灵感语音 —— **16 那代真正干活的那一份**：`com.oplus.gleanerservice`（智慧数据感知）的
     * `flashnotes` 采集服务。
     *
     *  判断依据不是猜的：`com.oplus.gesture` 8.5.0 的 `j6.e0.r()` 里就是
     *  `if (b.l(ctx)) 发 gleaner  else 发 colordirectservice` —— `b.l()` 是「智慧数据感知装没装」。
     *  它和 17 那份（`com.oplus.aimemory`）**同构**：同样读 `triggerType` + `longPressEventType`、
     *  同样有 `TriggerType$a.b(Intent)` 与 `isVoiceCollect()`、同样有 `VoiceCollectTask`。
     *  以前记成「只做闪记、不读 longPressEventType」是错的（见 `voice.md` 四十七的更正）。
     *
     *  `fallback` 再往下一档是「打开小布记忆」：连智慧数据感知都没有的机器上，16 这代就只剩进 App。
     */
    private val VOICE_MEMORY_GLEANER =
        BuiltIn(
            owner = "com.oplus.gleanerservice",
            service = "com.oplus.gleanerservice.flashnotes.business.service.DataCollectService",
            action = "oplus.gleanerservice.intent.action.COLLECT_DATA",
            extras = mapOf("triggerType" to 1, "longPressEventType" to 1, "longPressScreenOff" to false),
            foreground = true,
            fallback = VOICE_MEMORY_OPEN_APP,
        )

    /** 灵感语音 —— **结束**那一档的 gleaner 落点（同一条服务，事件号 2）。 */
    private val VOICE_MEMORY_STOP_GLEANER =
        BuiltIn(
            owner = "com.oplus.gleanerservice",
            service = "com.oplus.gleanerservice.flashnotes.business.service.DataCollectService",
            action = "oplus.gleanerservice.intent.action.COLLECT_DATA",
            extras = mapOf("triggerType" to 1, "longPressEventType" to 2, "longPressScreenOff" to false),
            foreground = true,
            fallback = VOICE_MEMORY_STOP_LEGACY,
        )

    /**
     * 灵感语音（AI 记忆的录音）—— **开始**那一档。
     *
     * 真机实测（PLK110 / ColorOS 17）：`com.oplus.aimemory` 的
     * `voicecollect.service.DataCollectService` 读 `triggerType` 与 `longPressEventType`；
     * `triggerType=1`（MAGIC_KEY）+ `longPressEventType=1` 起服务后它进前台、FGS 类型里带上
     * 麦克风那一位（`SPECIAL_USE | MICROPHONE`），即开始采集。
     *
     * 落点**不是**闪记那两个包：CDS 那份一进去就因「Gleaner 已安装」自停，Gleaner 那份根本不读
     * `longPressEventType`（它的 dex 里连 `VoiceCollectTask` 都没有）—— 这个能力已经搬到 AI 记忆包里。
     */
    private val VOICE_MEMORY =
        BuiltIn(
            owner = "com.oplus.aimemory",
            service = "com.oplus.aimemory.voicecollect.service.DataCollectService",
            action = "oplus.aimemory.intent.action.COLLECT_DATA",
            extras =
                mapOf(
                    "triggerType" to 1,
                    "longPressEventType" to 1,
                    //  ROM 自己那一发还带这一个（`com.oplus.gesture` 的 `i9.g0.m()`）：
                    //  熄屏长按走同一条路，服务据此决定要不要点屏；不带上就等于少说一句话。
                    "longPressScreenOff" to false,
                ),
            foreground = true,
            //  16 那代先退智慧数据感知（见 [VOICE_MEMORY_GLEANER]），再退「打开小布记忆」
            fallback = VOICE_MEMORY_GLEANER,
        )

    /**
     * 灵感语音 —— **结束**那一档：同一条服务、同一个 action，只把 `longPressEventType` 改成 2。
     *
     *  它是与 [VOICE_MEMORY] 平级的一个**动作**（用户能单独绑到某一档手势上），不再是
     *  「松手时替你补发的那一条」。真机实测：发完采集用的 FGS 类型退回去、卡片收掉，
     *  随后 AI 记忆把刚记的那条详情页拉起来（ROM 自己的收尾行为）。
     */
    private val VOICE_MEMORY_STOP =
        BuiltIn(
            owner = "com.oplus.aimemory",
            service = "com.oplus.aimemory.voicecollect.service.DataCollectService",
            action = "oplus.aimemory.intent.action.COLLECT_DATA",
            extras =
                mapOf(
                    "triggerType" to 1,
                    "longPressEventType" to 2,
                    "longPressScreenOff" to false,
                ),
            foreground = true,
            fallback = VOICE_MEMORY_STOP_GLEANER,
        )

    /** 切换免打扰（场景表 `no_disturb`）。KeyBaseService 族，bind 后发 what=2 —— 只有长按档碰 zen。 */
    private val NO_DISTURB =
        BuiltIn(
            owner = "com.android.systemui",
            service = "com.oplus.systemui.statusbar.notification.keymagicservice.KeyDndService",
            message = 2,
        )

    /** 切换手电筒（侧键专属 KeyFlashlightService）。KeyBaseService 族，bind 后发 what=2 开关手电。 */
    private val KEY_FLASHLIGHT =
        BuiltIn(
            owner = "com.android.systemui",
            service = "com.oplus.systemui.statusbar.notification.keymagicservice.KeyFlashlightService",
            message = 2,
        )

    /** 录音的入口 action —— 场景表 `recording` 的 `long_press_action_info` 原文。 */
    private const val RECORD_ACTION = "oplus.intent.action.START_RECORD_FROM_CUBE_BUTTON"

    /** 录音机的国行包名。 */
    private const val RECORD_OWNER_CN = "com.coloros.soundrecorder"

    /** 录音机的海外包名（OxygenOS / 海外版 ROM 用这个包）。 */
    private const val RECORD_OWNER_GLOBAL = "com.oneplus.soundrecorder"

    /**
     * 录音那一族的 AIDL 通道 —— 三档共用一套名字与事务号，只换 [AidlControl.mode]。
     *
     *  取值来路：`ISoundRecordInterface$Stub$Proxy` 逐个核过 —— `queryStatus`=1、
     *  `registerCallback`=2、`unRegisterCallback`=3、`resumeRecord`=4、`pauseRecord`=5、`stopRecord`=6；
     *  `queryStatus` 回包是 `RecordStatus`（存在位 + 4 个 int，首个 `currentRecordState`：
     *  `1` 正在录 / `2` 已暂停 / 其余按空闲算）。见 `docs/device/actions/capture.md` 十七之七。
     */
    private fun recordAidl(mode: AidlControl.Mode): AidlControl =
        AidlControl(
            service = "oplus.multimedia.soundrecorder.RecordStateService",
            descriptor = "oplus.multimedia.soundrecorder.ISoundRecordInterface",
            queryTransact = 1,
            stopTransact = 6,
            //  录音机自己的判据 `manager.s.c()` 也是这两档算「在录」
            busyStates = setOf(1, 2),
            mode = mode,
        )

    /**
     * 录音机的海外落点：与国行包同名组件、同名 action、同一套 AIDL 描述符与事务号，只有包名不同
     * （17.10.6 的 `com.oneplus.soundrecorder` 清单与 dex 核过，见 `docs/device/actions/capture.md` 十七之七）。
     */
    private fun recordBuiltIn(
        owner: String,
        mode: AidlControl.Mode,
    ): BuiltIn =
        if (mode == AidlControl.Mode.STOP) {
            BuiltIn(owner = owner, service = "", aidl = recordAidl(mode))
        } else {
            BuiltIn(
                owner = owner,
                service = RECORD_ACTION,
                action = RECORD_ACTION,
                activity = true,
                aidl = recordAidl(mode),
            )
        }

    /**
     * 录音 —— **切换**（场景表 `recording`）。
     *
     * 只有长按档能录音 —— 单击档那条 `KeyMagicMessengerService` 只回一句提示文案，全程不碰录音机。
     * 起法仍是那条透明界面（真机验过），停法则走 [AidlControl]：那条意图自己虽然是开关，
     * 但它的判据里夹着「录音页在不在前台」，宿主这边按真实状态翻面更可预测。
     */
    private val RECORDING =
        BuiltIn(
            owner = RECORD_OWNER_CN,
            service = RECORD_ACTION,
            action = RECORD_ACTION,
            activity = true,
            aidl = recordAidl(AidlControl.Mode.TOGGLE),
            fallback = recordBuiltIn(RECORD_OWNER_GLOBAL, AidlControl.Mode.TOGGLE),
        )

    /** 录音 —— **只开始**：同一个界面，但已经在录就什么都不做（否则那条意图会把在录的停掉）。 */
    private val RECORDING_START =
        BuiltIn(
            owner = RECORD_OWNER_CN,
            service = RECORD_ACTION,
            action = RECORD_ACTION,
            activity = true,
            aidl = recordAidl(AidlControl.Mode.START),
            fallback = recordBuiltIn(RECORD_OWNER_GLOBAL, AidlControl.Mode.START),
        )

    /**
     * 录音 —— **只结束**：没有启动落点，执行侧只走 AIDL 的 `stopRecord`。
     *
     *  `service` 空串就是这一档的标记（见 `AppLauncher.startOplusFeature` 开头那一支）——
     *  不要给它编一个界面，那会变成「按停止反而弹录音页」。
     */
    private val RECORDING_STOP =
        BuiltIn(
            owner = RECORD_OWNER_CN,
            service = "",
            aidl = recordAidl(AidlControl.Mode.STOP),
            fallback = recordBuiltIn(RECORD_OWNER_GLOBAL, AidlControl.Mode.STOP),
        )

    /**
     * 小布识屏。**不是侧键场景** —— 入口是 `com.coloros.colordirectservice.InvokeEntranceService`，
     * 系统里两条路（侧边栏、导航栏长按）都落在它身上，用的也是同一条 action。
     *
     * `triggered_app` 报侧边栏而不是真实调用方（宿主 `com.oplus.gesture`），是为了让服务
     * 按「侧边栏入口」这条**已验证可用**的分支走。
     */
    private val SCREEN_OCR =
        BuiltIn(
            owner = "com.coloros.colordirectservice",
            service = "com.coloros.colordirectservice.InvokeEntranceService",
            // 与 KSU 别名表同一份取值（那条 shell 写法与这里的 action 是同一个串）——
            //  引用同一处常量，不再各写一遍
            action = KsuCompat.SIDEBAR_SERVICE,
            extras =
                mapOf(
                    KsuCompat.SIDEBAR_EXTRA_ENTRANCE to KsuCompat.SIDEBAR_EXTRA_ENTRANCE_VALUE,
                    KsuCompat.SIDEBAR_EXTRA_APP to KsuCompat.SIDEBAR_EXTRA_APP_VALUE,
                ),
            foreground = true,
        )

    /**
     * 录屏（ColorOS 的 `com.oplus.screenrecorder`）—— 起它的 `MainActivity`，**一起就进录制**。
     *
     *  ## 三个入口里只有它管用（真机逐个试过）
     *
     *  · `MainActivity`（MAIN）：起来就录。状态栏出红点、通知栏「屏幕录制 正在录屏…」，
     *    `dumpsys media_projection` 有会话 —— **用这一条**；
     *  · `seedlingcard.JumpActivity` + `oplus.intent.action.SCREEN_RECORDER_JUMP`：**空转**。
     *    权限（`safe.ASSISTANT`，宿主有）够了、Activity 也真的起来了，但既不出界面也不开录 ——
     *    `dumpsys media_projection` 仍是 `null`。它多半还要一个 extra，别猜，别用；
     *  · `floatwindow.services.CommandRecorderService` + `oplus.intent.action.COMMAND_RECORDER_SERVICE`：
     *    要 `com.oplus.permission.safe.PICTURE`，宿主**没申请**这一条 —— 起必被拦。
     *
     *  `action` 留空：只按组件起。填 MAIN 也能起，但那条 action 会连带把「打开应用」的语义
     *  带进来（有些 ROM 会走 launcher 的启动路径）。
     */
    private val SCREEN_RECORD =
        BuiltIn(
            owner = "com.oplus.screenrecorder",
            service = "com.oplus.screenrecorder.MainActivity",
            activity = true,
            // 「再点一次要关」：真机验过 —— 发这条广播后 `dumpsys media_projection` 立刻变 null
            stopAction = "com.oplus.screenrecorder.ACTION_STOP_SCREEN_RECORDING",
        )

    /** 录屏的**只开始**那一档：同一个界面，不登记 [BuiltIn.stopAction] ⇒ 不是开关。 */
    private val SCREEN_RECORD_START =
        BuiltIn(
            owner = "com.oplus.screenrecorder",
            service = "com.oplus.screenrecorder.MainActivity",
            activity = true,
        )

    /**
     * 录屏的**只停止**那一档：没有启动落点，执行侧只发那条停止广播。
     *
     *  `service` 空串就是这一档的标记（见 `AppLauncher.startOplusFeature` 开头那一支）——
     *  不要给它编一个界面，那会变成「按停止反而弹录制界面」。
     */
    private val SCREEN_RECORD_STOP =
        BuiltIn(
            owner = "com.oplus.screenrecorder",
            service = "",
            stopAction = "com.oplus.screenrecorder.ACTION_STOP_SCREEN_RECORDING",
        )

    /**
     * 屏幕翻译（`com.coloros.translate` 的 `ScreenTranslationService`）—— 起前台服务，屏上出胶囊。
     *
     *  ## 配方照抄侧边栏
     *
     *  `com.coloros.smartsidebar` 的 `GlobalTranslationTool.handle()` 只有三步：
     *
     *  ```java
     *  new Intent("oplus.intent.action.GLOBAL_TRANSLATION").setPackage(validPkg)
     *      .putExtra("extra_from_package", context.getPackageName());
     *  context.startForegroundService(intent);      // ServiceNotFoundException 只记一行日志
     *  ```
     *
     *  `validPkg` 就是本包（清单里那一条 `<meta-data name="support_screen_translation" value="1">`）。
     *  服务带 `com.oplus.permission.safe.AI_APP` —— 宿主持有（`granted=true`），所以从宿主进程直接起即可。
     *
     *  `extra_from_package` **只用于统计**（服务里只把它塞进 `source_appname`，并按值映射
     *  `com.coloros.smartsidebar` → `source=sidebar` 之类的来源标记），不参与任何放行判断 ——
     *  所以这里报真实调用方（宿主），不冒充侧边栏。
     *
     *  ## 它是「起一次」，不是开关
     *
     *  重入的启动会被服务自己忽略（胶囊已经在了就不再开一份）。关掉要走
     *  [SCREEN_TRANSLATE_STOP] 那一档 —— 两条是**平级的两个动作**，谁也不替谁补另一半。
     */
    private val SCREEN_TRANSLATE =
        BuiltIn(
            owner = "com.coloros.translate",
            //  清单里这个 action 既是服务的 intent-filter，也是唯一入口 —— 两格写同一个串
            service = "oplus.intent.action.GLOBAL_TRANSLATION",
            action = "oplus.intent.action.GLOBAL_TRANSLATION",
            extras = mapOf("extra_from_package" to HostApp.PACKAGE),
            foreground = true,
        )

    /**
     * 屏幕翻译 —— **关闭**那一档：停掉 [SCREEN_TRANSLATE] 起的那条前台服务。
     *
     *  两条出口都试过（真机 2026-11-11，PLK110 / ColorOS 17）：
     *   · 广播 `oplus.intent.action.GLOBAL_TRANSLATION_EXIT`（清单里那个接收者就是它）
     *     **发出去没反应**：`am broadcast` 报 `result=0`，胶囊与全屏层两扇窗都还在；
     *   · `stopService` **真的收掉**：`dumpsys activity services` 里那条 `ScreenTranslationService`
     *     消失，`ScreenTranslationToolCapsule` / `ScreenTranslationFullImageHolder` 一起没了。
     *
     *  所以这一档登记 [BuiltIn.stop]，执行侧走 `Context.stopService`（不是发广播、也不是 root）。
     *  服务带 `com.oplus.permission.safe.AI_APP`，**停也要这个权限**：`shell`（uid 2000）去停会被
     *  拒（`Permission Denial`），宿主持有它，所以从宿主进程停得掉。
     */
    private val SCREEN_TRANSLATE_STOP =
        BuiltIn(
            owner = "com.coloros.translate",
            service = "oplus.intent.action.GLOBAL_TRANSLATION",
            action = "oplus.intent.action.GLOBAL_TRANSLATION",
            stop = true,
        )

    /**
     * 相机 —— 与锁屏左下 / 右下角那颗「相机」快捷功能**同一条入口**。
     *
     *  ## 为什么要抄这条 intent，而不是「打开应用」那一条
     *
     *  相机清单里那个 Activity 自带 `showWhenLocked=true`，所以普通启动在锁屏下也能显示；
     *  但系统那颗快捷功能发的**不是普通启动**：action 是 `STILL_IMAGE_CAMERA_SECURE`，另外带两个
     *  来源标记，相机按它们判断「这一屏是从锁屏进来的」并据此收起解锁后才该出现的界面。
     *  这里逐字对齐 SystemUI 的 `CameraGestureHelper.launchCamera(3)` +
     *  `CameraIntents.getSecureCameraIntent()`（取证见 `docs/device/lsposed.md` 四十五）。
     *
     *  `activity` 一档不需要 `service` 参与定位（action + 包名由清单解析），但落点表里这一格
     *  同时被日志与失败提示用来指认「试的是哪个组件」，所以填上它真正会起来的那个类。
     */
    private val CAMERA =
        BuiltIn(
            owner = "com.oplus.camera",
            service = "com.oplus.camera.Camera",
            action = "android.media.action.STILL_IMAGE_CAMERA_SECURE",
            //  来源标记只在真停在安全锁屏上时带：解锁状态下按同一颗键是一次普通启动，
            //  报「从锁屏来」会让相机收起解锁后才该有的那几样（见 keyguardExtras 的说明）
            keyguardExtras =
                mapOf(
                    CAMERA_LAUNCH_SOURCE to CAMERA_SOURCE_KEYGUARD,
                    "StartFromKeyguard" to true,
                ),
            activity = true,
            //  熄屏按下时这一屏要让用户看见 ⇒ 先点亮屏幕（相机自己不会替我们把屏点亮）
            wakeScreen = true,
            flags = Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )

    /**
     * 计算器 —— 与锁屏那颗「计算器」快捷功能**同一条入口**。
     *
     *  ## 锁屏下能显示，靠的是这条 action
     *
     *  计算器**不是**清单里写死「锁屏可见」的应用：它在 `Calculator.onCreate` 里按 action 现判 ——
     *  action 是 `oplus.intent.action.CALCULATOR`（或 `coloros.intent.action.CALCULATOR`）才
     *  `setShowWhenLocked(true)`。所以普通 `app:com.coloros.calculator` 在锁屏下会被键盘锁盖住，
     *  而这一条能直接显示。两个 extra 也是系统自己带的（`BaseActivity` 会读 `comeFrom`），
     *  取证见 `docs/device/lsposed.md` 四十五。
     *
     *  ## 少抄了一位 flag：`FLAG_ACTIVITY_CLEAR_TASK`
     *
     *  系统那颗只在锁屏上出现，按一次清一次任务没有代价；本模块这颗键在解锁状态下也会被按到，
     *  带上它就会把用户**正在算的式子**清掉。所以只保留「同一份任务里置顶」的那几位。
     */
    private val CALCULATOR =
        BuiltIn(
            owner = "com.coloros.calculator",
            service = "com.android.calculator2.Calculator",
            action = "oplus.intent.action.CALCULATOR",
            extras = mapOf("source" to "from_control_center", "comeFrom" to "mFromScreen"),
            activity = true,
            //  同上：熄屏按下要先点亮屏幕，否则计算器在幕后起来了、屏幕上还是黑的
            wakeScreen = true,
            flags =
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )

    /**
     * **各版本的表 —— 加一档就在这里加一个 [Profile]**。
     *
     * 落点的来路：系统自己的侧键场景表（真机 `content://uri.gesturemanagerprovider/action_button`
     * 的 `scene_name` / `scene_owner` / `click_action_info` / `long_press_action_info` 等列），
     * 但那张表**不带 extras，也区分不出「起普通服务」和「bind 后发 Message」**，`scene_owner` 还会过期 ——
     * 这几样都是对着目标 APK 反编译核的，见 `docs/device/actions/system.md` 十七。
     *
     * 注意：这一族**多数是「单击档只回一句提示、长按档才真正干活」**，所以下面几行的取值不都对着 `click_*`。
     * 这些服务 / 界面都带签名级权限（`oppo.permission.OPPO_COMPONENT_SAFE` 等），宿主恰好持有，
     * 所以从宿主进程直接起即可 —— 不需要 root，也不需要绕 system_server。
     */
    private val PROFILES: List<Profile> =
        listOf(
            colorOs17(rom = "17.0.0", verified = "OnePlus 15（PLK110）/ 2026-10-13"),
            //  17.0.1 与 17.0.0 同一套落点与反射面：用户日志（PLK110 / 2026-11-16）里侧键策略类、
            //  组合键控制器、两个观察者、AMS 广播、宿主两个 Handler 全部命中。内置命令那几条落点
            //  **没逐条实测过** —— 猜错的代价由执行侧兜（起不来就 toast），所以先按同一档登记。
            colorOs17(
                rom = "17.0.1",
                verified = "OnePlus 15（PLK110）/ 2026-11-16 用户日志：接管点与宿主钩子全中；内置命令落点未逐条实测",
            ),
        )

    /** 一版 ColorOS 17 的落点表与反射面 —— 两版 ROM 同一套，只差档位名与验证记录。 */
    private fun colorOs17(
        rom: String,
        verified: String,
    ): Profile =
        Profile(
            romSeries = rom,
            label = "ColorOS $rom",
            verified = verified,
            builtIns =
                mapOf(
                    NAME_FLASH_MEMORY to FLASH_MEMORY,
                    NAME_VOICE_MEMORY to VOICE_MEMORY,
                    NAME_VOICE_MEMORY_STOP to VOICE_MEMORY_STOP,
                    NAME_NO_DISTURB to NO_DISTURB,
                    NAME_RECORDING to RECORDING,
                    NAME_RECORDING_START to RECORDING_START,
                    NAME_RECORDING_STOP to RECORDING_STOP,
                    NAME_SCREEN_OCR to SCREEN_OCR,
                    NAME_KEY_FLASHLIGHT to KEY_FLASHLIGHT,
                    NAME_SCREEN_RECORD to SCREEN_RECORD,
                    NAME_SCREEN_RECORD_START to SCREEN_RECORD_START,
                    NAME_SCREEN_RECORD_STOP to SCREEN_RECORD_STOP,
                    NAME_SCREEN_TRANSLATE to SCREEN_TRANSLATE,
                    NAME_SCREEN_TRANSLATE_STOP to SCREEN_TRANSLATE_STOP,
                    NAME_CAMERA to CAMERA,
                    NAME_CALCULATOR to CALCULATOR,
                ),
            reflection =
                Reflection(
                    zoomManager = "android.app.OplusActivityManager",
                    zoomTaskManager = "android.app.OplusActivityTaskManager",
                    zoomSupportManager = "com.oplus.zoomwindow.OplusZoomWindowManager",
                    zoomStateMethod = "getCurrentZoomWindowState",
                    zoomStateRectField = "zoomRect",
                    zoomSupportMethod = "isSupportZoomMode",
                    zoomStartMethod = "startZoomWindow",
                    zoomRecentsMethod = "startActivityFromRecentsForFlexible",
                    zoomRecentsArgs = 2,
                    zoomTopAppInfosMethod = "getAllTopAppInfos",
                    resizeModeField = "resizeMode",
                    flexibleAppManager = "com.oplus.flexiblewindow.FlexibleWindowManager",
                    flexibleToggleMethod = "toggleFlexibleWindow",
                    flexibleNotifyMethod = "notifyFlexibleTaskEvent",
                    flexibleWindowService = "com.android.server.wm.FlexibleWindowManagerService",
                    flexibleControllerGetter = "getFlexibleTaskController",
                    miniAnimMethod = "startFlexibleTaskToMiniAnimations",
                    springAnimMethod = "startFlexibleSpringAnimation",
                    animCallbackClass = "com.android.server.wm.floatwindow.FlexibleAnimationCallback",
                    animInfoBuilderClass = "com.android.server.wm.floatwindow.FlexibleAnimationInfo\$Builder",
                    animTypeTransitIme = 205,
                    reasonMiniAnim = "maySwitchStateToMini",
                ),
        )

    /**
     * 本机 ROM 精确命中的那一档；`null` = 这一版 ROM 还没适配。
     *
     *  现算而不是缓存：ROM 系列可以被调试通道覆盖（见 `DeviceSupport.romSeriesOverride`），
     *  而这张表只有一两档，扫一遍的代价可以忽略。
     */
    val matched: Profile?
        get() = PROFILES.firstOrNull { it.romSeries == DeviceSupport.currentRomSeries }

    /**
     * 这张表登记过的 ROM 系列 —— **另外两张表（适配清单 / 接管点候选）的对账基准**。
     *
     *  从这里取而不是各自再列一遍：一档 ROM 的「档位名 + 验证记录」只有这一处是权威
     *  （接管点候选表按 `romSeries` 反查本表取名字，见 `bridge/Framework.HookSet`）。
     */
    val series: Set<String> get() = PROFILES.map { it.romSeries }.toSet()

    /** 按 ROM 系列取那一档（没登记返回 `null`）—— 供另一张表反查档位名 / 验证记录。 */
    fun bySeries(series: String): Profile? = PROFILES.firstOrNull { it.romSeries == series }

    /**
     * 反射面 / 接管点候选用的那一档 —— 本机没适配时**照最后一档试**（理由见类注释），并打一行 `w`。
     *
     * `PROFILES` 是常量表、不会是空的；真为空时退回全空的 [Reflection]（每一处查找都落空、各记一行 `w`），
     * 不抛异常 —— 注入侧抛异常就是开机循环（五之二）。
     */
    val effective: Profile
        get() {
            matched?.let { return it }
            val baseline = PROFILES.lastOrNull() ?: return EMPTY
            //  与 [landing] 同一条纪律：照基准档跑要说出来，否则「拦下来了但什么都不做」
            //  在日志里没有任何依据。只打一次 —— 这条 getter 会落在反射查找的热路径上。
            if (!effectiveWarned) {
                effectiveWarned = true
                XLog.w(
                    "本机 ROM ${DeviceSupport.currentRomSeries} 不在档位表里 ⇒ " +
                        "反射面与接管点候选照基准档（${baseline.label}）试",
                )
            }
            return baseline
        }

    /** 与 [landingWarned] 同一笔：只打一次，多个线程可能同时进来，漏了 `@Volatile` 会多打一行。 */
    @Volatile
    private var effectiveWarned = false

    /** 全空的兜底档（只在 [PROFILES] 被清空时用到）。 */
    private val EMPTY =
        Profile(romSeries = "", label = "（档位表为空）", verified = "", builtIns = emptyMap(), reflection = Reflection())

    /**
     * **内置命令落点**这一件事用的那一档 —— 本机没适配时照 [PROFILES] 末尾那一档（**基准实现**）试。
     *
     *  猜错的代价由执行侧兜：落点换成别的服务、或者那服务在别的 ROM 上起不来，表现就是起不来，
     *  执行侧会 toast 一句（`CommandFailure.UNKNOWN`）并把实际试过的组件写进日志。
     *  这一行只打一次（[landingWarned]）：`builtIn` 每按一次键都要问一次，每问一次打一行就是刷屏。
     */
    private val landing: Profile?
        get() {
            matched?.let { return it }
            val baseline = PROFILES.lastOrNull() ?: return null
            if (!landingWarned) {
                landingWarned = true
                XLog.w(
                    "本机 ROM ${DeviceSupport.currentRomSeries} 不在内置命令档位表里 ⇒ " +
                        "照基准实现（${baseline.label}）的落点试；起不来会 toast",
                )
            }
            return baseline
        }

    /** 「照基准实现跑」那行日志只打一次。 */
    @Volatile
    private var landingWarned = false

    /**
     * 配置里的功能名 → 调用目标。**功能名认不出**一律返回 `null`（调用方记日志）；
     * 本机 ROM 没适配时按 [landing] 的口径 —— 照基准实现试。
     */
    fun builtIn(feature: String): BuiltIn? = landing?.builtIns?.get(feature)

    /**
     * 这个功能名是不是**灵感语音那一族**（开始 / 结束两个动作）。
     *
     *  两处判据必须同一个口径：判定侧「长按不排连续触发」（`KeyConfig.longIsVoiceMemory`）与
     *  界面那句「灵感语音不支持连续触发」。连发对它俩都没有语义 —— 开始已经被 ROM 当重入忽略，
     *  结束在没有采集时是空操作（见 `docs/device/actions/voice.md` 四十六）。
     */
    fun isVoiceMemory(feature: String): Boolean = feature == NAME_VOICE_MEMORY || feature == NAME_VOICE_MEMORY_STOP

    /**
     * 本机档位的**一句话描述** —— 安装期判据行与「没有落点」那句日志都用它。
     *
     * 命中报档位名、内置命令条数与验证记录；没命中报「未适配 + 本机 ROM + 照哪一档跑」——
     * 后两种情形由这一句分开：**「这一版没验过」不是「没有落点」**，执行侧照样会去起基准实现。
     */
    fun describeCurrent(): String {
        val rom = DeviceSupport.currentRomSeries
        val exact = matched
        if (exact != null) return "${exact.label}（内置命令 ${exact.builtIns.size} 条；验证：${exact.verified}）"
        val unadapted = "未适配（本机 ROM ${rom.ifEmpty { "读不出来" }}）"
        return "$unadapted，落点照基准实现 ${landing?.label.orEmpty()} 试"
    }
}

/**
 * **ROM 键码族表** —— ColorOS 把「一颗物理键」拆成好几个码，这张表说明哪些码属于同一颗键、
 * 每个码代表哪个手势。
 *
 * ## 为什么必须有这张表（而不是「收集时把几个码都收下来」）
 *
 *  收集期只能拿到**码**，拿不到「这个码是哪个手势」：用户按单击报 767、按双击报 769，
 *  模块手上只有两个数字，没有映射就不知道该在双击时派发什么（猜「先按的算单击」会被
 *  用户的按压顺序打脸）。而恰恰是这类键**一次按压只报一个码**，靠时长等第二次按下也等不到。
 *  所以「码 → 手势」这条知识只能由代码提供，收集补不上。
 *
 * ## 为什么单独一个文件，而不是写在 [KeyId] 里
 *
 *  [KeyId] 管的是「一颗键的身份」（id / 名字 / 认哪些码）；**这张表是 ROM 适配知识**，
 *  跟着 ROM 版本走、与身份无关。分开之后：
 *   · 加一族新键 = 在这个文件里加一段，不碰身份类；
 *   · 谁想知道「ColorOS 有哪些多码键」，只看这一个文件。
 *
 * ## 加一族的门槛
 *
 *  只收**有依据**的族：`oplus-framework.jar` 里 `android.view.OplusKeyEvent` 的常量名 + 值，
 *  最好再加一条真机日志。**不许凭码值相邻猜**（相邻不代表同族，灵犀触控 670~694 就是
 *  一堆互不相干的分区码）。全部实测结论见 `docs/device/key-codes.md` 二十九。
 */
object RomKeyFamilies {
    /**
     * 压感拍照键（ROM 代号 SPRUCE）的整族码。
     *
     *  `android.view.OplusKeyEvent` 的 `SPRUCE_*` 常量：
     *  765 轻按 / 766 重按 / 767 短按 / 768 长按 / 769 双击 / 770 上滑 / 771 下滑 /
     *  772 真实手指动作 / 773 启动相机。
     *
     *  `134`（`KEYCODE_F4`）是这颗键在**按键布局表**里的原始码（按住时上报，见
     *  `docs/device/key-codes.md` 二十八），也放进族里：不认它的话按住那一下照样漏给系统。
     */
    private val SPRUCE_CODES: Set<Int> = setOf(134, 765, 766, 767, 768, 769, 770, 771, 772, 773)

    /**
     * 族里那几个**ROM 已经把手势判好**的码 → 手势。
     *
     *  这几个码不能喂给 `GestureDetector` 的时长判定：ROM 判成双击时**只发 769 一个码**
     *  （不会先发两次 767），靠时长等第二次按下永远等不到 ⇒ 只能按码直接派发。
     *
     *  `768` 这一条是**防御性**的：框架里有 `SPRUCE_PRESS_LONG_KEYCODE` 这个常量，但这颗键
     *  实测**不产生「按住」那一段**（按住 3 秒也只有一对间隔 1~7ms 的 DOWN/UP，没有 repeat，
     *  见 `docs/device/key-codes.md` 二十八），用户机日志里也从没出现过 768。
     *  留着它只是因为「常量存在、万一某个 ROM 版本真发」；**不代表长按在这颗键上可用**。
     */
    private val SPRUCE_GESTURES: Map<Int, Gesture> =
        mapOf(
            767 to Gesture.SINGLE,
            768 to Gesture.LONG,
            769 to Gesture.DOUBLE,
        )

    /** 所有已知族 —— 加一族就在这里加一项（`familyOf` 只查这里，不另留第二份清单）。 */
    private val FAMILIES: List<Set<Int>> = listOf(SPRUCE_CODES)

    /** 族里出现过的**全部**码（拍平一次留在这里，别每次问都重算）。 */
    private val ALL_CODES: Set<Int> = FAMILIES.flatten().toSet()

    /**
     * 这个码所属的整族；不属于任何族返回 `null`（普通键：一个码就是一颗键）。
     *
     *  收集到族里任何一个码，认领集合就要扩成整族（调用点在 `KeyId.custom`）——
     *  只认一个码的后果是其余手势的码全部漏给系统，由系统执行它自己的默认动作。
     */
    fun familyOf(code: Int): Set<Int>? = FAMILIES.firstOrNull { code in it }

    /**
     * 这个码是不是 ROM 已经判好手势的那一档 —— `null` = 不是（走时长判定那条路）。
     *
     *  调用点只有注入侧的认领路径（`SideKeyInterceptor`）：认下之后直接派发，不再喂判定器。
     */
    fun gestureOf(code: Int): Gesture? = SPRUCE_GESTURES[code]

    /**
     * 这个码属于已知族、但 ROM **没给**它手势 —— 认下之后应当吞掉、不派发。
     *
     *  轻按 765 / 重按 766 / 上滑 770 / 下滑 771 / 真实手指 772 / 启动相机 773 / 按住 134
     *  都是按压过程中的**中间态**：喂给时长判定器会按「按下 + 抬手」补判一次单击，于是
     *  一次中间形态按压就执行了绑定的动作；放行给系统又会让 ROM 自己去拍照。两条都不对，只吞。
     */
    fun isNonGestureMember(code: Int): Boolean = familyOf(code) != null && gestureOf(code) == null

    /**
     * 这个码属于任何已知族 —— 注入侧据此拦住「把族码写成 `keyevent:` 动作」。
     *
     *  族码是**模块认领**的码（见 `KeyId.custom` 把认领集合扩成整族）。注入一个自己认领的码，
     *  事件会再走一遍认领路径：`isSynthetic` 只认 [KeyId.INJECTABLE_CODES] 那张表，族码不在里面，
     *  于是认领 → 执行 → 再注入，在 system_server 里成环。
     */
    fun isFamilyCode(code: Int): Boolean = code in ALL_CODES
}
