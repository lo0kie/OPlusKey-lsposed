plugins {
    // [AGP 9] Kotlin 编译已内置（`android.builtInKotlin`），不再单独挂 kotlin-android 插件
    id("com.android.application") version "9.1.0" apply false
    // Compose 编译器：Kotlin 2.x 起它是独立插件，版本必须跟 Kotlin 一致（内置 Kotlin 也要挂它）
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10" apply false
    // 序列化编译器插件：与 Kotlin 同版本
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.10" apply false
    // 格式化：Spotless 管仓库形态（缩进 / 换行 / 导入顺序），引擎用 ktlint
    id("com.diffplug.spotless") version "8.12.0" apply false
    // 静态检查：detekt 管「代码本身」的问题（复杂度 / 可疑写法 / 死代码），与 ktlint 不重叠
    id("dev.detekt") version "2.0.0-alpha.8" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
}

/**
 * 格式化用的 ktlint 版本。
 *
 *  刻意**写死**而不是跟插件默认那版：格式化的结果要能复现 —— 换一版 ktlint 就是换一套规则，
 *  升级它时那个 diff 必须是一次显式的提交，而不是某次顺手跑构建带出来的。
 */
val ktlintVersion = "1.8.0"

/** ktlint 规则 —— 写 Kotlin 就按 Kotlin 自己的规范来（`ktlint_official` 那一档）。 */
val ktlintRules =
    mapOf(
        // 语言自己的规范，不套 Android Studio 那套（4 空格缩进、一个符号一行 import 都是它的默认）
        "ktlint_code_style" to "ktlint_official",
        // Compose 的组件函数按惯例是大驼峰（`@Composable fun SettingsPage.HomeScreen()`），而
        //  `function-naming` 默认只认小驼峰 —— 这是 ktlint 官方给这条规则留的口子（按注解放行），
        //  不是「我们放宽了规则」。
        "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
        // 行长：ktlint 自己**没有**默认档，不写这条它整个规则都不跑
        "max_line_length" to "140",
        // 死 import：这条规则在 ktlint 1.8 的默认配置里**不生效**（实测：完全无引用的 import
        //  也原地不动），必须显式打开。它按 PSI 的引用表达式判，不是按文本出现 —— 所以
        //  `val size = 1` 这种同名局部变量不会把它糊弄过去（detekt 的 UnusedImport 会）。
        "ktlint_standard_no-unused-imports" to "enabled",
    )

/**
 * 构建脚本（`*.gradle.kts`）那一档的规则 = 上面那份 + **关掉 `standard:kdoc`**。
 *
 *  `.kts` 的语法树把**所有顶层语句**包在脚本自己的 block 里，于是任何顶层 KDoc 都会被
 *  `standard:kdoc` 判成「KDoc 不许出现在 block 内」—— 这不是写法问题，是 `.kts` 的结构
 *  与这条规则不合（`.kt` 源码里同样的写法完全合法）。只对这一档关掉它，源码那一档照旧。
 */
val ktlintRulesForScripts = ktlintRules + ("ktlint_standard_kdoc" to "disabled")

/**
 * lint 的项目策略（`:app` 与 `:core` **同一份**，不各写一遍）。
 *
 *  写成扩展函数而不是在两边各贴一段：这两处早先逐字相同，唯一的差别是 `:app` 那边多了几句注释。
 *  那种「内容一样、注释不一样」的重复最危险 —— 下次谁改一边，另一边不会红，只会静默地不同。
 */
fun com.android.build.api.dsl.Lint.applyProjectPolicy() {
    // 检查不通过就**构建失败**：这一档是给 CI 与本地「提交前」用的闸，
    //  红灯留着不修等于没有检查。存量以 `@Suppress` 抑制落在代码里（本仓不留 lint 基线），
    //  新代码不许再添抑制。
    abortOnError = true
    // 报全量（含非致命档），CI 的 HTML 报告才看得出全貌
    checkDependencies = true
    warningsAsErrors = false
    // 与本项目无关的检查：
    //  · `GradleDependency` / `NewerVersionAvailable` 是「有新版可升」，不是缺陷
    //  · `AndroidGradlePluginVersion` 同上（AGP 版本由 compileSdk 37 这条硬约束钉着）
    //  · `NotificationPermission` —— 通知**挂在宿主名下**，模块从不用自己的身份发通知
    //    （也没有自己的通知渠道），所以清单里本就不该声明 `POST_NOTIFICATIONS`。
    //    这条检查在**合并后的清单**上跑，源码里的 `@SuppressLint` 与清单里的 `tools:ignore`
    //    都覆盖不到它（执行层搬进 `:command` 之后才冒出来，之前那段代码在本模块源集里、
    //    注解挂得住）。判据与理由见 `NotifyAction.post` 与 `postAllowed` 的注释。
    disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "NotificationPermission")
}

