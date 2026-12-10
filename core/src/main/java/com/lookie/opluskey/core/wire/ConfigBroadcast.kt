package com.lookie.opluskey.core.wire

import android.content.Intent
import android.os.Bundle
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.ComboKey
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.ConfigFields
import com.lookie.opluskey.core.model.GestureTrigger
import com.lookie.opluskey.core.model.GlobalConfig
import com.lookie.opluskey.core.model.KeyConfig
import com.lookie.opluskey.core.model.KeyId
import com.lookie.opluskey.core.param.KeyParams
import com.lookie.opluskey.core.param.Params

/** 配置的广播线格式：宿主 / 设置页发往注入侧（system_server）的编解码。 */
object ConfigBroadcast {
    const val ACTION_CONFIG = "com.lookie.opluskey.CONFIG"

    // 各项 extra 的名字**不在这里写**：同一个逻辑字段的两套名字（落盘 JSON 的键 + 本广播的 extra 名）
    //  成对收在 `core/model/ConfigFields` 一处，这里只引用 `*_EXTRA` 那一列。两列的取值不一样
    //  （`longPressMs` 对 `long_press_ms`），分开放时改一边编译器不会提醒另一边。

    /**
     * 一条配置广播的**内容指纹**（仅用于「设置页手上这份」与「注入侧那份」是不是同一个）。
     *
     *  注入侧原来只回一个「收到过配置没有」的布尔 —— 那答不了「后来改过的那一次到了没有」：
     *  开机时收到过一条，之后哪条广播丢了，它那边还是旧配置，界面照样报「正常」。
     *  这里两边算同一个指纹，设置页比一次就知道同步没同步。
     *
     *  按 **extras** 算而不是按 [Config] 算：注入侧拿到的是广播解出来的对象，若按对象算，
     *  `longIsSerial` 这类由发送侧现算的字段、以及 `normalizeForGesture` 的归一化都会让
     *  同一份配置在两边的指纹不同 —— 那是假警报。指纹只回答「发出去的那条 = 收到的那条」。
     *
     *  注意：**只做同源比对，不做安全判据**（`hashCode` 有碰撞可能）：用途是让「设置生效」
     *  那一段说实话，不是访问控制。
     *
     *  每一项的取值都经 `describeExtra` 归一成跨进程稳定的字符串（对象身份哈希不能进指纹）。
     */
    fun tag(intent: Intent): String {
        val extras = intent.extras
        val keys = extras?.keySet()?.sorted().orEmpty()
        val sb = StringBuilder()
        for (k in keys) {
            sb
                .append(k)
                .append('=')
                .append(describeExtra(extras?.let { rawExtra(it, k) }))
                .append(';')
        }
        return sb
            .toString()
            .hashCode()
            .toUInt()
            .toString(16)
    }

    /**
     * 取一个 extra 的原始值（只给 [tag] 用）。
     *
     * `Bundle.get(String)` 在 API 33 起弃用（返回 `Any?`、类型不安全），替代品是各类型的 getter
     * ⇒ 这里按 [ConfigFields] 那张**字段表**登记的类型分派（原先是在这里手抄第三份字段名单，
     * 于是「新增一个字段、类型忘了在这一列登记」这件事只表现为指纹算错）。
     *
     *  注意：**不能「挨个类型试」**：类型不匹配时 `getString` 抛 `ClassCastException`（不是返回 null）。
     *  注意：本函数在**注入侧**（system_server）也会被调到（见 `ConfigChannel`）⇒ 整体 catch 兜住，
     *  取值失败只当「这个键没值」（与旧的 `Bundle.get` 返回 null 同一个结果），绝不让异常越出去。
     *  表里没登记的名字按**文本**取（与本表出现之前那条兜底分支同一个口径）。
     */
    private fun rawExtra(
        extras: Bundle,
        k: String,
    ): Any? =
        try {
            // 逐键那几项在广播里带 `<keyId>_` 前缀，字段表登记的是基础名 —— 取类型之前先剥掉，
            //  否则类型永远判成「没登记」，`getString` 撞上 int / bool 直接抛。
            when (ConfigFields.kindOfExtra(ConfigFields.baseExtraName(k))) {
                is ConfigFields.Kind.Bool -> {
                    extras.getBoolean(k)
                }

                is ConfigFields.Kind.Number -> {
                    extras.getInt(k)
                }

                is ConfigFields.Kind.Text -> {
                    extras.getString(k)
                }

                // 表里没登记、也不是逐键字段（每键的 code / name 这种）：按原始值取，
                //  不做类型断言 —— 这一句只服务指纹，取不到就 null。
                else -> {
                    @Suppress("DEPRECATION")
                    extras.get(k)
                }
            }
        } catch (e: Throwable) {
            null
        }

