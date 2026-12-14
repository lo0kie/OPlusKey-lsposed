package com.lookie.opluskey.core.wire

import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.BranchCondition
import com.lookie.opluskey.core.model.ComboKey
import com.lookie.opluskey.core.model.ConfigFields
import com.lookie.opluskey.core.model.Gesture
import com.lookie.opluskey.core.model.GestureTrigger
import com.lookie.opluskey.core.model.KeyConfig
import com.lookie.opluskey.core.model.SceneRule
import com.lookie.opluskey.core.model.trigger
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 组合键（`Config.combos`）在**配置广播**里的那一条 extra。
 *
 * ## 为什么组合键必须广播
 *
 *  其余几张「表」（`app_names` / 规则表）只走落盘就够了 —— 读它们的是宿主，宿主本来就读得到那份文件。
 *  组合键不一样：**判「这两颗键凑成的是哪一档」发生在注入侧**（`ComboDetector`），而注入侧
 *  （system_server）进不去宿主的私有目录，手上只有广播解出来的那份 `Config`。
 *  不给它这一条，`Config.combos` 在那边恒为空 ⇒ 「有没有绑定」永远答否 ⇒ 两颗键照旧各走各的
 *  （那正是接线之前的表现）。
 *
 * ## 为什么是 JSON，不是自造分隔符
 *
 *  这一条里要装**动作 token**，而 `shell:` 那一档后面是整条命令 —— 里面 `|` `;` 换行什么都有。
 *  用可见字符当分隔符，迟早会被某条命令切坏。控制字符虽然能避开，但调试时 `dumpsys` / 日志里
 *  完全读不出来。
 *
 *  JSON 两样都占：转义由序列化器负责，人也能直接读。
 *
 * ## 与落盘那份的关系
 *
 *  字段与 `ConfigDto.ComboDto` 那一段**一一对应**，但**不复用那个类**：一个是文件格式、
 *  一个是广播格式，两者的演进节奏不同（广播可以随时加 extra，落盘改名等于换文件格式）。
 *  这也与 `ConfigFields`(广播) / `ConfigDto`(落盘) 分成两处的既有分工一致。
 */
object ComboWire {
    /** 广播里那条 extra 的名字（`ConfigBroadcast` 用）。 */
    const val EXTRA = "combos"

