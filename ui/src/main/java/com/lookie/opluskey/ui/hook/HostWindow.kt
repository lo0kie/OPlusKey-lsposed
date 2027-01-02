package com.lookie.opluskey.ui.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.view.ViewGroup
import com.lookie.opluskey.core.ModuleInfo
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.HostApp
import com.lookie.opluskey.core.reflect.Reflect
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.style.systemNightOrNull

// 宿主窗口的读取与包装：从宿主 Activity 取换页用的容器、深浅与页面 Context。
//
// 用到的两个 `R.id.*` 数值属于宿主 APK 的资源表（跨包资源 id 不成立），只能写死 + 按名字反查兜底；
// 同一 ROM 内稳定，ROM 升级重建资源表时可能变。

/**
 * `R.id.container` 的具体数值 —— 同一 ROM 内稳定（就是 APK 资源表索引），
 * ROM 升级重建资源表时可能变，所以 [findContainer] 留了按名字兜底的路径。
 */
internal const val ID_CONTAINER = 0x7f0900e9

/**
 * `R.id.appbar_layout` 的数值（顶部栏，含 `COUIToolbar`）。
 *
 * `container` 占满整屏、顶部栏叠在它上面，所以模块页面需要按它的高度避让。
 */
internal const val ID_APPBAR = 0x7f09008d

/** 兜底：按资源名反查 id（`getIdentifier`），数值对不上时用。 */
internal const val NAME_CONTAINER = "container"

/** [ID_APPBAR] 的资源名（与 [NAME_CONTAINER] 同一套兜底）。 */
internal const val NAME_APPBAR = "appbar_layout"

/**
 * 拿宿主的顶栏（`R.id.appbar_layout`）：先按写死的数值、对不上再按名字反查。
 *
 * 注意：必须带名字兜底：`container` 那一路早就有（[NAME_CONTAINER]），
 * 顶栏这一路不能只有写死的数值 —— ROM 重建资源表之后 `findViewById` 会查不到 ⇒
 * 宿主顶栏藏不掉、压在模块页面上，而日志里只有一句「没找到」。与 `findContainer` 同一套口径。
 *
 * @return 顶栏 View；两条路都查不到时返回 null（调用方只影响「顶栏露着」，不崩）
 */
internal fun findAppbar(activity: android.app.Activity): android.view.View? =
    try {
        activity.findViewById<android.view.View>(ID_APPBAR) ?: run {
            val id = activity.resources.getIdentifier(NAME_APPBAR, "id", HOST_PACKAGE)
            if (id == 0) {
                XLog.w("按名字也查不到 id/$NAME_APPBAR（宿主资源表里没有）")
                return null
            }
            XLog.w(
                "写死的 appbar id 对不上，改用名字反查得到 0x${Integer.toHexString(id)}" +
                    "（ROM 可能升级过资源表，建议更新 ID_APPBAR）",
            )
            activity.findViewById<android.view.View>(id)
        }
    } catch (e: Throwable) {
        XLog.w("查宿主顶栏失败：${e.javaClass.simpleName}: ${e.message}")
        null
    }

/**
 * 宿主主题的浅色变体 `AppNoTitleTheme`（宿主 App 自己的主题，parent 链
 * `AppTheme → AppBaseTheme → Theme.Demo → Theme.COUI.Blue`，浅色为默认，`AppBaseTheme` 的 `(night)` 变体交给系统强制深色）。
 *
 * 不能用 `Theme.COUI.Main.Light`：它 `windowActionBar=true`，宿主 `BaseActionActivity#f0()` 会
 * `setSupportActionBar(...)` ⇒ AppCompat 抛「Activity already has an action bar」；
 * `AppNoTitleTheme` 显式写了 `windowActionBar=false` + `windowNoTitle=true`，与宿主该 Activity 的窗口标志一致。
 */
internal const val THEME_LIGHT = "AppNoTitleTheme"

/**
 * 宿主包名 —— 跨包资源查找（`getIdentifier` 的第三个参数）要它。
 *
 *  取值只有一处（`HostApp.PACKAGE` 背后那个常量），这里不再写一份字面量：
 *  原来两处各写一遍，改包名时漏一处只会表现为「资源 id 反查落空」。
 */
internal val HOST_PACKAGE: String get() = HostApp.PACKAGE

/**
 * 当前是不是深色（night）模式。
 *
 *  判据走 [systemNightOrNull]（与页面那一侧同一处）—— 这里只是兜底不同：
 *  读不出系统全局配置时退回这个 `Context` 自己的 `configuration`。
 */
internal fun isNight(context: android.content.Context): Boolean =
    systemNightOrNull()
        ?: (
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        )

