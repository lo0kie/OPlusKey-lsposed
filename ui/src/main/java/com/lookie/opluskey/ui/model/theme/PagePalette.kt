package com.lookie.opluskey.ui.model.theme

import android.content.Context
import android.os.Build
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.GlobalConfig
import com.lookie.opluskey.core.model.HostApp
import io.github.suqi8.coui.kmp.theme.COUIThemeColor
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.Colors
import io.github.suqi8.coui.kmp.theme.ThemeColorSpec
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle
import io.github.suqi8.coui.kmp.theme.platformDynamicColors
import io.github.suqi8.coui.kmp.theme.withThemeColor

// 「系统配色」—— 页面强调色的几套预设，以及由强调色推出整套色板的那一个函数。
//
//  清单**只在界面层**：`:core` 只存一个 id 字符串（`GlobalConfig.palette`），不认识有哪几套
//  （共用层没有 `:app` 的 classpath，也不该为配色多一份枚举）。

/**
 * 一套配色 —— 界面上一个色点，配置里一个 [id]。
 *
 *  [seed] 给出这一套的**强调色**（主色），其余颜色按它推（见 [colorsOf]）。
 *  顺序即色点顺序：第一档是默认档（认不出的 id 也落回它）。
 */
internal enum class PagePalette(
    val id: String,
    /** 常量种子色；`null` = 这一档的种子要现取（见 [seed]）。 */
    private val fixedSeed: Color?,
) {
    /**
     * **系统默认** —— 跟随系统取色。在 [colorsOf] 里，Monet 档走 [platformDynamicColors] 拿系统
     *  那整套（含调色风格与 colorSpec）；非 Monet 档的强调色用 [seed]（取 [systemAccent]）换到
     *  COUI 底子上。用户换了壁纸 / 换了系统配色，这一档跟着变。
     *
     *  这是第一档（菜单里排最上）：没选过、或者配置里是认不出的 id 都落回它。
     *  界面上那一档的名字是**「系统默认」**（`more.palette_default`）—— 它说的就是「跟系统走」，
     *  不叫「默认」是怕被读成「模块自带的那个蓝」（那个蓝另有一档 [BLUE]）。
     */
    DEFAULT(GlobalConfig.DEFAULT_PALETTE, null),

    /** COUI 自己那套蓝 —— 直接使用官方的 [COUIThemeColors.Blue] 色族。 */
    BLUE("blue", PALETTE_DEFAULT_SEED),
    GREEN("green", Color(0xFF2E8B5E)),
    ORANGE("orange", Color(0xFFC97833)),
    PURPLE("purple", Color(0xFF7E60B4)),
    PINK("pink", Color(0xFFC05E86)),
    ;

    /**
     * 这一套的强调色。
     *
     * @param context 只有 [DEFAULT] 用它（其余档是常量，取不取都一样）
     */
    fun seed(context: Context): Color = fixedSeed ?: systemAccent(context)

    companion object {
        /**
         * 按 id 找色板；认不出一律落回默认档。
         *
         *  **不抛异常、不报错**：id 存在配置文件里，人手改过、或者从更新版本导回来都可能带进
         *  不认识的档 —— 那时最合理的结果是「页面还是原来那个样子」，而不是整页读不出配色。
         */
        fun ofId(id: String?): PagePalette = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * 开了 / 不开 Monet 配色时，某一档强调色在某个深浅下对应的整套色板（`COUITheme(colors = …)` 的入参）。
 *
 * ## 两条路，一条换整套、一条只换强调色
 *
 *  · **开了「使用 Monet 配色」**（`GlobalConfig.monetColors`）：底子与强调色**整套**交给库的权威
 *    实现（[platformDynamicColors] / [ThemeController]）—— 那是按 MD3 的 HCT tone 映射生成的，
 *    容器色 / 前景色都是配好对的一组，**不再手搓**。默认档 = 系统那套原样（含系统选的调色风格与
 *    colorSpec）；选了预设色 = 按那个种子重推整套，调色风格**固定 Fidelity**（系统的 TONAL_SPOT
 *    会把种子色压成灰蓝，与默认档分不出来），colorSpec 按 SDK 取（见 [monetColorSpec]）。
 *  · **关着**：底子是 COUI 的默认浅 / 深色板，再通过官方 `withThemeColor` 应用强调色族
 *    （[withAccent]）—— 底色、卡片、文字、分隔线不跟着染，主题相关槽位一起切换。
 *
 *  深浅（跟随系统 / 浅色 / 深色）走 [night]，与这条分支**正交**：两件事各由一个参数说。
 */
@Composable
internal fun colorsOf(
    night: Boolean,
    palette: PagePalette,
    monet: Boolean,
    context: Context,
): Colors {
    //  开了 Monet 就整套走系统 / 种子取色；关着是 COUI 底子 + 只换强调色族。
    val base =
        when {
            !monet -> {
                (if (night) DARK_SCHEME else LIGHT_SCHEME).withAccent(palette, palette.seed(context))
            }

            palette == PagePalette.DEFAULT -> {
                //  默认档：系统那套原样（含系统选的调色风格与 colorSpec），一个字节都不改
                platformDynamicColors(dark = night)
            }

            else -> {
                //  预设色：按种子整套重推。**调色风格固定 Fidelity，不跟系统的 TONAL_SPOT** ——
                //  那一档把种子色的彩度压到 ~50 上下，`#0080FF` 出来是 tone 40 的灰蓝，与
                //  「默认」那一档（framework 基线的 `system_accent1_*`，同样是灰蓝那一族）几乎
                //  分不出来：真机口径就是「选了蓝色，实际用的是深蓝种子」。
                //  Fidelity 保留种子彩度，预设色才真的像它自己。`colorSpec`（系统那一档对比度 /
                //  鲜艳度）照旧按 SDK 取，它与色相无关。
                ThemeController(
                    colorSchemeMode = if (night) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                    keyColor = palette.seed(context),
                    colorSpec = monetColorSpec(),
                    paletteStyle = ThemePaletteStyle.Fidelity,
                ).currentColors()
            }
        }
    //  默认文字色沿用 COUI 色板；朝页面底色压一档，柔化黑白两端过硬的对比。
    val softened =
        base.copy(
            labelPrimary =
                androidx.compose.ui.graphics
                    .lerp(base.labelPrimary, base.surface, 0.10f),
        )
    logSchemeOnce(monet, palette, night, softened)
    return softened
}

/** 上一次打出去的那一行（见 [logSchemeOnce]）—— `null` = 还没打过。 */
private var lastSchemeLog: String? = null

/**
 * 「这一页现在按哪一档画」—— 一个组合值变一次才打一行 W。
 *
 *  排查「选了 X 却看着像 Y」时的第一条判据：主题 / 强调色 / 深浅有没有真的传到这一层、
 *  最终主色算出来是多少。每次重组都打会把这个信息埋掉，所以只在**组合变了**的时候打。
 */
private fun logSchemeOnce(
    monet: Boolean,
    palette: PagePalette,
    night: Boolean,
    colors: Colors,
) {
    val line =
        "页面配色：Monet=$monet 强调色=${palette.id} 深色=$night" +
            " 主色=#${"%06X".format(colors.primary.toArgb() and 0xFFFFFF)}"
    if (line == lastSchemeLog) return
    lastSchemeLog = line
    XLog.w(line)
}

/** [PagePalette.BLUE] 的种子 —— 也是「系统取色」三级都取不到时的兜底。 */
private val PALETTE_DEFAULT_SEED = Color(0xFF3B7DC4)

/**
 * 「Monet + 预设色」那一档按种子重推整套时用的 [ThemeColorSpec] —— 系统「对比度 / 鲜艳度」那一档。
 *
 *  **只按 SDK 分档**：36 起 Spec2025、否则 Spec2021（与库内部 `platformDynamicColors` 同一张表）。
 *  这一段原先还去 settings 的 `theme_customization_overlay_packages` 里读 `theme_style` 当调色风格，
 *  结果是把种子色交到系统那一档 TONAL_SPOT 手上 —— 彩度被压掉，`#0080FF` 出来是灰蓝，
 *  与「默认」档几乎一样（见 `colorsOf` 里那段）。调色风格现在固定 [ThemePaletteStyle.Fidelity]，
 *  所以那段读 JSON 的映射表一并删掉了；对比度本来也不是从那里读的，仍按版本取。
 */
private fun monetColorSpec(): ThemeColorSpec = if (Build.VERSION.SDK_INT >= 36) ThemeColorSpec.Spec2025 else ThemeColorSpec.Spec2021

/**
 * 系统强调色 —— 「默认」那一档在**配色菜单色块**上要显示的色。
 *
 *  注意：**不再参与 [colorsOf] 的主取色**（那一处 Monet 档已交给 [platformDynamicColors] /
 *   [ThemeController] 的权威实现）。这里只回答「菜单里『系统默认』那一档的色点画什么」，
 *  所以取 `system_accent1_500`（≈ 系统强调色，比主色 tone 40 更贴近「壁纸那个色」的直觉）。
 *
 *  按顺序取第一个能拿到的：框架动态色 → 宿主主题主色 → 常量蓝。
 */
private fun systemAccent(context: Context): Color {
    frameworkAccent(context)?.let { return it }
    hostThemeAccent(context)?.let { return it }
    logAccentOnce("三级都取不到，退到常量蓝", PALETTE_DEFAULT_SEED)
    return PALETTE_DEFAULT_SEED
}

/** 第 1 级：框架的动态色资源；Android 12 以下没有这组资源。 */
private fun frameworkAccent(context: Context): Color? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val color =
        runCatching { Color(context.getColor(android.R.color.system_accent1_500)) }
            .getOrElse {
                XLog.d("框架动态色取不到：${it.javaClass.simpleName}: ${it.message}")
                return null
            }
    logAccentOnce("框架动态色 system_accent1_500", color)
    return color
}

/**
 * 第 2 级：宿主主题里的主色。
 *
 *  属性**按名字查**（不是写死 id）：宿主资源表随 ROM 重建，id 会漂，名字不会。
 *  两个候选都试：COUI 的 `couiColorPrimary` 是宿主页面自己在用的那一档；
 *  `colorAccent` 是 appcompat 那套的通用位（COUI 主题没定义时还有它）。
 */
private fun hostThemeAccent(context: Context): Color? {
    val theme = context.theme ?: return null
    //  写成 `firstNotNullOfOrNull` 而不是带 `continue` 的循环。
    val hit =
        HOST_ACCENT_ATTRS.firstNotNullOfOrNull { name ->
            hostAttrColor(context, theme, name)?.let { name to it }
        }
    hit?.let { (name, color) -> logAccentOnce("宿主主题 $name", color) }
    return hit?.second
}

/**
 * 读宿主主题上某一个属性，**只认字面颜色**（指向 drawable / dimen 的属性在这一档里没有意义）。
 *
 *  属性 id **按名字反查**：宿主资源表随 ROM 重建，数值会漂，名字不会。
 */
private fun hostAttrColor(
    context: Context,
    theme: android.content.res.Resources.Theme,
    name: String,
): Color? {
    val id =
        runCatching { context.resources.getIdentifier(name, "attr", HostApp.PACKAGE) }
            .getOrDefault(0)
    if (id == 0) return null
    val value = TypedValue()
    if (!runCatching { theme.resolveAttribute(id, value, true) }.getOrDefault(false)) return null
    if (value.type !in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) return null
    return Color(value.data)
}

/** 宿主主题里可能放着「主色」的那几个属性 —— 顺序即优先级。 */
private val HOST_ACCENT_ATTRS = listOf("couiColorPrimary", "colorAccent")

/** 一个进程只打一次：这条是「系统强调色取自哪里」的判据，每次重组都打会刷屏。 */
private var accentLogged = false

private fun logAccentOnce(
    source: String,
    color: Color,
) {
    if (accentLogged) return
    accentLogged = true
    XLog.w("系统强调色取自$source：#${"%06X".format(color.toArgb() and 0xFFFFFF)}")
}

/**
 * 把**强调色那一族**盖到 COUI 底子上（只服务**非 Monet** 主题档 —— Monet 档整套走库的权威实现，
 * 不经过这里）。
 *
 *  底子是 COUI 的默认浅 / 深色板，换色只走官方 [withThemeColor]：
 *  `primary` 与跟随主色的容器、次级色、焦点、禁用、前景等槽位一起切换，不再逐个字段手抄。
 *  [PagePalette.BLUE] 直接用官方 [COUIThemeColors.Blue]；其余种子经
 *  [COUIThemeColor.fromColor] 生成同一套语义，深色主色按原关系提亮一档。
 */
private fun Colors.withAccent(
    palette: PagePalette,
    seed: Color,
): Colors {
    val family =
        if (palette == PagePalette.BLUE) {
            COUIThemeColors.Blue
        } else {
            val darkSeed = if (isDark) seed.paletteLift(PALETTE_DARK_LIFT) else seed
            COUIThemeColor.fromColor(seed, darkSeed)
        }
    return withThemeColor(family)
}

/** 深色档主色相对种子色提亮的比例，沿用原 COUI 暗色主色的明度关系。 */
private const val PALETTE_DARK_LIFT = 0.14f

/** 朝白色提亮 [f]（0 = 原色，1 = 纯白）。 */
private fun Color.paletteLift(f: Float): Color =
    androidx.compose.ui.graphics
        .lerp(this, Color.White, f)