    /**
     * 编解码器 —— `ignoreUnknownKeys` 让「新版发、旧版收」不至于整条丢掉；
     * `encodeDefaults` 让接收侧拿到的每个字段都是明确值（不靠默认值脑补）。
     */
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    /**
     * 一档组合的广播形态。
     *
     *  键名与落盘那份取一样的字面量（`keys` / `single` / `long` / `longPressMs`）：两份都看的人
     *  不必在脑子里换算，而它们本来就是同一个模型的两个投影。
     */
    @Serializable
    private data class WireCombo(
        val id: String = "",
        /** 参与的键（`KeyId.id`）。 */
        val keys: List<String> = emptyList(),
        val enabled: Boolean = true,
        val single: String = Action.NONE,
        val long: String = Action.NONE,
        val longPressMs: Int = KeyConfig.DEFAULT_LONG_PRESS_MS,
        /** 长按连续触发（注入侧要它才排得出重复派发）。 */
        val longRepeat: Boolean = false,
        val longRepeatIntervalMs: Int = KeyConfig.DEFAULT_REPEAT_INTERVAL_MS,
        val longRepeatVibrate: Boolean = false,
        /**
         * 「长按松手才触发」—— 注入侧靠它决定到点是不是立刻派发。
         *
         *  **这三个字段必须一起带**：注入侧的组合键只从这条广播来（`ConfigChannel` 那一支），
         *  它读不到盘。少带一个，那一档在判定侧就永远是默认值 —— 「松手才触发」退化成到点触发、
         *  「松手执行额外动作」整条不派发，而界面上是能配、能落盘的（一半接线）。
         */
        val longFireOnRelease: Boolean = false,
        /** 「松手执行额外动作」的开关（与单键同名那一位同义）。 */
        val longReleaseOn: Boolean = false,
        /** 松手那一档的动作 token。 */
        val longRelease: String = Action.NONE,
        /**
         * **成员连击**（按住首键、唯一成员键连击）—— 注入侧 `ComboDetector` 判成员连击就取这些，
         * 动作落在这一档组合自己的槽上（与成员键单键多击解耦）。不带的话成员连击整条不生效。
         */
        @SerialName("member_double")
        val memberDouble: String = Action.NONE,
        @SerialName("member_double_on")
        val memberDoubleOn: Boolean = true,
        @SerialName("member_clicks")
        val memberClicks: Map<Int, String> = emptyMap(),
        @SerialName("member_clicks_on")
        val memberClicksOn: List<Int> = emptyList(),
        @SerialName("member_click_then_long")
        val memberClickThenLong: String = Action.NONE,
        @SerialName("member_click_then_long_on")
        val memberClickThenLongOn: Boolean = false,
        @SerialName("member_click_then_long_press_ms")
        val memberClickThenLongPressMs: Int = KeyConfig.DEFAULT_LONG_PRESS_MS,
        /**
         * 成员「单击后长按」的**时序与收尾** —— 判定侧（`GestureDetector` 那条连击链）读它们：
         * 不带的话那一档只能「到点即执行、不连发、没有松手动作」，界面上却摆着这几行。
         */
        @SerialName("member_click_then_long_fire_on_release")
        val memberClickThenLongFireOnRelease: Boolean = false,
        @SerialName("member_click_then_long_repeat")
        val memberClickThenLongRepeat: Boolean = false,
        @SerialName("member_click_then_long_repeat_interval_ms")
        val memberClickThenLongRepeatIntervalMs: Int = KeyConfig.DEFAULT_REPEAT_INTERVAL_MS,
        @SerialName("member_click_then_long_repeat_vibrate")
        val memberClickThenLongRepeatVibrate: Boolean = false,
        @SerialName("member_click_then_long_release_on")
        val memberClickThenLongReleaseOn: Boolean = false,
        @SerialName("member_click_then_long_release")
        val memberClickThenLongRelease: String = Action.NONE,
        /**
         * 这一档绑的是不是**多条命令** —— 只有广播这一列（与单键 `click_then_long_serial` 同一条）：
         * 注入侧读不到命令库，连发要按它排掉。
         */
        @SerialName("member_click_then_long_serial")
        val memberClickThenLongIsSerial: Boolean = false,
        /**
         * 成员「双击后长按」（成员第 3 击按住）/「三击后长按」（成员第 4 击按住）——
         * 与 [memberClickThenLong] 那一对同一口径，只差前面那几击的击数。
         *
         *  **判定侧要靠这一位**：连击链按「哪几击按住会变长按」数击数（`ChainSpec.thenLongClicks`），
         *  不带的话第 3 击按住不被认，会被当成普通三击派发出去。
         */
        @SerialName("member_double_then_long")
        val memberDoubleThenLong: String = Action.NONE,
        @SerialName("member_double_then_long_on")
        val memberDoubleThenLongOn: Boolean = false,
        @SerialName("member_triple_then_long")
        val memberTripleThenLong: String = Action.NONE,
        @SerialName("member_triple_then_long_on")
        val memberTripleThenLongOn: Boolean = false,
        /** 这两档各自的时序与收尾（与 [memberClickThenLongFireOnRelease] 那一族同名不同槽）。 */
        @SerialName("member_double_then_long_fire_on_release")
        val memberDoubleThenLongFireOnRelease: Boolean = false,
        @SerialName("member_double_then_long_repeat")
        val memberDoubleThenLongRepeat: Boolean = false,
        @SerialName("member_double_then_long_repeat_interval_ms")
        val memberDoubleThenLongRepeatIntervalMs: Int = KeyConfig.DEFAULT_REPEAT_INTERVAL_MS,
        @SerialName("member_double_then_long_repeat_vibrate")
        val memberDoubleThenLongRepeatVibrate: Boolean = false,
        @SerialName("member_double_then_long_release_on")
        val memberDoubleThenLongReleaseOn: Boolean = false,
        @SerialName("member_double_then_long_release")
        val memberDoubleThenLongRelease: String = Action.NONE,
        @SerialName("member_double_then_long_serial")
        val memberDoubleThenLongIsSerial: Boolean = false,
        @SerialName("member_triple_then_long_fire_on_release")
        val memberTripleThenLongFireOnRelease: Boolean = false,
        @SerialName("member_triple_then_long_repeat")
        val memberTripleThenLongRepeat: Boolean = false,
        @SerialName("member_triple_then_long_repeat_interval_ms")
        val memberTripleThenLongRepeatIntervalMs: Int = KeyConfig.DEFAULT_REPEAT_INTERVAL_MS,
        @SerialName("member_triple_then_long_repeat_vibrate")
        val memberTripleThenLongRepeatVibrate: Boolean = false,
        @SerialName("member_triple_then_long_release_on")
        val memberTripleThenLongReleaseOn: Boolean = false,
        @SerialName("member_triple_then_long_release")
        val memberTripleThenLongRelease: String = Action.NONE,
        @SerialName("member_triple_then_long_serial")
        val memberTripleThenLongIsSerial: Boolean = false,
        /**
         * 这一组自己的**四格窗口**（毫秒，等待 / 按住 × 固定窗口起点 开 / 关）；`0` = 跟随公共设置。
         *
         *  注入侧判定组合时读的就是它们 —— 不带的话每组只能等公共那几格，
         *  而界面上又能给每组各设一份（一半接线）。
         */
        val waitWindowMs: Int = ComboKey.WINDOW_FOLLOW_GLOBAL,
        val waitPairMs: Int = ComboKey.WINDOW_FOLLOW_GLOBAL,
        val holdWindowMs: Int = ComboKey.WINDOW_FOLLOW_GLOBAL,
        val holdFollowerMs: Int = ComboKey.WINDOW_FOLLOW_GLOBAL,
        /**
         * **这一组开没开「使用独立设置」** —— 少了它，上面那四格等于白带。
         *
         *  `Config.comboWindowsFor` 的第一句就是「独立设置关着就整份看公共」，
         *  而这个函数**跑在注入侧**（`ConfigChannel.windowsFor`）。它解出来的
         *  [ComboKey] 一旦缺这一位就走默认 `false` ⇒ 每组自己的窗口被忽略
         *  （真机症状：「独立的组合等待怎么调都没作用」）。
         */
        val useOwnSettings: Boolean = false,
        /**
         * **触发方式**（`ComboKey.mode`）—— `0` 窗口内先后按下 / `1` 先按住第一颗 / `2` 先按住第二颗。
         *
         *  **必须带**：判定侧（`ComboDetector.pairFor`）按它选判据，`ChordGuard` 按它判「这一档
         * 有没有动作可做」。少了这一项它们读成窗口那条，按住那两档在注入侧根本不成立
         *  —— 界面上配好了、按下去没反应，正是那类一半接线的老毛病。
         */
        val mode: Int = ComboKey.MODE_WAIT,
        /**
         * 这一档自己的「起点键要先按住多久」（毫秒，`ComboKey.holdMinMs`）；`0` = 跟随公共设置。
         *
         *  判定在注入侧（`ComboDetector` 的 `holdMinFor`）—— 不带这一项，每档只能等公共那一档，
         *  而界面上又能给每档各设一份（一半接线）。
         */
        val holdMinMs: Int = ComboKey.HOLD_MIN_FOLLOW_GLOBAL,
        /**
         * **系统场景**（`ComboKey.scenes`）—— 注入侧要它才判得出「这一组到底绑没绑动作」。
         *
         *  `ChordGuard` 决定吞不吞 ROM 的组合判定时，把「场景表非空」也算作有动作可做；
         *  少了这一项，只配了场景的组合在那边看起来一个动作都没绑 ⇒ 透传开着时不吞、
         *  宿主又照常执行场景，于是原生动作与模块动作各来一次。
         */
        val scenes: List<WireScene> = emptyList(),
        /**
         * **首键松手后仍执行它自己的长按**（`ComboKey.starterKeepLong`，`null` = 跟随公共设置）。
         *
         *  判定在注入侧（`ComboDetector.keepStarterLong` 收尾时读它决定补不补派）——
         *  不带这一项，那一档在判定侧永远是 `null` ⇒ 只跟公共值，界面在这里单独拨的一份
         *  等于没拨（真机症状：「开了独立设置、也拨了这一行，还是不补」）。
         *
         *  三态必须原样带过去：`null` 是「跟随公共」，不是 `false`。
         */
        val starterKeepLong: Boolean? = null,
        /**
         * **按顺序触发**（`ComboKey.ordered`）—— 判定在注入侧（`ComboDetector` 按序比对），
         *  不带这一位那一档永远按「只看集合」判，而界面上又能勾（一半接线）。
         */
        val ordered: Boolean = false,
        /**
         * 等待档的**固定窗口起点**（`ComboKey.fixedWindowStart`，`null` = 跟随公共设置）。
         *
         *  判定在注入侧（`ComboDetector` 判窗口起点）—— 不带这一项那一档永远读默认，
         *  而界面上又能给每档各设一份。三态必须原样带过去：`null` 是「跟随公共」，不是 `false`。
         */
        val fixedWindowStart: Boolean? = null,
        /**
         * 按住档的**固定窗口起点**（`ComboKey.holdFixedWindowStart`，`null` = 跟随公共设置）。
         *
         *  与上面那一位是**两个变量**（两张卡各管一种按法）。同样三态原样带 ——
         *  `null` 是「跟随公共」，不是 `false`。
         */
        val holdFixedWindowStart: Boolean? = null,
    )