    /**
     * [tag] 的发送侧入口：按 [intent] 的口径算，与接收侧逐字节对得上。
     * [longSerialOf] 与 [intent] 同源 —— 由调用方算好（见那里的说明）。
     */
    fun tag(
        config: Config,
        longSerialOf: (KeyId) -> Boolean,
        chainSerialOf: (KeyId) -> Boolean = { false },
        comboChainSerialOf: (ComboKey) -> Boolean = { false },
    ): String = tag(intent(config, longSerialOf, chainSerialOf, comboChainSerialOf))

    /**
     * 把一份配置编成广播；宿主与设置页共用此构造器，格式只在这里写一次。
     *
     *  逐项 extra 的名字与类型由 `ConfigFields` 那张**字段表**给出（本层只负责把值放进 intent），
     *  于是加一个字段不必再来这里改一遍 —— 这里原来是全项目第三个手抄字段名单的地方。
     *
     *  [longSerialOf] 由**调用方**算好传进来（**逐键**问）：那一位要读宿主私有目录里的命令库
     *  （`CommandLibrary.longIsSerial`，两个调用方都与宿主同 uid、读得到，且此路径不在按键热路径上）。
     *  本包因此**不认识落盘那包** —— 注入侧要 import 它，这条编译期保证不能靠传递依赖绕开
     *  （见 `docs/architecture/decoupling.md` 动作 3）。
     *
     *  注意 **这个 Intent 没有 `setPackage`，不要直接 `sendBroadcast`**：那样它就是一条**隐式广播**，
     *  任何 App 都收得到 —— 而 payload 里有整份配置（自定义键名、绑定动作、命令引用）。
     *  一律经 [PageWire.send] 发（它负责 `setPackage(宿主包名)` 与「发不出去不外抛」）。
     *  今天唯一的发送点是 `host/GestureReceiver`，走的就是那条路（见 `PageWire` 的类注释）。
     *
     *  注意：`longIsSerial` 是**发送侧现算**的一位，不是 `KeyConfig` 上存着的那个属性 ——
     *  所以这里按调用方给的值覆盖掉，读属性的话这一位恒为 `false`（它只由注入侧从广播解出来）。
     */
    fun intent(
        config: Config,
        longSerialOf: (KeyId) -> Boolean,
        /**
         * 「单击后长按」那一档绑的是不是多条命令 —— 与 [longSerialOf] 同一条来路（命令库在宿主私有目录）。
         *
         *  单独一个参数而不是让调用方在 `longSerialOf` 里混着算：两处是**两个不同的动作**，
         *  一个 lambda 里揉在一起，读的人没法知道它答的是哪一档。
         */
        chainSerialOf: (KeyId) -> Boolean = { false },
        /**
         * 组合键的**成员「单击后长按」**绑的是不是多条命令 —— 与 [chainSerialOf] 同一条来路，
         * 只是主语是某一档组合（动作挂在 `ComboKey` 上）。连发要在注入侧按它排掉。
         */
        comboChainSerialOf: (ComboKey) -> Boolean = { false },
    ): Intent {
        val intent = Intent(ACTION_CONFIG).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val keys = config.allKeys
        // 清单先放：接收侧要先知道**有哪些键**，才知道该按哪些前缀去取逐键字段。
        intent.putExtra(ConfigFields.KEY_IDS_EXTRA, keys.joinToString(",") { it.id })
        intent.putExtra(ConfigFields.KEY_IDS_V2_EXTRA, keys.joinToString(ConfigFields.KEY_IDS_SEPARATOR) { it.id })
        for (k in keys) {
            intent.putExtra(extraName(k.id, ConfigFields.KEY_CODE_EXTRA), k.keyCode)
            intent.putExtra(extraName(k.id, ConfigFields.KEY_NAME_EXTRA), k.label)
            //  每颗键发两个 map：设置项与动作表。加一项设置 / 加一档手势都不用再动这一层
            //  （从前是几十列 `F_*`，每加一格要改三处）。
            val key = config.key(k)
            //  **生效值**：没开「使用独立设置」时，单击那三项与后长按按住时长取公共那一份
            //  —— 注入侧读不到 `GlobalConfig`，必须在发送侧解析好。
            var p = key.params
            if (!key.useOwnSettings) {
                p =
                    p
                        .with(KeyParams.DOUBLE_CLICK_MS, config.global.doubleClickMs)
                        .with(KeyParams.WAIT_MULTI_WINDOW, config.global.waitMultiWindow)
                        .with(KeyParams.MULTI_WAIT_MS, config.global.multiWaitMs)
                        .with(KeyParams.CLICK_THEN_LONG_PRESS_MS, config.global.clickThenLongPressMs)
            }
            //  下面这一批是**发送侧现算**的派生位（注入侧读不到命令库 / 场景表）：
            //  · `longIsSerial` / `clickThenLongIsSerial`：串行命令排连发要用；
            //  · `scene*`：抬手那一刻发不发 `Release` / 这一档算不算「有人要」；
            //  · `judgeClicks`：数到第几击封顶（含场景里绑的那几档）。
            p =
                p
                    .with(KeyParams.LONG_IS_SERIAL, longSerialOf(k))
                    .with(KeyParams.CLICK_THEN_LONG_IS_SERIAL, chainSerialOf(k))
                    .with(KeyParams.DOUBLE_THEN_LONG_IS_SERIAL, key.params[KeyParams.DOUBLE_THEN_LONG_IS_SERIAL])
                    .with(KeyParams.TRIPLE_THEN_LONG_IS_SERIAL, key.params[KeyParams.TRIPLE_THEN_LONG_IS_SERIAL])
                    .with(KeyParams.SCENE_RELEASE, key.scenes.any { it.hasRelease })
                    .with(KeyParams.SCENE_LONG, key.scenes.any { it.longBound })
                    .with(KeyParams.SCENE_CHAIN, key.scenes.any { it.chainBound })
                    .with(KeyParams.SCENE_CHAIN_RELEASE, key.scenes.any { it.hasChainRelease })
                    .with(KeyParams.JUDGE_CLICKS, key.judgeLimit)
            intent.putExtra(extraName(k.id, ConfigFields.KEY_PARAMS_EXTRA), HashMap(p.toMap()))
            intent.putExtra(
                extraName(k.id, ConfigFields.KEY_ACTIONS_EXTRA),
                HashMap(key.actions.entries.associate { (trigger, action) -> trigger.id to action.token }),
            )
            intent.putExtra(extraName(k.id, ConfigFields.KEY_ENABLED_EXTRA), key.enabled)
            intent.putExtra(extraName(k.id, ConfigFields.KEY_OWN_EXTRA), key.useOwnSettings)
        }
        putFields(intent, config.global.fieldValues(), ConfigFields.GLOBAL_FIELDS)
        // 组合键是**必须**广播的少数几张表之一（理由见 [ComboWire]）：判「这两颗键凑成哪一档」
        //  发生在注入侧，而它读不到宿主私有目录里的配置文件。空表不放这一条 —— 与「没有组合键」
        //  同一个结果，还省掉一次序列化。
        if (config.combos.isNotEmpty()) {
            //  「成员单击后长按」那一档绑的是不是多条命令 —— 同一类**发送侧现算**的一位
            //  （命令库在宿主私有目录，注入侧读不到），来路与单键那两位一样。
            //  **盖进副本再编**：线格式只读 `ComboKey` 自己那一位，不必为它多开一个编码参数；
            //  指纹也算在同一份 intent 上（`tag(config, …)` = `tag(intent(…))`），两边不会各算一份。
            //
            //  「成员后长按的按住时长」同一条：盘上那一格可能是 0（跟随公共），
            //  注入侧读不到 `GlobalConfig` 那一份（`F_GLOBAL_COMBO_MEMBER_CTL_PRESS_MS` 不进广播），
            //  所以在这一步按「这一档开没开独立设置」解析成生效值再发。
            val stamped =
                config.combos.map {
                    it.copy(
                        memberClickThenLongIsSerial = comboChainSerialOf(it),
                        memberClickThenLongPressMs = config.comboMemberThenLongPressFor(it),
                    )
                }
            intent.putExtra(ComboWire.EXTRA, ComboWire.encode(stamped))
        }
        return intent
    }