/** 这个颜色是不是「浅色」（用于决定状态栏图标要深色还是浅色）。 */
internal fun isLightColor(color: Int): Boolean {
    val r = (color shr 16) and 0xFF
    val g = (color shr 8) and 0xFF
    val b = color and 0xFF
    // ITU-R BT.601 亮度，阈值取 0.5
    return (0.299 * r + 0.587 * g + 0.114 * b) > 127.5
}

/**
 * 页面用哪个 Context 建 —— 宿主 Activity 配置是 night、系统是浅色时，套一层
 * `ContextThemeWrapper` 强制浅色构建。
 *
 * DayNight 颜色资源（`couiColorLabelPrimary` / `couiColorCardBackground` 等）按配置走：直接建 View 会得到
 * 「白底 + 白字 + 深色卡片」的混合体。宿主的 Activity 上 `applyOverrideConfiguration` 已太晚（真机报过
 * `getResources() or getAssets() has already been called`），而新建的 wrapper 资源还没被访问过，可以改配置。
 */
internal fun pageContext(activity: android.app.Activity): android.content.Context {
    val host = hostPageContext(activity)
    return withModuleResources(host)
}

/**
 * 页面原本该用的 Context —— 只是深浅不合适时套一层强制浅色（见下面那段注释）。
 */
