package com.lookie.opluskey.core.i18n

import android.content.Context
import android.content.res.Configuration
import com.lookie.opluskey.core.ModuleInfo
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.reflect.ActivityThreadCompat
import java.util.Locale

/** 支持的界面语言档位。 */
enum class AppLanguage(
    val code: String,
) {
    AUTO("auto"),
    ZH_CN("zh_CN"),
    EN("en"),
    ;

    companion object {
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
    }
}

/**
 * 把配置里那一档语言落到 [I18n] —— **全项目唯一写法**。
 *
 * ## 为什么要有一个函数
 *
 *  这行赋值原先在三个地方各写一遍：设置页写盘的出口（`ui/ConfigWrite.write`）、
 *  界面读盘之后（`ui/PageLoad`）、宿主每次执行前（`host/GestureExec.syncLanguage`）。
 *  三处都必须有 —— 它们分属不同进程 / 不同时机，谁也代替不了谁。
 *
 *  但**写法**不该有三份：以后加一条写盘路径（切换配置、导入覆盖、清空配置…）时，
 *  忘了这一行不会有任何报错。表现是「配置本身是对的，界面还是旧语言」——
 *  用户看到的是文案不跟着切，而盘上那份明明写着 English。
 *  收成一个函数之后，至少「该调哪一个」没有第二种可能。
 *
 * @param code 配置里的语言码（`Config.global.language`）；认不出按 [AppLanguage.AUTO]
 */
fun applyLanguage(code: String?) {
    I18n.currentLanguage = AppLanguage.fromCode(code)
}

/**
 * 基于 Android 原生字符串资源的国际化管理器。
 *
 * 文案真源是 `bridge-api/src/main/res/values/strings.xml` 与 `values-en/strings.xml`，
 * 运行时按 [effectiveLanguage] 对应的 [Locale] 从模块 `Resources` 读成 `Map<String, String>`，
 * 键就是 `<string name>`（见 `Strings` 常量）。
 *
 * **资源从哪来**归 [DictionaryLoader]（借 [ActivityThreadCompat] 拿 Context，再
 * `createPackageContext` 读模块原生资源，理由写在那边）；本类只管**状态与查询**：当前语言、
 * 字典表、界面层的订阅口。
 *
 * 读不到字典时退回键名，不静默退成某一种语言（覆盖由 CI 逐键核对）。
 */
object I18n {
    @Volatile
    var currentLanguage: AppLanguage = AppLanguage.AUTO
        set(value) {
            field = value
            reload()
        }

    /** 实际生效语言（AUTO 时由系统语言决出）。 */
    val effectiveLanguage: AppLanguage
        get() =
            when (currentLanguage) {
                AppLanguage.AUTO -> {
                    //  繁体（zh-Hant / zh-TW / zh-HK / zh-MO）本该单独一档，但原生字符串资源
                    //  只有 `values`（简体）与 `values-en` —— **没有繁体，暂按简体**。
                    //  真加了 `values-zh-rTW` 时再在这里按 `Locale.getDefault().script` / `country` 分档。
                    val loc = Locale.getDefault()
                    if (loc.language.equals("zh", ignoreCase = true)) AppLanguage.ZH_CN else AppLanguage.EN
                }

                else -> {
                    currentLanguage
                }
            }

    /**
     * 当前这一档语言的字典（key -> localized text）—— **普通 Map，不是 Compose 状态**。
     *
     *  为什么不能是 Compose 状态：本类被**注入侧**与宿主进程双头使用，而 CI 有一条
     *  「注入侧不得引用界面层依赖」的 grep 把 `core/` 一并圈在范围内（见
     *  `.github/workflows/ci.yml`）—— 这一层出现 `androidx.*` 就等于把发版断在 CI 上。
     *  界面要的「切档当场重画」走 [reader] 那道口（见 [installUiBridge]）。
     */
    @Volatile
    private var strings: Map<String, String> = emptyMap()