    /**
     * 逐键 extra 的完整名：`<id>_<基础名>`。拼法只在这里一处。
     *
     *  公开是因为接收侧还要判「这条广播带没带某一项」（`ConfigChannel` 判主开关时必须先知道
     *  完整名，否则 `hasExtra` 永远为假 —— 那会让「关掉接管」这个动作静默失效）。
     */
    fun extraName(
        id: String,
        base: String,
    ): String = keyPrefix(id) + base

    private fun keyPrefix(id: String): String = id + "_"

    /** 按字段表把一份取值写进广播的 extras（[ConfigFields.Field.extra] 为 `null` 的项跳过）。 */
    private fun putFields(
        intent: Intent,
        v: ConfigFields.Values,
        fields: List<ConfigFields.Field>,
        prefix: String = "",
    ) {
        for (f in fields) {
            val name = f.extra ?: continue
            val full = prefix + name
            when (f.kind) {
                is ConfigFields.Kind.Bool -> intent.putExtra(full, v.bool(f))
                is ConfigFields.Kind.Number -> intent.putExtra(full, v.number(f))
                is ConfigFields.Kind.Text -> intent.putExtra(full, v.text(f))
            }
        }
    }

    /**
     * 把一条配置广播解回 [Config]。
     * 调用点在 AMS 广播入口的 hooker（热路径）：只取 extra 拼对象，不做查找与 IO。
     *
     *  **畸形广播返回 `null`**（整段兜 `Throwable` 并记一行 `w`）：拼装一旦抛出去就是
     *  system_server 崩溃，所以这道防线放在这里、不再依赖调用点。`null` 的含义是「这条广播作废」，
     *  调用方（`ConfigChannel.read`）据此保持上一份配置不动 —— 缺项仍然按字段表取默认值，
     *  那是「这条广播本来就不带它」，与「解不出来」是两件事。
     *
     *  取值仍按 `ConfigFields` 的字段表来（类型与默认值都在那张表里，本层不再逐项抄）；
     *  顶层那两位「已确认」标记不进广播（它们只落盘，见 `ConfigFields.F_DISCLAIMER`）⇒ 取默认。
     */
    fun parse(intent: Intent): Config? =
        try {
            val declared =
                intent
                    .getStringExtra(ConfigFields.KEY_IDS_V2_EXTRA)
                    ?.split(ConfigFields.KEY_IDS_SEPARATOR)
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: intent
                        .getStringExtra(ConfigFields.KEY_IDS_EXTRA)
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
            // 缺清单（没有 `key_ids` 那一项）就只认内置键 —— 与这一版之前的广播等价。
            val ids = if (declared.isEmpty()) KeyId.builtins.map { it.id } else declared.distinct()
            val pairs = ids.mapNotNull { keyAt(intent, it) }
            val keys = pairs.toMap()
            Config.ofFields(
                keys,
                GlobalConfig.ofFields(readFields(intent, ConfigFields.GLOBAL_FIELDS)),
                ConfigFields.Values(emptyMap()),
                pairs.map { it.first }.filter { it.isCustom },
                // 组合键（`ComboWire`）：注入侧判「这两颗键有没有绑定」全靠这一条 ——
                //  它读不到配置文件，缺了这一项就等于「一颗组合键都没配」。
                combos = ComboWire.decode(intent.getStringExtra(ComboWire.EXTRA)),
            )
        } catch (e: Throwable) {
            // 判据级：这条广播作废时日志里必须有这一行，否则表现是「发了配置、注入侧还是旧的那份」
            XLog.w("配置广播解析失败（这条作废，沿用上一份配置）：${e.javaClass.simpleName}: ${e.message}", e)
            null
        }