private fun hostPageContext(activity: Activity): Context {
    // 宿主 Activity 自己的配置：必须直接读它的 resources，不能走 [isNight] ——
    // 那个首选系统全局配置，两个调用恒等，「宿主 night、系统浅色」的分支永远进不去。
    val hostNight =
        try {
            (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        } catch (e: Throwable) {
            XLog.d("读宿主 Activity 配置失败：${e.message}")
            return activity
        }
    if (!hostNight || isNight(activity)) return activity

    return try {
        val id = activity.resources.getIdentifier(THEME_LIGHT, "style", HOST_PACKAGE)
        // `id == 0`（宿主没这个主题）时按默认主题构建：`ContextThemeWrapper(activity, 0)`
        // 就是「不换主题」。
        val wrapper = android.view.ContextThemeWrapper(activity, id)
        val cfg = Configuration(activity.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            Configuration.UI_MODE_NIGHT_NO
        wrapper.applyOverrideConfiguration(cfg)
        XLog.w("宿主 Activity 的配置是 night、系统是浅色 ⇒ 页面改用「强制浅色」的 Context 构建")
        wrapper
    } catch (e: Throwable) {
        XLog.w("强制浅色 Context 失败（页面会按夜间颜色渲染）", e)
        activity
    }
}

/**
 * 给页面 Context 垫一层**模块资源兜底** —— 页面跑在宿主进程里，Compose 自己也会按
 * `androidx.compose.ui.R.string.*` 取串（输入框的光标手柄弹窗取 `default_popup_window_title`），
 * 那些 ID 编进的是模块的 R 表，宿主的 Resources 里没有 ⇒ 一露光标手柄就
 * `Resources$NotFoundException` 崩宿主进程。
 *
 *  只接管 `getText` / `getString`（Compose 的 `getString` 会转到 `getText`）：
 *  先把 ID 交给模块自己的 Resources，取不到（宿主自己的资源 ID）再落回宿主。
 *  其余资源查询（`getIdentifier` / 主题属性 / 尺寸）仍走宿主原样。
 *  宿主配置变化时重建这一层包装，避免配置快照过期。
 */
private fun withModuleResources(context: Context): Context {
    if (context.packageName == ModuleInfo.PACKAGE) return context
    val module =
        try {
            context.packageManager.getResourcesForApplication(ModuleInfo.PACKAGE)
        } catch (e: Throwable) {
            XLog.w("取模块资源失败（输入框光标弹窗可能崩宿主）: ${e.javaClass.simpleName}: ${e.message}")
            return context
        }
    return ModuleResourceContext(context, module)
}

private class ModuleResourceContext(
    base: Context,
    private val module: Resources,
) : ContextWrapper(base) {
    private var cachedConfig: Configuration? = null
    private var cached: Resources? = null

    override fun getResources(): Resources {
        val host = baseContext.resources
        val config = host.configuration
        val current = cached
        if (current != null && cachedConfig == config) return current
        cachedConfig = Configuration(config)
        return ModuleFallbackResources(host, module).also { cached = it }
    }
}

/**
 * 宿主 Resources 与模块 Resources 的并集 —— 字符串先问模块、再问宿主。
 *
 *  继承 `Resources` 而不是做委托：`PopupLayout` 拿 `context.resources.getString(id)`，
 *  `Resources.getString` 内部转到虚方法 `getText(int)`，覆写这一处就同时兜住 `getString`。
 *
 *  这个构造是平台里唯一能把「宿主 AssetManager + 当前配置」包成 Resources 的公开口 ——
 *  新版 SDK 标了 deprecated，但这里只是借它的壳覆写 `getText`，不是要改资源配置。
 */
@Suppress("DEPRECATION")
private class ModuleFallbackResources(
    base: Resources,
    private val module: Resources,
) : Resources(base.assets, base.displayMetrics, base.configuration) {
    override fun getText(id: Int): CharSequence =
        try {
            module.getText(id)
        } catch (_: Resources.NotFoundException) {
            super.getText(id)
        }

    override fun getText(
        id: Int,
        def: CharSequence?,
    ): CharSequence? =
        try {
            module.getText(id)
        } catch (_: Resources.NotFoundException) {
            super.getText(id, def)
        }
}

/**
 * 查 `container` 容器：先按写死的 id 数值查（同 ROM 内稳定、快），
 * 失配时用 `getIdentifier("container", "id", "com.oplus.gesture")` 反查兜底。
 */
internal fun findContainer(activity: android.app.Activity): ViewGroup? {
    (activity.findViewById<android.view.View>(ID_CONTAINER) as? ViewGroup)?.let { return it }

    val id = activity.resources.getIdentifier(NAME_CONTAINER, "id", HOST_PACKAGE)
    if (id == 0) {
        XLog.w("按名字也查不到 id/$NAME_CONTAINER（宿主资源表里没有）")
        return null
    }
    XLog.w(
        "写死的 container id 对不上，改用名字反查得到 0x${Integer.toHexString(id)}" +
            "（ROM 可能升级过资源表，建议更新 ID_CONTAINER）",
    )
    return activity.findViewById<android.view.View>(id) as? ViewGroup
}

/** 平台类的 `Activity#onBackPressed()`；平台上没有它时返回 null。 */
internal fun platformOnBackPressed(): java.lang.reflect.Method? =
    Reflect.method(android.app.Activity::class.java, "onBackPressed") ?: run {
        //  判据级：返回键行为与原生不一致时，先看这一行（平台没这个方法 ⇒ 走了别的分支）
        XLog.w("平台上没有 Activity#onBackPressed")
        null
    }

/**
 * 宿主自己声明的 `onBackPressed()`；它没 override 时返回 null。
 *
 * 注意：**沿父类链找** —— 只查 `activity.javaClass.getDeclaredMethod` 一层的话，
 * 宿主把设置页实现挪到基类（`BaseSettingActivity` 之类）之后就找不到 ⇒ (3)' 那条拦截静默失效，
 * 只剩平台类那条 (3) 兜着，而两条路的「消费」语义并不等价。
 *
 * 失败行用 `w`：这是「返回拦截到底装上没装上」的判据之一（`d` 在 release 被编译期消除）。
 */
internal fun hostOnBackPressed(activity: android.app.Activity): java.lang.reflect.Method? {
    var cur: Class<*>? = activity.javaClass
    while (cur != null && cur != android.app.Activity::class.java) {
        val hit = runCatching { cur.getDeclaredMethod("onBackPressed") }.getOrNull()
        if (hit != null) {
            runCatching { hit.isAccessible = true }
            if (cur != activity.javaClass) {
                XLog.w("宿主 onBackPressed 声明在父类 ${cur.name}（${activity.javaClass.name} 自己没有）")
            }
            return hit
        }
        cur = cur.superclass
    }
    XLog.w("宿主没自己声明 onBackPressed（已沿父类链找到 Activity）：${activity.javaClass.name}")
    return null
}

/**
 * 当前被换页的宿主 Activity 与模块页面 —— 换页编排 / 窗口与状态栏 / 返回拦截 / 导入导出
 * 四个簇**唯一共享**的两个引用，所以单拎出来。
 *
 * 为什么是可变字段而不是构造参数：它们的生命周期跨「安装（这时还没有 Activity）→ onCreate
 * → replaceContent → onDestroy」；而返回拦截与 SAF 的结果回调都是**异步**来的 ——
 * 回调那一刻才知道「现在挂的是哪一份」，只能每次现取。
 *
 * 两张都不能省：返回拦截必须**按实例**判断（我们 hook 的挂在平台类 `Activity` 上，
 * 不认实例会把宿主进程里别的 Activity 一起拦掉）。
 */
internal object HostSession {
    @Volatile
    var activity: Activity? = null

    /** 模块页面（`SettingsPage`）；页面关掉时与 [activity] 一起松掉，别钉着已销毁的 Activity。 */
    @Volatile
    var page: SettingsPage? = null
}