    /**
     * 界面层装的字典读取器 —— 装了之后 [get] / [format] 一律经它取表（见 [installUiBridge]）。
     *
     *  没装时直接读 [strings]：宿主进程里的执行侧、日志那几处调用点不在组合期，不需要订阅。
     */
    @Volatile
    private var reader: (() -> Map<String, String>)? = null

    /** 换过字典之后的回调（界面层用它刷新自己那份状态），没装时为 null。 */
    @Volatile
    private var changed: (() -> Unit)? = null

    /** [strings] 里现在装的是哪一个语言档 —— 与要读的一致就不必重读（见 [reload]）。 */
    @Volatile
    private var loadedLocale: String? = null

    /**
     * 读字典失败过几次（成功时归零）—— 只用来给 [dict] 那道重试闸封顶。
     *
     *  **必须在 [init] 之前声明**：Kotlin 按声明顺序跑属性初始化与 `init` 块，而 [init] 会调
     *  [reload] → [loadDictionary]，那里就要读写这个字段。写在 `init` 之后的话，类初始化那一刻它还是
     *  `null` —— 首次读字典报
     *  `NullPointerException ... AtomicInteger.set(int)`，被 [loadDictionary] 当成「读取失败」，
     *  于是**每个进程的第一次取文案都白跑一趟**（结果不错，靠的是 [dict] 的重试，所以界面层
     *  一直没暴露）。这个字段本身与 `AtomicInteger` 的构造都没有副作用，提前声明是安全的。
     */
    private val loadAttempts =
        java.util.concurrent.atomic
            .AtomicInteger()

    /** 一个进程里最多试这么多次；见 [dict]。 */
    private const val MAX_LOAD_ATTEMPTS = 3

    /**
     * [loadAttempts] 记的是**哪一个语言档**的失败次数。
     *
     *  换目标语言（用户切语言）时计数清零：那是一次性的用户动作，不该被上一档耗掉的
     *  配额永久挡住（读不到也只是这一次失败）。同一档上仍然封顶。
     */
    @Volatile
    private var attemptsLocale: String? = null

    init {
        reload()
    }

    /**
     * 界面层装配字典订阅 —— 建页时装一次（见 `ui/state/host/I18nBridge.kt`）。
     *
     *  @param read 组合期取字典的出口：界面层在里面读自己那份 Compose 状态，于是「取一次文案」
     *    本身变成一次状态读取 —— 换字典时组合会重组，调用点一个字不用改。
     *  @param onChanged 换过字典之后的通知：界面层据此把新表灌进那份状态。装配时立刻调一次，
     *    免得装配之前已经 [reload] 过的那一份表留在界面层外面。
     */
    fun installUiBridge(
        read: () -> Map<String, String>,
        onChanged: () -> Unit,
    ) {
        reader = read
        changed = onChanged
        runCatching { onChanged() }
    }

    /** 当前字典（只读现值）—— 给界面层那份状态灌值用，见 [installUiBridge]。 */
    fun snapshot(): Map<String, String> = strings

    /**
     * 取表：装了界面层的读取器就走它（组合期读它 = 订阅），否则读本地这一份。
     *
     *  空表时**有限重试**：`I18n` 的 `<clinit>` 可能在 Application 挂上之前就跑了（宿主进程里
     *  首次取文案的时机由手势决定，一般在挂上之后，但不能假设），那时第二条路拿不到 Context。
     *  上限 [MAX_LOAD_ATTEMPTS] 次 —— 字典真的读不到时，不能让每一次取文案都去开一次 zip。
     */
    private fun dict(): Map<String, String> {
        reader?.let { return it() }
        if (strings.isEmpty() && loadAttempts.get() < MAX_LOAD_ATTEMPTS) reload()
        return strings
    }