    /**
     * 从广播里拼一颗键 —— 键身份 + 它那一组字段。
     *
     *  自定义键的**身份**来自 `key_ids`（`ck1` 这种），键码 / 名字是它的两个属性；
     *  没有正键码的键**不收**：认领不了，收进来只会多一份永远匹配不到的配置。
     */
    private fun keyAt(
        intent: Intent,
        id: String,
    ): Pair<KeyId, KeyConfig>? {
        val key =
            if (id == KeyId.PLUS.id) {
                KeyId.PLUS
            } else {
                val code = intent.getIntExtra(extraName(id, ConfigFields.KEY_CODE_EXTRA), 0)
                if (code <= 0) {
                    //  静默 return 会让「这颗键连同它的绑定整批消失」查不到原因：留一行账。
                    XLog.w("配置广播：自定义键 $id 没有正键码（$code），这一颗与它的绑定一起丢弃")
                    return null
                }
                val name = intent.getStringExtra(extraName(id, ConfigFields.KEY_NAME_EXTRA)) ?: id
                KeyId.custom(id, name, code)
            }
        return key to
            KeyConfig(
                id = key,
                enabled = intent.getBooleanExtra(extraName(id, ConfigFields.KEY_ENABLED_EXTRA), true),
                actions =
                    stringMap(intent, extraName(id, ConfigFields.KEY_ACTIONS_EXTRA))
                        .mapNotNull { (triggerId, token) ->
                            GestureTrigger.ofId(triggerId)?.let { it to Action.parse(token) }
                        }.toMap(),
                params = Params.of(stringMap(intent, extraName(id, ConfigFields.KEY_PARAMS_EXTRA))),
                //  场景表**不走广播**（见 `KeyConfig.scenes`）：注入侧只认那几位 `scene*` 派生位。
                scenes = emptyList(),
                useOwnSettings = intent.getBooleanExtra(extraName(id, ConfigFields.KEY_OWN_EXTRA), false),
            )
    }