/**
 * 四道闸的聚合入口 —— `./gradlew gate`。
 *
 * ## 为什么要有它
 *
 *  提交前要跑的是「格式 / 静态检查 / lint / 单测」这四样，**与打包无关**。而过去的口令是
 *  `./gradlew spotlessCheck detekt lintDebug assembleDebug assembleRelease` 一把梭：
 *  那会顺带把 R8（release 那一遍，见 `app/build.gradle.kts` 的 buildTypes）也跑掉，
 *  在某些机器上是这几道闸本身的好几倍时间。
 *
 *  分成两条口令之后：改代码时反复跑 `gate`（几十秒量级），真要出包时才 `assemble<X>`。
 *
 * ## 为什么是写死的任务路径
 *
 *  任务名与模块名都是稳定的（`spotlessCheck` / `detekt` / `lintDebug` 由插件提供）。写死路径的好处
 *  是**改名会当场报错**「Task 'xxx' not found」—— 这比 `findByName` 那种「找不到就静默跳过」好：
 *  后者会让一道闸在不知不觉中不再被跑，而它看起来仍然是绿的。
 */
tasks.register("gate") {
    group = "verification"
    description = "四道闸（格式 / 静态检查 / lint / 单测），不打包"
    dependsOn(
        // 根脚本自己那一份（`spotlessKotlinGradle*`）—— 见文件末尾那段 configure
        "spotlessCheck",
        ":app:spotlessCheck",
        ":app:detekt",
        ":app:lintDebug",
        ":core:spotlessCheck",
        ":core:detekt",
        ":core:lintDebug",
        ":command:spotlessCheck",
        ":command:detekt",
        ":command:lintDebug",
        ":contract:spotlessCheck",
        ":contract:detekt",
        ":contract:test",
        ":domain:spotlessCheck",
        ":domain:detekt",
        ":domain:test",
        ":config:spotlessCheck",
        ":config:detekt",
        ":config:lintDebug",
        ":config:testDebugUnitTest",
        ":wire:spotlessCheck",
        ":wire:detekt",
        ":wire:lintDebug",
        ":designsystem:spotlessCheck",
        ":designsystem:detekt",
        ":designsystem:lintDebug",
        ":ui:spotlessCheck",
        ":ui:detekt",
        ":ui:lintDebug",
        ":inject:spotlessCheck",
        ":inject:detekt",
        ":inject:lintDebug",
        ":host:spotlessCheck",
        ":host:detekt",
        ":host:lintDebug",
        ":bridge-api:spotlessCheck",
        ":bridge-api:detekt",
        ":bridge-api:lintDebug",
        // 单测集中在纯函数层；放进 `gate` 而不是另起口令，避免某一道闸长期没人跑。
        ":core:testDebugUnitTest",
    )
}

/**
 * 全仓库共用的全部构建期约束 —— 一处定义，所有模块都从这里拿。
 *
 *  ## 为什么收在这里
 *
 *  这些配置原先是 `app/` 与 `core/` 各写一份、逐字重复（ktlint 版本与规则、spotless 的
 *  `target`、detekt 的 config/baseline、lint 的三个开关）—— 而**重复的规则等于没有规则**：
 *  改一边另一边不会红，只会静默地跑在两套标准上。拆模块那一轮就踩过这个形态
 *  （detekt 阈值只在 `:app` 调过，`:core` 仍是默认值）。
 *
 *  ## 为什么用 `plugins.withId` 而不是直接 configure
 *
 *  `subprojects { }` 这一段在**根脚本求值时就跑**，那时子项目的 `plugins { }` 还没执行、
 *  扩展还不存在，直接 `extensions.configure<…>` 会当场失败。`withId` 是「等这个插件真的
 *  被应用之后再做」，与子项目脚本里的书写顺序无关。
 *
 *  ## 为什么三个插件类在这里能直接写
 *
 *  上面 `plugins { }` 里那几个 `apply false` 把它们放进了**整个构建的 classpath**，
 *  所以根脚本可以引用它们的扩展类型（`SpotlessExtension` / `DetektExtension` / DSL 接口），
 *  不必用 `by name` 那套字符串写法。
 */