    /**
     * 重载语言字典。
     *
     *  同一份文件不重读：语言是**跟着配置**走的（每次配置落盘都会重设一遍，见
     *  `ui/state/ConfigWrite.write`），不设这道闸，拨任何一个开关都要把 JSON 再解一遍。
     *
     *  **失败也受 [MAX_LOAD_ATTEMPTS] 封顶**：字典读不到时不封顶就是每次按键都重开一遍
     *  `createPackageContext`、再打一条 W。[loadDictionary] 成功时把计数清零。
     */
    fun reload() {
        val targetLang = effectiveLanguage
        val locale =
            when (targetLang) {
                AppLanguage.ZH_CN -> Locale.SIMPLIFIED_CHINESE
                AppLanguage.EN -> Locale.US
                AppLanguage.AUTO -> Locale.getDefault()
            }
        val tag = locale.toString()
        if (tag == loadedLocale) return
        if (tag != attemptsLocale) {
            attemptsLocale = tag
            loadAttempts.set(0)
        }
        if (loadAttempts.get() >= MAX_LOAD_ATTEMPTS) return
        // 读失败（`null`）**不更新 [loadedLocale]**：更新了的话同语言下再调 [reload] 会被上面那行
        //  直接短路，字典就一直是空/旧的那份。重试次数由 [loadAttempts] 封顶（见上面的说明）。
        val map = loadDictionary(locale) ?: return
        loadedLocale = tag
        strings = map
        // 通知界面层换表 —— 它那边只是写一次状态，抛异常也只是这次不重画，不该把 reload 打断
        runCatching { changed?.invoke() }
            .onFailure { XLog.w("通知界面层换字典失败（已忽略）：${it.javaClass.simpleName}") }
    }

    /**
     * 从模块原生字符串资源读指定语言的整张字典；读不到返回 `null`。
     *
     *  返回 `null` 而不是空表：[reload] 要据此决定「这次算不算读到了」。
     */
    private fun loadDictionary(locale: Locale): Map<String, String>? {
        val map = DictionaryLoader.read(locale)
        if (map == null) {
            loadAttempts.incrementAndGet()
            XLog.w("读取原生字符串资源字典失败: $locale")
            return null
        }
        loadAttempts.set(0)
        return map
    }

    /**
     * 获取指定 key 的国际化文本 —— **只有这一个参数**，兜底由字典自己负责。
     *
     *  为什么没有「兜底文案」这个参数：`Strings` 常量与两份字典的键集合由 `check-i18n-keys.py`
     *  逐键对齐（`verify-apk.py` 还核一遍占位符），发布包里不可能缺键；抄一份中文在调用点只会
     *  让同一句有两个来源，改字典还得回头改代码。**这里靠签名拦，不靠约定** —— 想写第三参根本
     *  编译不过，所以不会像早先那 867 处一样慢慢长回来。
     *
     *  确实需要一句「字典里没有时说什么」的，只有**动态键**（键名来自枚举 / 配置，编译器看不见
     *  它有没有进字典）：那是少数几处，写成 [getOr]，名字本身就把「这里是例外」说清楚了。
     *
     * @param key 字典中的键（例如 "setting.key_binding"）；查不到时返回 key 本身
     */
    operator fun get(key: String): String =
        //  **空串也算「没有」**：字典加载时把 JSON null / 非标量值写成了空串（见 [loadJson]），
        //  只判 null 的话回退链会取到空串而不是 key —— 界面上出现一个空格子。
        dict()[key]?.takeIf { it.isNotEmpty() } ?: key

    /**
     * **动态键**专用：查不到时用 [fallback]（不用 key 本身）。
     *
     *  只给「键在枚举 / 配置里、编译器看不见」的那几处（导出失败提示、命令失败、作者 / 打赏目标
     *  的名字这类）。静态键一律用 [get] —— 那里给兜底就是把字典正文抄第二遍。
     */
    fun getOr(
        key: String,
        fallback: String,
    ): String = dict()[key]?.takeIf { it.isNotEmpty() } ?: fallback