    /**
     * 按字段表从广播里取值 —— 缺项走字段表里登记的默认值（与 `ConfigCodec` 同一张表、同一套默认值）。
     *
     *  与落盘那一路的**唯一差别**在布尔：广播这边用 `getBooleanExtra(key, default)`（缺项补默认值，
     *  与「这条广播本来就不带它」的语义一致），而 JSON 那边是 `optBoolean(key)`（缺项得 `false`，
     *  见 `ConfigCodec.readFields` 那个坑的说明）。
     */

    @Suppress("DEPRECATION")
    private fun stringMap(
        intent: Intent,
        name: String,
    ): Map<String, String> =
        (intent.getSerializableExtra(name) as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
            ?.toMap()
            .orEmpty()

    private fun readFields(
        intent: Intent,
        fields: List<ConfigFields.Field>,
        prefix: String = "",
    ): ConfigFields.Values {
        val values = mutableMapOf<ConfigFields.Field, Any>()
        for (f in fields) {
            val base = f.extra ?: continue
            val name = prefix + base
            when (val kind = f.kind) {
                is ConfigFields.Kind.Bool -> {
                    values[f] = intent.getBooleanExtra(name, kind.default)
                }

                is ConfigFields.Kind.Number -> {
                    values[f] = intent.getIntExtra(name, kind.default).coerceIn(kind.min, kind.max)
                }

                is ConfigFields.Kind.Text -> {
                    values[f] = intent.getStringExtra(name) ?: kind.default
                }
            }
        }
        return ConfigFields.Values(values)
    }
}

/**
 * 一个 extra 的**跨进程稳定**表示（只给 `ConfigBroadcast.tag` 用）。
 *
 *  `Bundle.get()` 拿到的是对象本身，直接拼进指纹用的是它的 `toString()` —— 对 `Bundle` /
 *  `ArrayList` 这类对象那是**身份哈希**，收发两端各建一份必然不相等，指纹于是恒不等、
 * 「设置生效」永远报不出来。所以：标量用值；其余用类型名 + 长度 + **内容摘要**（两边从同一条
 * 广播解出来的副本，这些量都一致；摘要而不是逐元素拼接，是为了不让指纹随配置一起变长）。
 *
 *  写成文件级私有函数而不是 [ConfigBroadcast] 的成员：那个对象的函数条数贴着 detekt
 *  `TooManyFunctions` 那一档。
 */
private fun describeExtra(value: Any?): String {
    if (value == null) return "null"
    return when (value) {
        is CharSequence -> {
            value.toString()
        }

        is Number -> {
            value.toString()
        }

        is Boolean -> {
            value.toString()
        }

        is Char -> {
            value.toString()
        }

        //  复合类型：类型名 + 长度**+ 内容摘要**。只记长度的话，同长度换内容（改了一个包名 /
        //  换了一条命令）指纹不变，「设置生效」就会把一次真的改动报成「没变」。
        //  摘要用 `String.hashCode`：Java 规格里写死了算法，跨进程 / 跨版本都一致。
        is Array<*> -> {
            value.javaClass.name + "/" + value.size + digestOf(value.asSequence().map { describeExtra(it) })
        }

        is Collection<*> -> {
            value.javaClass.name + "/" + value.size + digestOf(value.asSequence().map { describeExtra(it) })
        }

        is Map<*, *> -> {
            value.javaClass.name + "/" + value.size +
                digestOf(
                    value.entries
                        .sortedBy { it.key.toString() }
                        .asSequence()
                        .map { "${describeExtra(it.key)}=${describeExtra(it.value)}" },
                )
        }

        is Bundle -> {
            value.javaClass.name + "/" + value.size() +
                digestOf(
                    value
                        .keySet()
                        .sorted()
                        .asSequence()
                        .map { "$it=${describeExtra(bundleValue(value, it))}" },
                )
        }

        //  其余（Parcelable 等）：没有任何跨进程稳定的值表示，只留类型名 —— 至少不会把
        //  对象身份混进指纹。
        else -> {
            value.javaClass.name
        }
    }
}

/** [describeExtra] 里复合类型的内容摘要 —— 元素已经是稳定表示时把它们拼起来取哈希。 */
private fun digestOf(items: Sequence<String>): String = "#" + items.joinToString(",").hashCode()

/**
 * 取一个 extra 的原值（`Bundle.get` 在 API 33 被标成废弃，理由只是「请按类型取」）。
 *
 *  这里要的正是「不管什么类型都给我原值」：按类型取的那一套遇到没登记的类型直接抛，
 *  而指纹要的是一个**不会因为类型没登记就失效**的表示。
 */
@Suppress("DEPRECATION")
private fun bundleValue(
    bundle: Bundle,
    key: String,
): Any? = bundle.get(key)