    /**
     * 一个场景块在广播里的形态 —— 条件是 `BranchCondition.token`，各档动作是 `Action.token`
     * （表里没有的档位 = 这一档不参与）。
     *
     *  为什么在这里再写一份、不复用落盘那个 DTO：`wire` 不许依赖 `core/config`
     *  （注入侧只准依赖 model / log / reflect / wire，见 `docs/architecture/structure.md`），
     *  而这条 extra 正是注入侧在读。
     */
    @Serializable
    private data class WireScene(
        val conditions: List<String> = emptyList(),
        /** 档位 id → 动作 token（`single` / `double` / `long` / `click3` …）。 */
        val actions: Map<String, String> = emptyMap(),
        /**
         * **老的三格** —— 只为「装着新宿主、注入侧还是上一版」那一段过渡期留着。
         *
         *  新写法只认 [actions]；这三位与它同源、由 [of] 一起写出，读侧见到 [actions] 就忽略它们。
         *  注入侧下一次重启换上新代码之后可以整段删掉。
         */
        val single: String = Action.FOLLOW,
        val double: String = Action.FOLLOW,
        val long: String = Action.FOLLOW,
        /**
         * 松手那一格（`SceneRule.releaseOn` / `release`）—— 组合的场景表是**注入侧唯一**
         * 读得到的那一份（它同时给 `ChordGuard` 判「有没有动作可做」），所以松手动作也靠它过去：
         * 少了这两项，块里配的松手动作在判定侧连 `Release` 都发不出来。
         */
        val releaseOn: Boolean = false,
        val release: String = Action.NONE,
        /** 「单击后长按松手」那一格 —— 与 [release] 同属表外独立槽位。 */
        val chainReleaseOn: Boolean = false,
        val chainRelease: String = Action.NONE,
        val enabled: Boolean = true,
    ) {
        /** 认不出（空表 / 有一条条件读不懂）就整块丢掉 —— 与落盘那条同一口径。 */
        fun toScene(): SceneRule? {
            val parsed = conditions.map { BranchCondition.parse(it) }
            val bad = parsed.indexOfFirst { it == null }
            if (parsed.isEmpty() || bad >= 0) {
                XLog.w("组合键广播：场景块的条件认不出（整块丢掉）：${conditions.getOrNull(bad) ?: "空"}")
                return null
            }
            return SceneRule(
                conditions = parsed.filterNotNull(),
                actions = slotActions(),
                releaseOn = releaseOn,
                release = Action.parse(release),
                chainReleaseOn = chainReleaseOn,
                chainRelease = Action.parse(chainRelease),
                enabled = enabled,
            )
        }

        /** 档位 → 动作：**新格优先**，老格只补它没写到的档位（见 [single] 那段）。 */
        private fun slotActions(): Map<GestureTrigger, Action> {
            val out = LinkedHashMap<GestureTrigger, Action>()
            actions.forEach { (id, token) ->
                val trigger = GestureTrigger.ofId(id)
                if (trigger == null) {
                    XLog.w("组合键广播：场景块里有认不出的档位（丢掉这一档）：$id")
                } else {
                    out[trigger] = Action.parse(token)
                }
            }
            listOf("single" to single, "double" to double, "long" to long).forEach { (id, token) ->
                val trigger = Gesture.ofId(id)?.trigger() ?: return@forEach
                val action = Action.parse(token)
                if (action !is Action.Follow) out.putIfAbsent(trigger, action)
            }
            return out
        }

        companion object {
            fun of(scene: SceneRule): WireScene =
                WireScene(
                    conditions = scene.conditions.map { it.token },
                    actions =
                        scene.actions
                            .filterValues { it !is Action.Follow }
                            .mapKeys { GestureTrigger.idOf(it.key) }
                            .mapValues { it.value.token },
                    //  与 `actions` 同源，只为老读侧那一段过渡期（见字段说明）
                    single = scene.actionOf(Gesture.SINGLE.trigger()).token,
                    double = scene.actionOf(Gesture.DOUBLE.trigger()).token,
                    long = scene.actionOf(Gesture.LONG.trigger()).token,
                    releaseOn = scene.releaseOn,
                    release = scene.release.token,
                    chainReleaseOn = scene.chainReleaseOn,
                    chainRelease = scene.chainRelease.token,
                    enabled = scene.enabled,
                )
        }
    }