    /**
     * 带格式化参数的国际化文本获取（`%s` / `%d`）。
     *
     *  **带参数必须走这一个入口，不能写成 `get(key, 参数)`**：[get] 的第二个参数是「兜底文案」，
     *  而它比 vararg 那支更具体 —— `get(key, 参数)` 会被解析到 [get] 上，于是模板原样留在界面上
     *  （真机踩到：「打开应用:%s」「以小窗口打开:%s」、删除确认里那个 `%s`）。
     *  所以这里**不叫** `get`：名字分开，编译器才拦得住这种写法。
     *
     *  字典里没有这个键时用 key 本身当模板（与 [get] 的兜底同一条口径）。
     *
     *  格式化**显式给 `Locale.ROOT`**：不带 Locale 的 `String.format` 吃系统区域设置 ——
     *  阿拉伯语环境里 `%d` 会被写成阿拉伯-印度数字（`٣`），界面上是数字的地方全变样。
     *  我们自己的模板里 `%s` 占绝大多数（应用名、命令名），一律按原样插入才对。
     */
    fun format(
        key: String,
        vararg args: Any,
    ): String {
        //  空串与缺失同义：字典里写成 `""`（或 JSON null 被读成空）时，裸返回空串会让界面留一个
        //  空格子，而同一个 key 走 `get` 却会回退到兜底文案。
        val pattern = dict()[key]?.takeIf { it.isNotEmpty() } ?: key
        return try {
            if (args.isEmpty()) pattern else String.format(Locale.ROOT, pattern, *args)
        } catch (e: Throwable) {
            //  占位符与参数个数不匹配是**代码 bug**，静默返回原模板会让界面留一个裸 `%s`
            //  而日志里什么都没有 —— 留一行，别让这类问题只能靠肉眼发现。
            XLog.w("i18n：$key 的模板与 ${args.size} 个参数对不上（按原样返回）：${e.javaClass.simpleName}")
            pattern
        }
    }
}

/**
 * 原生字符串资源字典的读取 —— 「从哪拿到那份 `Map<String, String>`」这一件事全在这里
 * （[I18n] 只管状态与查询）。
 *
 *  借 [ActivityThreadCompat] 拿当前进程的 Application，再 `createPackageContext` 指向模块包
 *  （[ModuleInfo.PACKAGE]，见 `strings.xml` 所在的 `bridge-api` 资源合并进模块 APK 后按包可读），
 *  按传入的 [Locale] 用 `createConfigurationContext` 选原生限定符目录（`values` / `values-en`），
 *  最后按模块 APK 的 `R$string` 反射取 `name -> id` 逐个 `getString` 读成整张表。
 *
 *  LSPosed 只把模块 dex 注进宿主进程，模块 APK 不在宿主类加载器的资源路径上；
 *  `createPackageContext` 是 Android 原生提供的「按包名读另一个已安装 APK 的资源」入口，
 *  宿主主进程、模块自身进程与注入侧都走这一条。拿不到 Context 时返回 `null`，
 *  与「读不到字典」同一个结果（[I18n.reload] 按重试上限处理）。
 */
object DictionaryLoader {
    fun read(locale: Locale): Map<String, String>? =
        try {
            // 传自己的类加载器：`ActivityThread` 是 boot classpath 上的框架类，沿父链找得到
            val loader = DictionaryLoader::class.java.classLoader ?: return null
            val app = ActivityThreadCompat.currentApplication(loader) ?: return null
            val module =
                app.createPackageContext(ModuleInfo.PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
            val config =
                Configuration(app.resources.configuration).apply { setLocale(locale) }
            val resources = module.createConfigurationContext(config).resources
            //  `bridge-api` 的 `R$string` 由 AAPT 生成，字段名即 `<string name>`，字段值即模块 APK
            //  的资源 id（与 `createPackageContext` 的 Resources 严格对应），不需要项目内生成索引表。
            val rString = Class.forName("com.lookie.opluskey.bridge.R\$string", false, loader)
            rString.declaredFields
                .mapNotNull { field ->
                    if (field.type == Int::class.javaPrimitiveType) field.name to field.getInt(null) else null
                }.associate { (name, id) ->
                    name to runCatching { resources.getString(id) }.getOrNull().orEmpty()
                }.takeIf { it.isNotEmpty() && it.values.any(String::isNotBlank) }
        } catch (e: Throwable) {
            XLog.w("读取原生字符串资源失败（$locale）：${e.javaClass.simpleName}: ${e.message}")
            null
        }
}