subprojects {
    // 依赖锁定：把解析结果的版本钉死，写进各模块的 `gradle.lockfile`（入库）。
    //
    //  为什么要有这一层：`app/build.gradle.kts` 里声明的十几个依赖各自带一串传递依赖，
    //  「今天出得出来的包」与「下周出得出来的包」可能差在某个传递依赖的补丁版本上，
    //  而这个模块的界面跑在**别人的进程里**（宿主设置页），线上只看得到行为差异、看不到依赖表。
    //  锁住之后版本升级变成一次显式动作：改完跑 `./gradlew :app:dependencies --write-locks`，
    //  `gradle.lockfile` 的 diff 就是「这次升了什么」的清单。
    //
    //  `lockAllConfigurations()` 而不是只锁 `compileClasspath` / `runtimeClasspath`：三个变体各有
    //  一对，外加 `*LintChecksClasspath`（lint 的检查器本身也是依赖）—— 只锁一对的话，其余那几条
    //  的版本漂移仍然无人管，而它们同样进产物或进检查结论。
    //
    //  注意：**插件与它们自己的工具链不在锁定范围**。AGP / Kotlin / detekt / spotless 走
    //  `plugins {}` 的 classpath，由上面那几行写死的版本号钉着；detekt 与 spotless 各自依赖的
    //  引擎（比如 ktlint 的版本）在根脚本里也是显式常量。这些改版本本来就得动手改文件。
    dependencyLocking {
        lockAllConfigurations()
    }

    // 格式化：Spotless 管「仓库形态」（缩进 / 换行 / 尾随空格 / 导入顺序），引擎 ktlint。
    //
    //  注意：**Spotless 不会去读仓库根那份 `.editorconfig`**（它跑的是 ktlint 的默认档，
    //  那份文件里写的东西一条都不生效 —— 这条踩过：改了风格却毫无变化）。所以规则写在这里的
    //  `editorConfigOverride` 里；`.editorconfig` 留给 IDE 与 detekt（只放「编辑器约定」那几条，
    //  不放 ktlint 规则，免得两处各说一套）。
    plugins.withId("com.diffplug.spotless") {
        extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
            kotlin {
                target("src/**/*.kt")
                ktlint(ktlintVersion).editorConfigOverride(ktlintRules)
                trimTrailingWhitespace()
                endWithNewline()
            }
            kotlinGradle {
                target("*.gradle.kts")
                ktlint(ktlintVersion).editorConfigOverride(ktlintRulesForScripts)
                trimTrailingWhitespace()
                endWithNewline()
            }
        }
    }

    // 静态检查：detekt。规则文件与基线都放在仓库根的 `config/detekt/`（detekt 的惯例位置）。
    //
    //  基线是全仓库共用一份：`config/detekt/baseline.xml` 里每条都带文件与签名，
    //  detekt 按「本模块扫到的文件」去匹配，匹配不上就静默忽略 —— 所以共用一份不会互相污染。
    plugins.withId("dev.detekt") {
        extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
            // 默认规则集全开，`detekt.yml` 只做少量覆盖（见那份文件的说明）
            buildUponDefaultConfig.set(true)
            config.setFrom(rootProject.file("config/detekt/detekt.yml"))
            baseline.set(rootProject.file("config/detekt/baseline.xml"))
            parallel.set(true)
        }
        tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
            // 与 Kotlin 的 jvmTarget 一档：detekt 运行在 JDK 25 上，分析目标仍是 Java 21 字节码
            jvmTarget.set("21")
            //  **把所有变体源集都扫进来**：detekt 对 Android 项目默认只看 `src/main/java`，
            //  而「哪一档有什么能力」正是由 `src/{debug,release,releaseLog}/…/BuildFlags.kt` 决定的
            //  —— 那十来个文件从没进过静态检查，等于最该被管的代码正好在规则之外
            //  （`release` 与 `releaseLog` 那两份 `PageDebugChannel.kt` 逐字重复也是这么漏过去的）。
            //  按目录扫而不是按变体：同一个文件在三档里各有一份，语义上是同一份代码的三个版本。
            //  `setSource` 而不是 `source(...)`：后者是**追加**，会把默认的 `src/main/java`
            //  再扫一遍（同一份文件进两次，判据数跟着翻倍）。
            setSource(
                project.fileTree("src") {
                    include("*/java/**/*.kt")
                    exclude("**/build/**")
                },
            )
            // 扫源码与构建脚本；`build/` 之类的产物本来就在 target 之外
            reports {
                html.required.set(true)
                sarif.required.set(true)
                markdown.required.set(false)
                checkstyle.required.set(false)
            }
        }
    }

    // lint：`:app` 是 application、`:core` 是 library，DSL 类型不同（`ApplicationExtension`
    //  / `LibraryExtension`），但策略是同一份 —— 所以两处都调 [applyProjectPolicy]。
    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            lint { applyProjectPolicy() }
        }
    }
    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            lint { applyProjectPolicy() }
        }
    }
}

// —— 根脚本自己进格式闸 ——
//
//  `subprojects { }` 里那份 `kotlinGradle { target("*.gradle.kts") }` 只作用于两个子模块，
//  根目录这一份（所有共用约束都定义在这里）从来没进过 `spotlessCheck`：它是最该被管的那份
//  构建脚本，却一条格式判据都不吃。这里把它接进来，`gate` 里也跟着多一道。
apply(plugin = "com.diffplug.spotless")

configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    kotlinGradle {
        target("*.gradle.kts")
        ktlint(ktlintVersion).editorConfigOverride(ktlintRulesForScripts)
        trimTrailingWhitespace()
        endWithNewline()
    }
}