    /**
     * 组合键列表 → 广播里那个字符串。空表也给空串（接收侧按「没有组合键」处理）。
     *
     *  「成员单击后长按绑的是不是多条命令」那一列**由 [ComboKey] 自己带着**
     *  （`memberClickThenLongIsSerial`）：命令库在宿主私有目录、注入侧读不到，所以由发送侧
     *  在组广播之前现算、盖进那份副本里（见 `ConfigBroadcast.intent`）—— 本函数只负责编码。
     */
    fun encode(combos: List<ComboKey>): String =
        if (combos.isEmpty()) {
            ""
        } else {
            try {
                json.encodeToString(
                    ListSerializer(WireCombo.serializer()),
                    combos.map(::toWire),
                )
            } catch (e: Throwable) {
                //  拼不出就退回空串：宁可这一版组合键不生效，也不能让发送侧抛出去
                XLog.w("组合键广播编码失败（本次不带组合键）：${e.javaClass.simpleName}", e)
                ""
            }
        }

    /**
     * 广播里那个字符串 → 组合键列表。
     *
     *  认不出的条目**整条丢掉**（与落盘那条同一口径）：一条写坏的组合键如果兜成「永远成立」，
     *  会把两颗键的单键判定一起摘掉 —— 表现是「按了没反应」，比「这一档不生效」难查得多。
     *  整段读不懂就当作没有组合键，绝不上抛（这段跑在 AMS 广播入口，抛出去就是 system_server 崩）。
     */
    fun decode(raw: String?): List<ComboKey> {
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val list = json.decodeFromString(ListSerializer(WireCombo.serializer()), raw)
            val parsed = list.mapNotNull { it.toCombo() }
            if (parsed.size != list.size) {
                XLog.w("组合键广播：${list.size - parsed.size} 档认不出（已丢弃）")
            }
            parsed
        } catch (e: Throwable) {
            XLog.w("组合键广播读不懂（按没有组合键处理）：${e.javaClass.simpleName}", e)
            emptyList()
        }
    }

    private fun toWire(combo: ComboKey): WireCombo =
        WireCombo(
            id = combo.id,
            keys = combo.keys,
            enabled = combo.enabled,
            single = combo.single.token,
            long = combo.long.token,
            longPressMs = combo.longPressMs,
            longRepeat = combo.longRepeat,
            longRepeatIntervalMs = combo.longRepeatIntervalMs,
            longRepeatVibrate = combo.longRepeatVibrate,
            longFireOnRelease = combo.longFireOnRelease,
            longReleaseOn = combo.longReleaseOn,
            longRelease = combo.longRelease.token,
            memberDouble = combo.memberDouble.token,
            memberDoubleOn = combo.memberDoubleOn,
            memberClicks = combo.memberClicks.mapValues { it.value.token },
            memberClicksOn = combo.memberClicksOn.sorted(),
            memberClickThenLong = combo.memberClickThenLong.token,
            memberClickThenLongOn = combo.memberClickThenLongOn,
            //  0 是「跟随公共」的哨兵（`ComboKey.MEMBER_CTL_PRESS_MS_FOLLOW_GLOBAL`）：发送侧
            //  在编之前已经把它解析成生效值盖进副本（见 `ConfigBroadcast`），走到这里还是 0
            //  只可能是有人没盖 —— 那一下按出厂值发，不能把 0 发过去（注入侧会当成「到点即长按」）。
            memberClickThenLongPressMs =
                combo.memberClickThenLongPressMs.takeIf { it > 0 } ?: KeyConfig.DEFAULT_LONG_PRESS_MS,
            memberClickThenLongFireOnRelease = combo.memberClickThenLongFireOnRelease,
            memberClickThenLongRepeat = combo.memberClickThenLongRepeat,
            memberClickThenLongRepeatIntervalMs = combo.memberClickThenLongRepeatIntervalMs,
            memberClickThenLongRepeatVibrate = combo.memberClickThenLongRepeatVibrate,
            memberClickThenLongReleaseOn = combo.memberClickThenLongReleaseOn,
            memberClickThenLongRelease = combo.memberClickThenLongRelease.token,
            memberClickThenLongIsSerial = combo.memberClickThenLongIsSerial,
            memberDoubleThenLong = combo.memberDoubleThenLong.token,
            memberDoubleThenLongOn = combo.memberDoubleThenLongOn,
            memberTripleThenLong = combo.memberTripleThenLong.token,
            memberTripleThenLongOn = combo.memberTripleThenLongOn,
            memberDoubleThenLongFireOnRelease = combo.memberDoubleThenLongFireOnRelease,
            memberDoubleThenLongRepeat = combo.memberDoubleThenLongRepeat,
            memberDoubleThenLongRepeatIntervalMs = combo.memberDoubleThenLongRepeatIntervalMs,
            memberDoubleThenLongRepeatVibrate = combo.memberDoubleThenLongRepeatVibrate,
            memberDoubleThenLongReleaseOn = combo.memberDoubleThenLongReleaseOn,
            memberDoubleThenLongRelease = combo.memberDoubleThenLongRelease.token,
            memberDoubleThenLongIsSerial = combo.memberDoubleThenLongIsSerial,
            memberTripleThenLongFireOnRelease = combo.memberTripleThenLongFireOnRelease,
            memberTripleThenLongRepeat = combo.memberTripleThenLongRepeat,
            memberTripleThenLongRepeatIntervalMs = combo.memberTripleThenLongRepeatIntervalMs,
            memberTripleThenLongRepeatVibrate = combo.memberTripleThenLongRepeatVibrate,
            memberTripleThenLongReleaseOn = combo.memberTripleThenLongReleaseOn,
            memberTripleThenLongRelease = combo.memberTripleThenLongRelease.token,
            memberTripleThenLongIsSerial = combo.memberTripleThenLongIsSerial,
            waitWindowMs = combo.waitWindowMs,
            waitPairMs = combo.waitPairMs,
            holdWindowMs = combo.holdWindowMs,
            holdFollowerMs = combo.holdFollowerMs,
            useOwnSettings = combo.useOwnSettings,
            mode = combo.mode,
            holdMinMs = combo.holdMinMs,
            scenes = combo.scenes.map { WireScene.of(it) },
            starterKeepLong = combo.starterKeepLong,
            ordered = combo.ordered,
            fixedWindowStart = combo.fixedWindowStart,
            holdFixedWindowStart = combo.holdFixedWindowStart,
        )

    /**
     * 一条 → [ComboKey]；认不出返回 `null`。
     *
     *  判据与 `ConfigDto.ComboDto.toCombo` 相同：没有 id 当不了身份（界面上选哪一行靠它），
     *  成员不足 [ComboKey.MIN_KEYS] 颗判不出来（一颗不叫组合）；截断按**判定侧**的
     *  [ComboKey.MAX_JUDGE_KEYS]（理由同那边：界面最多造三颗，但手改文件写进来的
     *  判定侧认，收口在界面的 `MAX_KEYS` 上等于让多成员形态永远到不了判定器）。
     */
    private fun WireCombo.toCombo(): ComboKey? {
        val members = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (id.isEmpty() || members.size < ComboKey.MIN_KEYS) return null
        return ComboKey(
            id = id,
            keys = members.take(ComboKey.MAX_JUDGE_KEYS),
            enabled = enabled,
        ).copy(
            single = Action.parse(single),
            long = Action.parse(long),
            longPressMs = clampLongPress(longPressMs),
            longRepeat = longRepeat,
            longRepeatIntervalMs = clampRepeatInterval(longRepeatIntervalMs),
            longRepeatVibrate = longRepeatVibrate,
            longFireOnRelease = longFireOnRelease,
            longReleaseOn = longReleaseOn,
            longRelease = Action.parse(longRelease),
            //  **成员连击**：与单键多击同一个读法（开关 + 动作分两格，表里只留认得出的）。
            memberDouble = Action.parse(memberDouble),
            memberDoubleOn = memberDoubleOn,
            memberClicks =
                memberClicks.entries
                    .mapNotNull { (n, token) ->
                        val action = Action.parse(token)
                        if (n < 3 || action is Action.None) null else n to action
                    }.toMap(),
            memberClicksOn = memberClicksOn.filter { it >= 3 }.toSet(),
            memberClickThenLong = Action.parse(memberClickThenLong),
            memberClickThenLongOn = memberClickThenLongOn,
            memberClickThenLongPressMs = clampLongPress(memberClickThenLongPressMs),
            //  这一档的时序与收尾（注入侧判定要读）：间隔与单键那一族同一个区间
            memberClickThenLongFireOnRelease = memberClickThenLongFireOnRelease,
            memberClickThenLongRepeat = memberClickThenLongRepeat,
            memberClickThenLongRepeatIntervalMs = clampRepeatInterval(memberClickThenLongRepeatIntervalMs),
            memberClickThenLongRepeatVibrate = memberClickThenLongRepeatVibrate,
            memberClickThenLongReleaseOn = memberClickThenLongReleaseOn,
            memberClickThenLongRelease = Action.parse(memberClickThenLongRelease),
            memberClickThenLongIsSerial = memberClickThenLongIsSerial,
            //  「双击后长按」/「三击后长按」：判定侧按这两档数击数与排长按枪，与上面那一族成对
            memberDoubleThenLong = Action.parse(memberDoubleThenLong),
            memberDoubleThenLongOn = memberDoubleThenLongOn,
            memberTripleThenLong = Action.parse(memberTripleThenLong),
            memberTripleThenLongOn = memberTripleThenLongOn,
            memberDoubleThenLongFireOnRelease = memberDoubleThenLongFireOnRelease,
            memberDoubleThenLongRepeat = memberDoubleThenLongRepeat,
            memberDoubleThenLongRepeatIntervalMs = clampRepeatInterval(memberDoubleThenLongRepeatIntervalMs),
            memberDoubleThenLongRepeatVibrate = memberDoubleThenLongRepeatVibrate,
            memberDoubleThenLongReleaseOn = memberDoubleThenLongReleaseOn,
            memberDoubleThenLongRelease = Action.parse(memberDoubleThenLongRelease),
            memberDoubleThenLongIsSerial = memberDoubleThenLongIsSerial,
            memberTripleThenLongFireOnRelease = memberTripleThenLongFireOnRelease,
            memberTripleThenLongRepeat = memberTripleThenLongRepeat,
            memberTripleThenLongRepeatIntervalMs = clampRepeatInterval(memberTripleThenLongRepeatIntervalMs),
            memberTripleThenLongRepeatVibrate = memberTripleThenLongRepeatVibrate,
            memberTripleThenLongReleaseOn = memberTripleThenLongReleaseOn,
            memberTripleThenLongRelease = Action.parse(memberTripleThenLongRelease),
            memberTripleThenLongIsSerial = memberTripleThenLongIsSerial,
            //  四格窗口：0 = 跟随公共设置，原样留着；设过的钳进那一档区间（手改的越界值在这里收口）
            waitWindowMs = clampFollow(waitWindowMs),
            waitPairMs = clampFollow(waitPairMs),
            holdWindowMs = clampFollow(holdWindowMs),
            holdFollowerMs = clampFollow(holdFollowerMs),
            //  「这一组开了独立设置」—— 与上面那四格是一组：
            //  少了这一位，四格窗口在判定侧永远算不出来（见 `WireCombo` 里那段说明）
            useOwnSettings = useOwnSettings,
            //  触发方式：认不出的取值退回窗口那条，三颗及以上的按住由 `modeFor` 挡回去
            mode = ComboKey.modeFor(mode, members.size),
            //  「起点键要先按住多久」：0 = 跟随公共设置，原样留着；设过的钳进那一档区间
            holdMinMs = if (holdMinMs <= 0) ComboKey.HOLD_MIN_FOLLOW_GLOBAL else clampHoldMin(holdMinMs),
            //  场景表：注入侧只读「非空与否」，但整块带过来才能让两边看到的是同一张表
            scenes = scenes.mapNotNull { it.toScene() },
            //  三态原样带：`null` = 跟随公共设置（见 `WireCombo` 里那段的说明）
            starterKeepLong = starterKeepLong,
            ordered = ordered,
            fixedWindowStart = fixedWindowStart,
            holdFixedWindowStart = holdFixedWindowStart,
        )
    }

    /** 四格窗口里的某一格：`0` 原样留着（= 跟随公共），设过的钳进字段表那一档。 */
    private fun clampFollow(value: Int): Int = if (value <= 0) ComboKey.WINDOW_FOLLOW_GLOBAL else clampWindow(value)

    /** 按键间隔钳进字段表那一档（与公共那份同一个区间，上下限只写一次）。 */
    private fun clampWindow(value: Int): Int {
        val kind = ConfigFields.F_COMBO_WAIT_WINDOW_MS.kind as? ConfigFields.Kind.Number ?: return value
        return value.coerceIn(kind.min, kind.max)
    }

    /** 「首键要先按住多久」同上：区间只在字段表写一次。 */
    private fun clampHoldMin(value: Int): Int {
        val kind = ConfigFields.F_COMBO_HOLD_MIN_MS.kind as? ConfigFields.Kind.Number ?: return value
        return value.coerceIn(kind.min, kind.max)
    }

    /**
     * 长按阈值钳进字段表那一档区间。
     *
     *  与单键共用同一个区间（`ConfigFields.F_LONG_PRESS_MS`）：它量的是同一件事，而上下限只该
     *  在那一张表里写一次。手改的广播 / 老版本写进来的越界值在这里收口。
     */
    private fun clampLongPress(value: Int): Int {
        val kind = ConfigFields.F_LONG_PRESS_MS.kind as? ConfigFields.Kind.Number ?: return value
        return value.coerceIn(kind.min, kind.max)
    }

    /** 连发间隔钳进字段表那一档（与单键的「连续触发间隔」同一个区间）。 */
    private fun clampRepeatInterval(value: Int): Int {
        val kind = ConfigFields.F_REPEAT_INTERVAL_MS.kind as? ConfigFields.Kind.Number ?: return value
        return value.coerceIn(kind.min, kind.max)
    }
}
