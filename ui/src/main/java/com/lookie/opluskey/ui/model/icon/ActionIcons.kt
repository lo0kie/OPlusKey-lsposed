package com.lookie.opluskey.ui.model.icon

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandKind
import com.lookie.opluskey.core.model.FluidCard
import com.lookie.opluskey.core.model.KsuCompat
import com.lookie.opluskey.core.model.SwitchKind
import com.lookie.opluskey.core.model.SystemSwitches
import com.lookie.opluskey.core.model.actionTokens
import com.lookie.opluskey.core.present.ActionCatalog
import com.lookie.opluskey.core.present.ClockCatalog
import com.lookie.opluskey.core.rom.RomProfile
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.model.text.actionCellIcon
import com.lookie.opluskey.ui.model.text.formatIconOf
import com.lookie.opluskey.ui.model.text.isCommandRef
import io.github.lyxnx.compose.ui.tablericons.TablerIcons
import io.github.lyxnx.compose.ui.tablericons.outline.AccessPoint
import io.github.lyxnx.compose.ui.tablericons.outline.AppWindow
import io.github.lyxnx.compose.ui.tablericons.outline.Apps
import io.github.lyxnx.compose.ui.tablericons.outline.AppsOff
import io.github.lyxnx.compose.ui.tablericons.outline.ArrowBackUp
import io.github.lyxnx.compose.ui.tablericons.outline.Ban
import io.github.lyxnx.compose.ui.tablericons.outline.BatteryEco
import io.github.lyxnx.compose.ui.tablericons.outline.Bell
import io.github.lyxnx.compose.ui.tablericons.outline.BellCog
import io.github.lyxnx.compose.ui.tablericons.outline.BellOff
import io.github.lyxnx.compose.ui.tablericons.outline.BellRinging
import io.github.lyxnx.compose.ui.tablericons.outline.Bluetooth
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple1
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple2
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple3
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple4
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple5
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple6
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple7
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple8
import io.github.lyxnx.compose.ui.tablericons.outline.BoxMultiple9
import io.github.lyxnx.compose.ui.tablericons.outline.BrightnessAuto
import io.github.lyxnx.compose.ui.tablericons.outline.BrightnessUp
import io.github.lyxnx.compose.ui.tablericons.outline.Calculator
import io.github.lyxnx.compose.ui.tablericons.outline.Camera
import io.github.lyxnx.compose.ui.tablericons.outline.Cards
import io.github.lyxnx.compose.ui.tablericons.outline.Category
import io.github.lyxnx.compose.ui.tablericons.outline.CategoryMinus
import io.github.lyxnx.compose.ui.tablericons.outline.CategoryPlus
import io.github.lyxnx.compose.ui.tablericons.outline.CellSignal4
import io.github.lyxnx.compose.ui.tablericons.outline.Click
import io.github.lyxnx.compose.ui.tablericons.outline.Command
import io.github.lyxnx.compose.ui.tablericons.outline.Contrast
import io.github.lyxnx.compose.ui.tablericons.outline.CornerDownLeft
import io.github.lyxnx.compose.ui.tablericons.outline.Cpu
import io.github.lyxnx.compose.ui.tablericons.outline.Crop
import io.github.lyxnx.compose.ui.tablericons.outline.DeviceDesktop
import io.github.lyxnx.compose.ui.tablericons.outline.DeviceMobileBolt
import io.github.lyxnx.compose.ui.tablericons.outline.DeviceMobileVibration
import io.github.lyxnx.compose.ui.tablericons.outline.Dots
import io.github.lyxnx.compose.ui.tablericons.outline.Eye
import io.github.lyxnx.compose.ui.tablericons.outline.Home
import io.github.lyxnx.compose.ui.tablericons.outline.HourglassHigh
import io.github.lyxnx.compose.ui.tablericons.outline.Language
import io.github.lyxnx.compose.ui.tablericons.outline.LanguageOff
import io.github.lyxnx.compose.ui.tablericons.outline.Location
import io.github.lyxnx.compose.ui.tablericons.outline.MessageAi
import io.github.lyxnx.compose.ui.tablericons.outline.Microphone
import io.github.lyxnx.compose.ui.tablericons.outline.Moon
import io.github.lyxnx.compose.ui.tablericons.outline.Music
import io.github.lyxnx.compose.ui.tablericons.outline.NavigationCog
import io.github.lyxnx.compose.ui.tablericons.outline.Nfc
import io.github.lyxnx.compose.ui.tablericons.outline.Notification
import io.github.lyxnx.compose.ui.tablericons.outline.PencilAi
import io.github.lyxnx.compose.ui.tablericons.outline.PictureInPictureOff
import io.github.lyxnx.compose.ui.tablericons.outline.Plane
import io.github.lyxnx.compose.ui.tablericons.outline.PlayerPause
import io.github.lyxnx.compose.ui.tablericons.outline.PlayerPlay
import io.github.lyxnx.compose.ui.tablericons.outline.PlayerStop
import io.github.lyxnx.compose.ui.tablericons.outline.PlayerTrackNext
import io.github.lyxnx.compose.ui.tablericons.outline.PlayerTrackPrev
import io.github.lyxnx.compose.ui.tablericons.outline.PlugConnected
import io.github.lyxnx.compose.ui.tablericons.outline.Power
import io.github.lyxnx.compose.ui.tablericons.outline.Repeat
import io.github.lyxnx.compose.ui.tablericons.outline.RotateRectangle
import io.github.lyxnx.compose.ui.tablericons.outline.Screenshot
import io.github.lyxnx.compose.ui.tablericons.outline.SettingsCog
import io.github.lyxnx.compose.ui.tablericons.outline.SparkleHighlight
import io.github.lyxnx.compose.ui.tablericons.outline.SunLow
import io.github.lyxnx.compose.ui.tablericons.outline.Switch3
import io.github.lyxnx.compose.ui.tablericons.outline.TextScanAi
import io.github.lyxnx.compose.ui.tablericons.outline.ThinkingLow
import io.github.lyxnx.compose.ui.tablericons.outline.Video
import io.github.lyxnx.compose.ui.tablericons.outline.Wifi
import io.github.lyxnx.compose.ui.tablericons.outline.WindowMinimize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * **任意 token** → 图标 —— 步骤行、执行提示、网格、手写配置都走这一支。
 *
 * ## 清单条目以 `Spec.glyph` 为准
 *
 *  `Spec.glyph` 是必填的（`ActionCatalog.GlyphSource`），所以「这一格画什么」在清单里就定完了，
 *  [specIcon] 直接翻译那个声明，**不问 token**。于是这里只写「没有 `Spec` 可查」的那一半：
 *  手写的 `shell:` / `apps:` / `bright:` 之类**带参数**的写法，以及老配置里的值。
 *
 *  **剩下的交给清单**：下面那个 `else` 的最后一支是 `ActionCatalog.specOfToken` ——
 *  清单里有这一条就按它的字形画。原先这一支直接给 `Dots`，于是「清单里明明有、步骤行却没图标」
 *  这一类不一致只能在两处各改一遍才能修好。加一条动作**不必再回来加分支**：
 *  漏了清单就当场编译失败（`glyph` 必填），清单有了这里自动跟上。
 */
internal fun actionIcon(token: String): ImageVector =
    when (token) {
        // 无操作
        Action.NONE -> {
            TablerIcons.Outline.Ban
        }

        // 手电筒 —— 自绘那颗（见 DrawnIcons.Flashlight）：图标库的 `flashlight` 是斜放的
        Action.FLASHLIGHT -> {
            DrawnIcons.Flashlight
        }

        // 电源菜单（弹出关机 / 重启那一层）—— 必须与「电源键」不同字形：同样一颗电源图标摆在一起，
        //  分不出按下的那个是按键还是菜单，所以用「滑杆 + 齿轮」（可调的那一层菜单）。
        // 电源菜单：`menu-2` 三条横线 + 右下角电源符号（「这一格进的是那个菜单」+「菜单里是电源」）
        Action.POWER_MENU -> {
            DrawnIcons.PowerMenu
        }

        // —— 系统侧键场景表里的四条 ——
        // 一键闪记
        Action.OPLUS_PREFIX + RomProfile.NAME_FLASH_MEMORY -> {
            TablerIcons.Outline.PencilAi
        }

        // 免打扰（月亮：勿扰 / 夜间的通用读法）
        Action.OPLUS_PREFIX + RomProfile.NAME_NO_DISTURB -> {
            TablerIcons.Outline.Moon
        }

        // 灵感语音 · 开始 —— `thinking-low`（侧脸 + 一个气泡点）：读作「在想点子」，与「录音」那颗麦克风、
        //  「唤醒小布」那颗对话框都分得开。用户口径指定这一颗。
        Action.OPLUS_PREFIX + RomProfile.NAME_VOICE_MEMORY -> {
            TablerIcons.Outline.ThinkingLow
        }

        // 灵感语音 · 结束 —— `player-stop`（方块）：与「开始」那颗侧脸同一族但一眼读作「停下」，
        //  不与「录音」的麦克风、「录屏」的摄像机撞形。
        Action.OPLUS_PREFIX + RomProfile.NAME_VOICE_MEMORY_STOP -> {
            TablerIcons.Outline.PlayerStop
        }

        // 唤醒小布（语音助手）—— `message-ai`（带 AI 角标的对话框）：与「录音」的麦克风、
        //  「灵感语音」的闪光都不同，一眼读作「叫起那个会说话的助手」。
        Action.OPLUS_PREFIX + RomProfile.NAME_VOICE_ASSIST -> {
            TablerIcons.Outline.MessageAi
        }

        // 录音 —— 切换 / 只开始：同一颗麦克风（两档起的是同一条路，只有「在录时怎么办」不同）
        Action.OPLUS_PREFIX + RomProfile.NAME_RECORDING,
        Action.OPLUS_PREFIX + RomProfile.NAME_RECORDING_START,
        -> {
            TablerIcons.Outline.Microphone
        }

        // 录音 · 只结束：停止那颗 —— 与录屏「只结束」同一个读法，菜单里并排时一眼分得出哪一行是停
        Action.OPLUS_PREFIX + RomProfile.NAME_RECORDING_STOP -> {
            TablerIcons.Outline.PlayerStop
        }

        // 录屏 —— 与「录音」那颗麦克风分开：一个是录画面、一个是录声音，同字形会读错。
        //  用摄像机那一颗（`video`）：用户口径指定。
        Action.OPLUS_PREFIX + RomProfile.NAME_SCREEN_RECORD,
        Action.OPLUS_PREFIX + RomProfile.NAME_SCREEN_RECORD_START,
        -> {
            TablerIcons.Outline.Video
        }

        // 「只结束」那一档：停止那颗 —— 菜单里与上面两档并排时，一眼分得出哪一行是停。
        Action.OPLUS_PREFIX + RomProfile.NAME_SCREEN_RECORD_STOP -> {
            TablerIcons.Outline.PlayerStop
        }

        // 屏幕翻译 —— `language`（「A 文」那个字形）就是「翻译」的通用读法。
        //  与「语言」那几行不撞：那几行用的是 `world` / `abc` / `alphabet-chinese`，
        //  而这一格是「把屏上的字翻掉」这个动作，不是「选语言」。
        Action.OPLUS_PREFIX + RomProfile.NAME_SCREEN_TRANSLATE -> {
            TablerIcons.Outline.Language
        }

        // 屏幕翻译 · 关闭 —— 同一个字形划掉（`language-off`）。清单里这两档收在一格后面
        //  （各自带 `Glyph`），这一支只服务不在清单里的 token：步骤行、手改过的配置。
        Action.OPLUS_PREFIX + RomProfile.NAME_SCREEN_TRANSLATE_STOP -> {
            TablerIcons.Outline.LanguageOff
        }

        // 相机 / 计算器 —— 就是那两件东西自己的字形，别与「打开应用」那颗四宫格混起来：
        //  这两格的价值在于「锁屏上也能直接显示」，一颗通用图标看不出它和打开应用的区别。
        Action.OPLUS_PREFIX + RomProfile.NAME_CAMERA -> {
            TablerIcons.Outline.Camera
        }

        Action.OPLUS_PREFIX + RomProfile.NAME_CALCULATOR -> {
            TablerIcons.Outline.Calculator
        }

        // 响铃状态（那一格；菜单里的「循环」见 [specIcon]）
        //  `bell-cog`：铃铛带齿轮 —— 这一格进的是「设置哪一档」，不是「响铃」这个动作本身。
        ActionCatalog.RINGER_TILE -> {
            TablerIcons.Outline.BellCog
        }

        // 控制中心（`panel:control_center`）—— 用 Command 那颗：它是系统里「控制」那一类的通用读法
        ActionCatalog.PANEL_CONTROL -> {
            TablerIcons.Outline.Command
        }

        // 媒体控制菜单的五条。**格子**那枚不走这里 —— 它跟首行共用同一串 token，由 [specIcon]
        // 按 spec 认领成音符（那是「一类东西」），这里的开关键说的是「那一个具体取值」。
        ActionCatalog.MEDIA_TILE -> {
            TablerIcons.Outline.Switch3
        }

        //  「播放/暂停」那一档**没有单独一支**：它的 token 就是 [ActionCatalog.MEDIA_TILE]
        //  （`keyevent:85`），上面那一支已经接住了 —— 原先这里再写一条同 token 的分支，
        //  永远走不到（`when` 按顺序取第一个）。格子那枚的「音符」由 `specIcon` 按 spec 认领。

        // 把前台应用收成小窗 —— 展开档：竖窗口 + 正中一块小窗（`app-window-center` 逆时针转 90°）
        Action.ZOOM_MINI -> {
            DrawnIcons.MiniWindowExpand
        }

        // 收起档：竖窗口 + 右上角一块小窗（`app-window-bottom-right` 逆时针转 90°），
        //  与展开档只差那块小窗的位置（正中 vs 角上），一眼分得开
        Action.ZOOM_MINI_COLLAPSE -> {
            DrawnIcons.MiniWindowCollapse
        }

        else -> {
            //  shell 正文（去掉 `shell:` 前缀）—— 两条 KSU 别名的认领看的是正文那一层
            val shell = token.removePrefix(Action.SHELL_PREFIX)
            when {
                // 截图那条 shell（清单里是 `service call color_screenshot 1`）。
                //  判据走 [KsuCompat.isScreenshotAlias]，也就是执行侧那一把尺子（前缀匹配 +
                //  这一条里没串别的命令），**不能**用 `token.contains(...)`：
                //  写 `shell:echo oplus.intent.action.DIRECT_SIDEBAR_SERVICE` 这种只是**提到**它的
                //  命令也会被认成「识屏」—— 图标与执行侧的实际行为对不上（那边根本不认）。
                KsuCompat.isScreenshotAlias(shell) -> {
                    TablerIcons.Outline.Screenshot
                }

                // 小布识屏那条 shell（`DIRECT_SIDEBAR_SERVICE`）—— 语义是「识屏」。判据同上
                KsuCompat.isSidebarAlias(shell) -> {
                    TablerIcons.Outline.TextScanAi
                }

                //  单条命令那一族（`shell:` 原文 / `cmd:` 名字）与类型图标**同一颗** —— 字形只定义
                //  在 `PageIcons.CommandSingle` 一处，这里引用它，别再各写一个终端字形
                token.startsWith(Action.SHELL_PREFIX) -> {
                    PageIcons.CommandSingle
                }

                // 区别只在内容存哪（`shell:` 是原文，`cmd:` 是名字）
                token.startsWith(Command.PREFIX) -> {
                    PageIcons.CommandSingle
                }

                // 快捷方式（`appshortcut:`）与「打开应用」共用一颗字形：都是「把某个东西叫起来」。
                //  `apps`（四宫格里各是一个应用形状）读作「一堆应用」，比原来的 `layout-grid`
                //  （四个方块）更能与「显示系统应用」那颗 `grid-dots` 分开。
                token.startsWith(Action.APP_PREFIX) || token.startsWith(Action.APP_SHORTCUT_PREFIX) -> {
                    TablerIcons.Outline.Apps
                }

                // 快捷方式 id（`shortcut:<id>`）—— 与上面那族同义，但写的是 id 不是包名，
                //  给它一颗自己的字形，别落 `Dots`（清单里这两档都教用户手写，图标必须是可辨的）。
                //  取「支持的命令格式」那一行同一颗（`FormatShortcut`）：同一条写法在网格与图例里
                //  不该长两张脸。
                token.startsWith(Action.SHORTCUT_PREFIX) -> {
                    PageIcons.FormatShortcut
                }

                // `intent:ACTION` —— 按 action 起界面
                token.startsWith(Action.INTENT_PREFIX) -> {
                    TablerIcons.Outline.AppWindow
                }

                // 系统开关（`setting:<id>` / `:on` / `:off`）—— 每一条都有自己的字形，从清单里
                //  一眼分得开；三态里「打开 / 关闭」另换开关键字形（见 [systemSettingIcon]）
                token.startsWith(Action.SETTING_PREFIX) -> {
                    systemSettingIcon(token)
                }

                // 「以小窗口打开」（`window:目标`）：新起一个窗口 —— 与「把前台的收成小窗」那两档
                // （`zoom:mini` / `zoom:mini:collapse`，见上面）是**三支不同字形**，别顺手并回来。
                token.startsWith(Action.WINDOW_PREFIX) -> {
                    TablerIcons.Outline.WindowMinimize
                }

                // 结束应用（`proc:stop:包名` / `proc:stop:foreground`）—— 方块（「停掉」）；
                //  认不出（手改坏了）给那颗芯片
                token.startsWith(Action.PROCESS_PREFIX) -> {
                    when (ActionCatalog.actionOf(token)) {
                        is Action.Process, is Action.ProcessForeground -> TablerIcons.Outline.PlayerStop
                        else -> TablerIcons.Outline.Cpu
                    }
                }

                // 屏幕亮度 / 音量（`bright:+15` / `volume:+10`）：**token 带数值**，上面的常量分支
                // 接不住，漏了这里就掉到下面那颗 `Dots` —— 步骤行里看着像「没配图标」。
                // 三档的取法与菜单里那三行同一套（见 `Glyph` 那段）。
                token.startsWith(Action.BRIGHT_PREFIX) -> {
                    brightnessGlyph(token)
                }

                token.startsWith(Action.VOLUME_PREFIX) -> {
                    volumeGlyph((ActionCatalog.actionOf(token) as? Action.Volume)?.mode)
                }

                // 铃声音量（`ringervolume:+10`）—— 与上面那族同一套角标、底图换成铃铛，
                //  只在步骤行里出现（格子那颗是 `bell-ringing`，见 [glyphIcon]）
                token.startsWith(Action.RINGER_VOLUME_PREFIX) -> {
                    ringerVolumeGlyph((ActionCatalog.actionOf(token) as? Action.RingerVolume)?.mode)
                }

                // 计时器（`timer:<秒>` / 不带时长的 `timer:`）—— 清单里只有 `clock:` 那一格
                //  （点它才挑时长），挑完落成的这一条**不在索引里**（`ClockCatalog.timerSpecOf` 是
                //  现造的），原先掉到下面那颗 `Dots`：常用命令 / 步骤行里看着像「没配图标」。
                //  字形取格子那一份（[ClockCatalog.TILE_SPEC]），同一件事不写第二颗。
                token.startsWith(Action.TIMER_PREFIX) -> {
                    specIcon(ClockCatalog.TILE_SPEC)
                }

                //  最后一道：**清单里有这一条就按 `Spec.glyph` 画** —— 字形只声明在清单一处，
                //  这张表不再抄第二遍（这一支原先掉到 `Dots`，于是「清单里明明有、步骤行却没图标」）。
                //  再退一步是「支持的命令格式」那几族（`notify:` / `fluid:` / `toast:` /
                //  `keyevent:`）：它们没有图形入口、只能手写，字形与那张卡同一份 —— 手改过的配置
                //  落在常用命令里时，行首也该是那张卡上那颗，而不是 `Dots`。
                else -> {
                    ActionCatalog.specOfToken(token)?.let(::specIcon)
                        ?: formatIconOf(token)
                        ?: TablerIcons.Outline.Dots
                }
            }
        }
    }

/**
 * 亮度那一档在步骤行里的图标 —— 与菜单里那三行同一套（底图 + 右下角角标，见 `DrawnIcons`）：
 * 更亮是加号、更暗是减号、「设置为」是齿轮。
 *
 *  认不出（手改坏了）时给「设置为」那颗：那是这一族里最中性的一档。
 */
private fun brightnessGlyph(token: String): ImageVector =
    when ((ActionCatalog.actionOf(token) as? Action.Brightness)?.mode) {
        Action.Brightness.Mode.ADD -> DrawnIcons.BrightnessAdd
        Action.Brightness.Mode.SUB -> DrawnIcons.BrightnessSub
        else -> DrawnIcons.BrightnessSet
    }

/**
 * 媒体音量那一档：同一颗喇叭底图，右下角换角标（加 / 减 / 齿轮），格子那颗不带角标。
 *
 *  铃声音量走 [ringerVolumeGlyph]：动词一样、对象不同，底图换成铃铛 —— 两族各画一套，
 *  扫一眼先认出「喇叭还是铃铛」，再认出「加、减还是设」。
 *
 * @param mode 这一条写的是哪一档；`null`（手改坏了 / 不是这一族）按「设置为」收口
 */
private fun volumeGlyph(mode: Action.Volume.Mode?): ImageVector =
    when (mode) {
        Action.Volume.Mode.ADD -> DrawnIcons.VolumeAdd

        Action.Volume.Mode.SUB -> DrawnIcons.VolumeSub

        //  认不出（手改坏了）时给「设置为」那颗：这一族里最中性的一档
        else -> DrawnIcons.VolumeSet
    }

/**
 * 铃声音量那一档：铃铛底图 + 同一套角标（与 [volumeGlyph] 同尺，只换底图）。
 *
 * @param mode 这一条写的是哪一档；`null`（手改坏了 / 不是这一族）按「设置为」收口
 */
private fun ringerVolumeGlyph(mode: Action.Volume.Mode?): ImageVector =
    when (mode) {
        Action.Volume.Mode.ADD -> DrawnIcons.RingerVolumeAdd

        Action.Volume.Mode.SUB -> DrawnIcons.RingerVolumeSub

        //  认不出（手改坏了）时给「设置为」那颗：这一族里最中性的一档
        else -> DrawnIcons.RingerVolumeSet
    }

/**
 * 「系统开关」里那几条开关的字形 —— 查 [systemSwitchKindIcon]（那张表在本文件下半段：
 * 它对 `SwitchKind` 枚举做 `when`，加一条开关漏配字形当场编译失败）。
 *
 *  **三态共用同一颗「种类」字形**（蓝牙就是蓝牙、WIFI 就是 WIFI）：
 *  原先「打开 / 关闭」两档分别换成 `toggle-right` / `toggle-left`，于是同一个开关的三档
 *  长得像三个不同的东西 —— 而「系统开关」这一族本来就没有自己的字形，它们只是某条开关的
 *  三种取值（用户口径：「它们不是没有图标吗」）。状态由行首那句「打开蓝牙 / 关闭蓝牙」说。
 */
private fun systemSettingIcon(token: String): ImageVector = systemSwitchKindIcon(SystemSwitches.kindOf(token))

/**
 * 界面处处共用的那一颗图标 —— [specIcon] 的**按需版**，带进程内缓存。
 *
 *  网格格子、格子里那行小字、「添加命令」浮层的行、入口格菜单的行，一律走这里 ——
 *  同一格在哪一处露面都是同一颗字形（同一个 `ImageVector` 实例），也不再各自现调 [specIcon]。
 *
 *  ## 为什么是「读一颗建一颗」而不是先把整张表建出来
 *
 *  内置动作 + 各层菜单的取值 + 命令库，合起来有一百五十多项，而一屏只画得出二三十格。
 *  原来是在页面级 `derivedStateOf` 里把整条队列 `associateWith { specIcon(it) }`：第一次有人读，
 *  就在**组合期**把那一百多颗全建一遍（每颗要建一串 path 节点）—— 冷启动后第一次进
 *  「按键绑定」页那一下轻微掉帧就是这一笔。改成读一颗建一颗之后，首帧只建真正画到的那几十颗，
 *  其余等它被画到时再建；取值完全一样，先建后建不影响结果。
 *
 *  缓存放在**文件级**而不是某个页面对象里：读它的那几处在**不同的树**里（网格在
 *  `BindingPagerScreen`、「添加命令」浮层在 `CommandScreen`），各自记会各建一份。
 *  命令库变了**不清缓存**：键是 [ActionCatalog.Spec]（含 token 与标题，是 `data class`），
 *  改个名字就是新键；旧键留在表里只是几个旧引用。
 *
 *  **必须是并发安全的**：`tileIcon` 大多在主线程的组合期调，但 `specIcon` 里要问
 *  `PackageManager`（自定义命令取应用图标），已经有调用点从 IO 线程进来 —— 普通 `HashMap`
 *  并发 put 在扩容时会丢条目，极端情况下结构损坏。
 */
private val iconCache = java.util.concurrent.ConcurrentHashMap<ActionCatalog.Spec, ImageVector>()

internal fun tileIcon(spec: ActionCatalog.Spec): ImageVector = iconCache.getOrPut(spec) { specIcon(spec) }

/**
 * 一条清单条目（[ActionCatalog.Spec]）的图标 —— **界面不直接调它**，一律走 [tileIcon]
 * （那里带缓存，且只在这一格真被画到时才建）。也不要直接调 [actionIcon]。
 *
 *  ## 为什么这里不按 token 猜
 *
 *  `Spec.glyph` 是**必填**的（`ActionCatalog.GlyphSource`），所以「这一格画什么」在清单里就
 *  定完了，这里只做翻译。原先它是 `glyph ?: actionIcon(canonicalToken)` —— 空着就按 token
 *  猜，而猜的那张表在 [actionIcon] 里，两张表要手工同步：加一条动作漏了图标**不报错**，
 *  只掉到 `Dots`（看着像「这条本来就没配图标」）。
 *
 *  三种来源都是**声明**，不是猜：
 *   · [ActionCatalog.Glyph]（枚举自身就是一种 `GlyphSource`）→ [glyphIcon] 翻译；
 *   · `GlyphSource.ByCommand` → 命令自己的字形（单条 / 多条 / 几步 / 是否提权）；
 *   · `GlyphSource.BySwitchKind` → 开关种类的字形（同一开关三档共用一颗）。
 */
internal fun specIcon(spec: ActionCatalog.Spec): ImageVector =
    when (val glyph = spec.glyph) {
        is ActionCatalog.Glyph -> {
            glyphIcon(glyph)
        }

        is ActionCatalog.GlyphSource.ByCommand -> {
            commandIcon(glyph.kind, glyph.steps, glyph.root, glyph.body, glyph.viaShizuku)
        }

        is ActionCatalog.GlyphSource.BySwitchKind -> {
            systemSwitchKindIcon(glyph.id)
        }
    }

/**
 * 字形名 → 图标 —— **全项目唯一一处映射**（[ActionCatalog.Glyph] 是封闭枚举，加一档字形才碰它）。
 * 这几种「一个 token 两支字形」和「标记格」原来散在 [specIcon] 里用 `spec ===` / `token ==` 认领，
 * 那等于把注册信息漏在渲染层；现在字形随条目一起注册、这里只翻译。
 *
 * ## 为什么压掉 `CyclomaticComplexMethod` 与 `LongMethod`
 *
 *  这是一张**纯映射**：分支数恒等于 [ActionCatalog.Glyph] 的项数，加一档动作就多一支 ——
 *  拆成几个小函数只是把计数挪走，既不降复杂度也不增可读性；长度同理，它是「枚举项数 × 两行」，
 *  不是「这件事本身太长」。保留 `when` 而不是改成查表，是为了「加了枚举值忘了配图标」在
 *  **编译期**就报错（查表会退化成运行时的兜底图标）—— 而那也正是不能拆成「先查一小族、
 *  查不到再往下走」的原因：那种拆法要么丢掉穷尽性，要么得补一个 `else`，等于把这条判据也丢掉。
 */
private fun glyphIcon(glyph: ActionCatalog.Glyph): ImageVector =
    when (glyph) {
        ActionCatalog.Glyph.RingerTile -> TablerIcons.Outline.BellCog

        // 响铃状态的「循环」那一档：与铃声音量那三颗同一颗铃铛，角标换成一圈箭头
        ActionCatalog.Glyph.Repeat -> DrawnIcons.RingerCycle

        //  媒体控制那一格是**音符**（清单里这一档的语义就是「播放 / 上一首 / 下一首」）——
        //  原先这里换成了 `PhotoVideo`，图标与那一格的动作完全对不上。
        ActionCatalog.Glyph.MediaTile -> TablerIcons.Outline.Music

        ActionCatalog.Glyph.NavigationCog -> PageIcons.NavigationCog

        ActionCatalog.Glyph.Click -> PageIcons.Click

        ActionCatalog.Glyph.Panels -> PageIcons.Panels

        ActionCatalog.Glyph.MiniWindow -> PageIcons.MiniWindow

        // 「系统开关」入口格：带齿的齿轮（`settings-cog`，这一格进的是清单，不是某个取值）
        ActionCatalog.Glyph.SystemSwitch -> TablerIcons.Outline.SettingsCog

        // 「屏幕亮度」那一格：`brightness-up`（内圈 + 八道短光）—— 与菜单那三行同一颗底图
        ActionCatalog.Glyph.Brightness -> TablerIcons.Outline.BrightnessUp

        // 菜单的「增加 / 减少 / 设置为」：太阳缩一档，右下角换角标（加 / 减 / 齿轮）——
        //  与「音量」那张菜单同一套角标，两族只有底图不同。
        ActionCatalog.Glyph.BrightnessUp -> DrawnIcons.BrightnessAdd

        ActionCatalog.Glyph.BrightnessDown -> DrawnIcons.BrightnessSub

        ActionCatalog.Glyph.BrightnessSet -> DrawnIcons.BrightnessSet

        // 「音量」那一格：喇叭 + 两道声波（这一格说的就是音量本身）
        ActionCatalog.Glyph.Volume -> DrawnIcons.VolumeTile

        // 「铃声音量」那一格：**带声波的铃铛**（`bell-ringing`）—— 与旁边那颗喇叭一眼分得开，
        //  也不会与「响铃状态」那颗 `bell-cog` 混：那一颗是「进设置挑模式」，这一格是「调它的音量」。
        ActionCatalog.Glyph.RingerVolume -> TablerIcons.Outline.BellRinging

        // 菜单的「增加 / 减少 / 设置为」：同一颗喇叭缩一档 + 右下角角标，与亮度那张菜单同尺
        ActionCatalog.Glyph.VolumeUp -> DrawnIcons.VolumeAdd

        ActionCatalog.Glyph.VolumeDown -> DrawnIcons.VolumeSub

        ActionCatalog.Glyph.VolumeSet -> DrawnIcons.VolumeSet

        // 铃声音量那三行：铃铛底图 + 同一套角标（与上面那三行只换底图）
        ActionCatalog.Glyph.RingerVolumeUp -> DrawnIcons.RingerVolumeAdd

        ActionCatalog.Glyph.RingerVolumeDown -> DrawnIcons.RingerVolumeSub

        ActionCatalog.Glyph.RingerVolumeSet -> DrawnIcons.RingerVolumeSet

        // 「小布 AI」入口格：`sparkle-highlight`（闪光带高亮框）—— 与「灵感语音」那颗普通闪光
        //  分得开：这一格是**一类东西**（四件小布能力），不是「灵感语音」那个取值本身。
        ActionCatalog.Glyph.XiaobuAi -> TablerIcons.Outline.SparkleHighlight

        // 「锁屏快捷」入口格：**手机 + 闪电**（`device-mobile-bolt`）—— 「在锁屏上按一下就开」这件事
        //  本身（相机 / 计算器在菜单里）。手机外框把它按在「锁屏」这个场景上，闪电说的是「一下就开」。
        //  不用锁：锁是「锁屏」这个**状态**的读法，而这一格的动作是「打开」，摆一把锁会被读成
        //  「锁定 / 锁屏」那一档动作（也与「手电筒」那颗灯泡太近）。只画闪电又太抽象 ——
        //  一道光可以指「快」「电」「一键」，落到哪件事上全靠猜。
        ActionCatalog.Glyph.Keyguard -> TablerIcons.Outline.DeviceMobileBolt

        // 「应用控制」入口格：`category`（一个框 + 里面两小格）—— 管的是「哪一个应用」。
        ActionCatalog.Glyph.AppControl -> TablerIcons.Outline.Category

        // 「应用控制」菜单里「打开应用」那一行：`category-plus`，与结束那一颗 `category-minus`
        //  配成一对（同一族的底子、角上换符号）。
        //  为什么不再自己拼（一叠方块 + 右下角三角 / 方块）：那套拼法的底图必须给右下角让位，
        //  而这一族的辨识度全在「四块」上 —— 少一块就只剩三个方框，读不出是「应用」
        //  （用户口径「别画了，换成 category / category-minus / category-plus」）。
        ActionCatalog.Glyph.AppOpen -> TablerIcons.Outline.CategoryPlus

        // 「应用控制」菜单里「结束应用」那一行：`category-minus` —— 与打开那一颗同一族。
        ActionCatalog.Glyph.StopApp -> TablerIcons.Outline.CategoryMinus

        // 「应用控制」菜单里「结束前台应用」那一行：`apps-off` —— 与上一行「结束应用」的
        //  `category-minus` 分开（用户口径「结束前台用 apps-off，结束应用不要改」）。
        ActionCatalog.Glyph.StopForegroundApp -> TablerIcons.Outline.AppsOff

        ActionCatalog.Glyph.CloseMiniWindows -> TablerIcons.Outline.PictureInPictureOff

        // 「灵感语音」那一行（点开再选开始 / 结束）：与开始那一档同一颗侧脸，
        //  这一行代表的是**这一族**，具体哪一档在选择器里说。
        ActionCatalog.Glyph.VoiceMemory -> TablerIcons.Outline.ThinkingLow

        // 「录屏」那一格 / 那一行 / 三态弹窗的标题：**同一颗摄像机**。
        //  三档不再各画一颗（用户口径「录屏不用换图标了，改成用选择器选三态」）：它们是同一个
        //  动作的三种状态，而这套角标在图里占的是右下角那块地 —— 一颗底图要同时给三角 / 方块
        //  留位，底图本身就得缩，录屏那颗摄像机瘦下去之后反而认不出是摄像机了。
        ActionCatalog.Glyph.ScreenRecord -> DrawnIcons.ScreenRecordTile

        // 「录音」那一格 / 三态弹窗的标题：与录音那两档取值同一颗麦克风。
        //  三档共一颗的理由同录屏：状态由小字 / 文案说（`录音 - 开始`），不靠字形。
        ActionCatalog.Glyph.Record -> TablerIcons.Outline.Microphone

        // ── 下面这一批是从 `actionIcon` 那张 token 表搬过来的 ──
        //  原先它们靠 `actionIcon(token)` 猜；`Spec.glyph` 必填之后清单条目自己声明，
        //  这里只是「名字 → 矢量」的翻译，不再是第二份判断。
        ActionCatalog.Glyph.NoOp -> TablerIcons.Outline.Ban

        // 「跟随默认」那一格：一支折回左下的箭头（`corner-down-left`），读作「这一档回到上一条路」。
        //  与「无操作」那颗禁止符号分开摆 —— 那一颗说「什么都不做」，这一颗说「交给按键绑定」。
        ActionCatalog.Glyph.Follow -> TablerIcons.Outline.CornerDownLeft

        ActionCatalog.Glyph.Flashlight -> DrawnIcons.Flashlight

        ActionCatalog.Glyph.PowerKey -> TablerIcons.Outline.Power

        ActionCatalog.Glyph.PowerMenu -> DrawnIcons.PowerMenu

        ActionCatalog.Glyph.FlashNote -> TablerIcons.Outline.PencilAi

        ActionCatalog.Glyph.VoiceAssist -> TablerIcons.Outline.MessageAi

        ActionCatalog.Glyph.VoiceMemoryStop -> TablerIcons.Outline.PlayerStop

        ActionCatalog.Glyph.ScreenRecognition -> TablerIcons.Outline.TextScanAi

        ActionCatalog.Glyph.ScreenTranslate -> TablerIcons.Outline.Language

        ActionCatalog.Glyph.ScreenTranslateStop -> TablerIcons.Outline.LanguageOff

        ActionCatalog.Glyph.Camera -> TablerIcons.Outline.Camera

        ActionCatalog.Glyph.Calculator -> TablerIcons.Outline.Calculator

        ActionCatalog.Glyph.Screenshot -> TablerIcons.Outline.Screenshot

        ActionCatalog.Glyph.ScreenCapture -> TablerIcons.Outline.DeviceDesktop

        ActionCatalog.Glyph.ScreenshotFull -> TablerIcons.Outline.Screenshot

        ActionCatalog.Glyph.ScreenshotArea -> TablerIcons.Outline.Crop

        // 计时器：沙漏 —— 「等一段时间、往下漏」
        ActionCatalog.Glyph.Timer -> TablerIcons.Outline.HourglassHigh

        ActionCatalog.Glyph.Home -> TablerIcons.Outline.Home

        ActionCatalog.Glyph.Back -> TablerIcons.Outline.ArrowBackUp

        ActionCatalog.Glyph.Recents -> TablerIcons.Outline.Cards

        ActionCatalog.Glyph.Notification -> TablerIcons.Outline.Notification

        ActionCatalog.Glyph.ControlCenter -> TablerIcons.Outline.Command

        ActionCatalog.Glyph.MediaSwitch -> DrawnIcons.MediaPlayPause

        ActionCatalog.Glyph.MediaPlay -> TablerIcons.Outline.PlayerPlay

        ActionCatalog.Glyph.MediaPause -> TablerIcons.Outline.PlayerPause

        ActionCatalog.Glyph.MediaPrev -> TablerIcons.Outline.PlayerTrackPrev

        ActionCatalog.Glyph.MediaNext -> TablerIcons.Outline.PlayerTrackNext

        ActionCatalog.Glyph.VolumeKeyUp -> DrawnIcons.VolumeKeyUp

        ActionCatalog.Glyph.VolumeKeyDown -> DrawnIcons.VolumeKeyDown

        ActionCatalog.Glyph.MiniExpand -> DrawnIcons.MiniWindowExpand

        ActionCatalog.Glyph.MiniCollapse -> DrawnIcons.MiniWindowCollapse

        ActionCatalog.Glyph.RingerNormal -> TablerIcons.Outline.Bell

        ActionCatalog.Glyph.RingerVibrate -> TablerIcons.Outline.DeviceMobileVibration

        ActionCatalog.Glyph.RingerSilent -> TablerIcons.Outline.BellOff

        ActionCatalog.Glyph.Apps -> TablerIcons.Outline.Apps
    }

/**
 * 一条自定义命令的类型图标：单条 → **它自己那种写法**的格式图标（[formatIconOf]），
 * 多条 → 按步骤数的 [commandSerialIcon]。
 *
 * ## 单条那颗先看「身份」，不看就看「写法」
 *
 * · **以 root 执行**：整颗换成 [PageIcons.CommandRoot]（井号，root 的提示符）；
 * · **经 Shizuku 执行**：整颗换成 [PageIcons.CommandShizuku]（当前是占位字形）；
 * · **两者都不是**：按写法取底图 —— `shell:` → 终端、`notify:` → 消息、`fluid:` → 横胶囊 …
 *   与「支持的命令格式」那张卡同一份表（[formatIconOf] 直接查它）；认不出的写法退回
 *   [PageIcons.CommandSingle] 那颗通用终端。
 *
 *  两种身份**不拼角标**：底图加一颗井号读起来仍是「一条 shell 命令」，而「以 root 执行」
 *  与「经 Shizuku 执行」说的是**同一件事的两种选择**（这条命令以谁的身份跑），一个整颗记号
 *  比半个角标更省事 —— 也免得同一张清单里出现「终端 + 井号」与「井号」两种画法。
 *
 * ## 身份只对 `shell:` 生效
 *
 *  其余写法（`toast:` / `notify:` / `fluid:` / `keyevent:` …）走模块自己的通道，**不经过 shell**，
 *  「以 root / Shizuku 执行」那两个开关对它们不起作用（判据 `Action.usesRoot`）—— 所以老配置里
 *  那些命令即使带着 `root: true`、`viaShizuku: true`，也不该整颗换成井号 / Shizuku 的记号。
 *
 *  与「命令设置」那张卡的显隐是**同一份判据**（`Action.usesRoot`）：界面上看得见开关的那一档，
 *  列表里才看得见身份记号 —— 两处各判一遍时，「能看见井号却看不见开关」迟早会出现。
 *
 *  两条通道互斥；旧配置里两条都为真时**与执行侧同序**：先看 Shizuku（执行时也是先判它）。
 *
 * 多条命令没有身份这一档（它的 `root` 只管正文里那些 `shell:` 步骤，不是这条命令的身份），
 * 仍按步骤数取方框。
 *
 * 三个地方共用这一份：网格格子与「自定义命令」卡片、步骤行里引用另一条命令的那枚小图标
 * （[stepIcon] 从命令库查出被引用的那条之后转给它）。
 *
 * @param root 单条命令是否以 root 执行（`Command.root`）；多条与非 `shell:` 的写法忽略
 * @param body 单条命令的正文 —— 按它开头的前缀取底图；多条忽略
 * @param viaShizuku 单条命令是否经 Shizuku 执行（`Command.viaShizuku`）；同上只对 `shell:` 生效
 */
internal fun commandIcon(
    kind: CommandKind,
    steps: Int,
    root: Boolean = false,
    body: String = "",
    viaShizuku: Boolean = false,
): ImageVector =
    when (kind) {
        CommandKind.SERIAL -> {
            commandSerialIcon(steps)
        }

        CommandKind.SINGLE -> {
            val shell = Action.parse(body).usesRoot
            when {
                //  Shizuku 优先：与执行侧同序（`ShellRunner` 先判 `viaShizuku`）
                viaShizuku && shell -> PageIcons.CommandShizuku

                root && shell -> PageIcons.CommandRoot

                else -> formatIconOf(body) ?: PageIcons.CommandSingle
            }
        }
    }

/**
 * 「多条命令」的类型图标 —— 按步骤数取 `box-multiple-N`，一眼能看出这条有几步。
 *
 * 档位与 `Command.MAX_STEPS` 同宽（1~9）；0 步（还没加步骤的草稿）与超出上限的都以首尾两档收口，
 * 图标只说明「几步」，不承担校验。
 */
internal fun commandSerialIcon(steps: Int): ImageVector = SERIAL_STEP_ICONS[steps.coerceIn(1, SERIAL_STEP_ICONS.size) - 1]

/**
 * 步骤数 → 字形，下标 0 是 1 步。长度必须等于 `Command.MAX_STEPS`，否则上一步的钳位会串档。
 *
 *  上限取 9 正是因为图标库的数字字形只画到这里：再多一步就没有「第 10 步」可画，
 *  要么拿一颗不带数字的图标糊过去，要么上限跟着数字走 —— 这里选后者。
 */
private val SERIAL_STEP_ICONS: List<ImageVector> =
    listOf(
        TablerIcons.Outline.BoxMultiple1,
        TablerIcons.Outline.BoxMultiple2,
        TablerIcons.Outline.BoxMultiple3,
        TablerIcons.Outline.BoxMultiple4,
        TablerIcons.Outline.BoxMultiple5,
        TablerIcons.Outline.BoxMultiple6,
        TablerIcons.Outline.BoxMultiple7,
        TablerIcons.Outline.BoxMultiple8,
        TablerIcons.Outline.BoxMultiple9,
    )

// 「系统开关」那一族的字形。

/**
 * 开关**种类**那一层的字形 —— 对 [SwitchKind] 做 `when`，**没有 `else`**。
 *
 *  这是这一族唯一一张表。加一条开关（`SwitchKind` 加一项）忘了配字形时，这个 `when` 不完备
 *  ⇒ **当场编译失败**（`'when' expression must be exhaustive. Add the 'XXX' branch`），
 *  而不是像原先那样掉到 `Dots`（界面上看着像「这条本来就没配图标」）。
 *
 *  实测过：往 `SwitchKind` 里加一个不配字形的值，编译报的就是上面那句。
 *
 *  ## 为什么不再是 `Map<String, () -> ImageVector>`
 *
 *  原先是一张 `id → lambda` 的 map：lambda 是为了「读一颗建一颗」（`ImageVector` 是顶层 val，
 *  整表预建是冷启动后第一次进页的那笔掉帧）。这个取舍现在还在 —— `when` 的每个分支是
 *  **表达式**，只在这一格真被画到时才求值，冷启动开销与之前相同。
 *
 *  换来的是「漏了会报错」，而 map 缺键只能静默兜底。两者不可兼得，优先要前者：
 *  这张表一共十三项、一年也未必加一条，编译期检查比启动快几微秒值钱得多。
 */
private fun switchKindIcon(kind: SwitchKind): ImageVector =
    when (kind) {
        SwitchKind.BT -> TablerIcons.Outline.Bluetooth

        SwitchKind.WIFI -> TablerIcons.Outline.Wifi

        SwitchKind.CELL -> TablerIcons.Outline.CellSignal4

        SwitchKind.ROTATION -> TablerIcons.Outline.RotateRectangle

        SwitchKind.NFC -> TablerIcons.Outline.Nfc

        SwitchKind.AIRPLANE -> TablerIcons.Outline.Plane

        // 定位服务：与系统「位置信息」那颗准星同一套读法
        SwitchKind.LOCATION -> TablerIcons.Outline.Location

        // 免打扰（月亮：勿扰 / 夜间的通用读法）—— 老配置里 `oplus:no_disturb` 也落到这里
        SwitchKind.DND -> TablerIcons.Outline.Moon

        // 手电筒：与网格里那一格（`Action.FLASHLIGHT`）同一颗，同一个意思不该有两个长相
        SwitchKind.FLASHLIGHT -> DrawnIcons.Flashlight

        // 暗色模式：与「外观」里那档「跟随系统」**同一颗**（`contrast`，黑白各半的圆）——
        //  两处说的都是「亮 / 暗」这件事，长得一样才读得出是同一个概念
        SwitchKind.DARKMODE -> TablerIcons.Outline.Contrast

        SwitchKind.POWERSAVE -> TablerIcons.Outline.BatteryEco

        // 半个太阳（「再压一档亮度」），与 darkmode 那颗黑白圆分开：那条改配色，这条改屏幕暗到什么程度
        SwitchKind.EXTRADIM -> TablerIcons.Outline.SunLow

        // 自动亮度：太阳 + 一个 A（与「跟随系统」那行同一颗），与上下两档「亮度本身」分开
        SwitchKind.AUTOBRIGHTNESS -> TablerIcons.Outline.BrightnessAuto

        // 热点：WIFI 加一个发射点（与 WIFI 那颗同族，但说「往外发」而不是「连上去」）
        SwitchKind.HOTSPOT -> TablerIcons.Outline.AccessPoint

        // 护眼模式：一只眼。这一族里没有别的「看」类的开关，不会与谁混
        SwitchKind.EYEPROTECT -> TablerIcons.Outline.Eye

        // 旁路充电：插头（电直供设备、不经过电池）。不借 `BatteryCharging`——那是「在充电」，
        //  与「绕开电池」正好相反
        SwitchKind.BYPASSCHARGE -> TablerIcons.Outline.PlugConnected
    }

/**
 * 开关**种类**那一层的字形（字符串 id 那一版）—— 给「手改配置里认不出的 id」兜底。
 *
 *  认得出就走 [switchKindIcon]（那张 `when` 是穷尽的，漏不了）；认不出给 `Dots`：
 *  那时确实没有什么可画，而不是「我们忘了配」—— 这两件事在界面上长得一样，在这里分得开。
 */
internal fun systemSwitchKindIcon(id: String): ImageVector = SwitchKind.of(id)?.let(::switchKindIcon) ?: TablerIcons.Outline.Dots

/**
 * 把**可能被执行到的动作**逐个渲染成 png，写进宿主的共享目录 ——
 * 「执行时提示走流体云」那一档执行时按 token 找回来（`FluidCard.actionNameOf`）。
 *
 *  来源：配置里绑着的（`actionTokens()`）、**命令库里的每一条**、多条命令的每一个步骤，
 *  以及传进来的**草稿**（含草稿步骤）—— 后几路是「测试命令」逐条提示要的。
 *
 * ## 为什么挂在设置页根上
 *
 *  执行提示发生在**宿主主进程**，而动作图标是 Compose 的 `ImageVector`，那边没有 Compose
 *  运行时（与 `fluid:` 图标同一条理由，见 `FluidCardArt`）。所以只能在这个页面进程里先画好、
 *  落成文件；宿主侧只认文件。
 *
 *  挂在根上而不是某个开关旁边：预热要覆盖**整份配置**（用户可能在这颗键上绑 A、那颗绑 B），
 *  而配置每次写盘都会换一个新实例 —— 这里跟着它重算一份 token 表，新绑上的动作立刻就有图。
 *
 * ## 已经画过的不再画
 *
 *  文件名由 token 决定，token 不变 ⇒ 图标不变。重进页面 / 编辑别的项时不重复画那几十张
 *  （每张都要走一次 Canvas + PNG 压缩）。唯一的例外是 `cmd:` 改了命令类型（单条 ↔ 多条）——
 *  那种情况下 token 不变、图标会短暂停在旧形状，直到下次换绑或清数据；它不影响胶囊弹出来。
 */
@Composable
internal fun SettingsPage.PrewarmActionIcons(draft: Command? = null) {
    val config = configState.config.value
    val commands = configState.commands.value
    val ctx = LocalContext.current
    //  `actionTokens()` 是全项目唯一那份遍历（改名 / 删命令也读它）：这里只把「无操作 / 跟随」
    //  滤掉 —— 它们不弹执行提示，没有图可画。去重交给 `Set`。
    //
    //  **用解析后的 token 而不是配置里的原字面量**：执行侧拿的是 `Action.parse(...)` 出来的
    //  那个对象（`action.token`），有些档位会在构造时归一（百分比夹到 0..100 等）。两边不一致
    //  就对不上文件名 —— 表现是「图标永远是通用那张」。
    val tokens =
        remember(config) {
            config
                .actionTokens()
                .mapNotNull { raw -> Action.parse(raw).takeIf { it.isBound }?.token }
                .toSet()
        }
    val libraryTokens =
        remember(commands) {
            commands
                .mapNotNull { c ->
                    c.name
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { Command.PREFIX + it }
                }.toSet()
        }
    //  多条命令的逐条提示按**每一步自己的动作**取图，与命令本身是不是已绑到键上无关。
    //  库里和草稿里的步骤都要预热；已由上面两路覆盖的 token 不重复导出。
    val stepTokens =
        remember(commands, draft) {
            buildSet {
                val sources = if (draft == null) commands else commands + draft
                for (command in sources) {
                    if (command.kind != CommandKind.SERIAL) continue
                    for (raw in command.steps) {
                        val action = Action.parse(raw)
                        if (action.isBound && !action.isBarePrefix) add(action.token)
                    }
                }
            }
        }
    val extraStepTokens = stepTokens.filterNot { it in tokens || it in libraryTokens }
    //  **正在编辑的那一条草稿**也要画一张：`测试命令` 跑的就是它（`runTest` 不回库里按名字查），
    //  而它可能刚把「以 Shizuku 执行」打开、还没保存 —— 图名里的执行身份取自草稿，与库里那份
    //  不同 ⇒ 不补这一张，测试时的胶囊照样落到包里那张通用图上。
    //
    //  草稿由调用方递进来：`draftCommand()` 在 `ui/screen/command` 那一档，`ui/model` 不认具体屏
    //  （分层图上 `ui.model` 在最底下，见 `tools/audit-coupling.py`）。
    val draftCmd = draft?.takeIf { it.hasContent && it.name.isNotBlank() }
    val draftToken = draftCmd?.let { Command.PREFIX + it.name.trim() }
    val draftIdentity = draftCmd?.let { actionIdentityOfDraft(it) }
    //  冷加载时按帧分批挂：每个 token 都要在组合期建一个 vector painter，一次铺开几十上百张
    //  会让首帧明显卡一下；分批后每帧只建 4 个，图标仍在进入页面后很短的时间内备齐。
    val entries =
        remember(tokens, libraryTokens, extraStepTokens, draftToken, draftCmd) {
            buildList {
                tokens.forEach { add(Triple("token:$it", it, null)) }
                //  命令库里的每一条：`测试命令` 直接跑库里那一条，不必先绑到某个键上。
                libraryTokens.forEach { add(Triple("library:$it", it, null)) }
                extraStepTokens.forEach { add(Triple("step:$it", it, null)) }
                if (draftToken != null) add(Triple("draft:$draftToken", draftToken, draftCmd))
            }
        }
    var visible by remember { mutableIntStateOf(0) }
    LaunchedEffect(entries) {
        visible = 0
        delay(120)
        while (visible < entries.size) {
            visible = (visible + 4).coerceAtMost(entries.size)
            delay(16)
        }
    }
    entries.take(visible).forEach { (entryKey, token, cmd) ->
        key(entryKey) { ActionIconExport(token, commands, cmd) }
    }
    //  已经不在配置里的那几张图顺手清掉：文件名由 token 决定，改过命令内容的旧 token 再也不会
    //  被用到，留着只是让共享目录只增不减。「要留的」与上面画的是同一份名单（含执行身份与草稿），
    //  否则刚补的那几张会被当成「不在配置里」清掉。
    LaunchedEffect(tokens, libraryTokens, extraStepTokens, draftToken, draftIdentity) {
        withContext(Dispatchers.IO) {
            val keep =
                buildSet {
                    tokens.forEach { add(FluidCard.actionNameOf(it, actionIdentity(it, commands))) }
                    libraryTokens.forEach { add(FluidCard.actionNameOf(it, actionIdentity(it, commands))) }
                    extraStepTokens.forEach { add(FluidCard.actionNameOf(it, actionIdentity(it, commands))) }
                    if (draftToken != null) add(FluidCard.actionNameOf(draftToken, draftIdentity.orEmpty()))
                }
            pruneActionIcons(ctx, keep)
        }
    }
}

/**
 * 一个 token 一张图 —— 每个 token 自己一份 `remember` / `LaunchedEffect`。
 *
 *  在调用点循环里直接 `rememberVectorPainter` 是不行的：列表长度变化会打乱 Compose 的槽位
 *  对应（`key(token)` 才把「第几个」换成「是哪一个」）。
 *
 * @param draft 传了就是「正在编辑的那一条草稿」（它的图标与身份都从草稿取，库里还查不到）：
 *   `测试命令` 跑的是草稿，胶囊的名字要按草稿那份算，否则会落到包里那张通用图上。
 */
@Composable
private fun SettingsPage.ActionIconExport(
    token: String,
    commands: List<Command>,
    draft: Command? = null,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val layout = LocalLayoutDirection.current
    //  有父格时用那一行自己的字形（与步骤行 / 绑定列表同一份取法）；草稿那条按它自己的
    //  类型 / 执行身份画（库里那条可能还是旧身份，画出来就是另一颗字形）。
    val painter =
        rememberVectorPainter(
            draft?.let { commandIcon(it.kind, it.steps.size, it.root, it.single, it.viaShizuku) }
                ?: actionCellIcon(ActionCatalog.actionOf(token), commands),
        )
    //  文件名带上执行身份：同一条命令在 sh / root / Shizuku 三档下是三张图。只按 token 命名时，
    //  改完开关那张旧图会一直留着（下面 `exportPng` 的「已经有就不重画」）—— 表现是
    //  「换成 Shizuku 了，胶囊还是井号」。
    val iconName = FluidCard.actionNameOf(token, draft?.let { actionIdentityOfDraft(it) } ?: actionIdentity(token, commands))
    LaunchedEffect(token, commands, iconName) {
        exportPng(ctx, painter, density, layout, iconName)
    }
}

/**
 * 这个 token 的图标名要带哪一档执行身份 —— 只有 `cmd:` 引用有身份（其余动作没有执行开关）。
 *
 *  与执行侧 `NoticeSpec.identity` 同一份口径（都走 [FluidCard.identityOf]）：两处不一致时，
 *  胶囊会去一个没人写过的文件名上找图，结果是通用那张。
 */
private fun actionIdentity(
    token: String,
    commands: List<Command>,
): String {
    if (!isCommandRef(token)) return ""
    val cmd = commands.firstOrNull { it.name == token.removePrefix(Command.PREFIX) } ?: return ""
    return actionIdentityOfDraft(cmd)
}

/** 一条命令自己的执行身份 —— 库里那条与草稿那条共用这一份（同一判据：Shizuku 优先）。 */
private fun actionIdentityOfDraft(cmd: Command): String = FluidCard.identityOf(cmd.root, cmd.viaShizuku)

/**
 * [exportPainter] 加一道「已经有了就不重画」。
 *
 *  查文件与画图都自己 `withContext(Dispatchers.IO)`：`LaunchedEffect` 恢复在主线程上，
 *  在这里裸着 stat 一次就是主线程 IO（`tools/audit-perf.py` 判据 1 会直接报出来）。
 */
private suspend fun exportPng(
    ctx: Context,
    painter: Painter,
    density: Density,
    layout: LayoutDirection,
    name: String,
): Boolean =
    withContext(Dispatchers.IO) {
        val file = File(File(ctx.filesDir, FluidCard.SHARE_DIR), name)
        if (file.isFile) return@withContext true
        exportPainter(ctx, painter, density, layout, name)
    }

/**
 * 删掉**已经不在配置里**的那几张动作图 —— 只认 [FluidCard.ACTION_PREFIX] 那一族。
 *
 *  `fluid:` 那一档（`okey-fluid-<id>.png`）**不碰**：它的名字来自用户在命令里点选的字形，
 *  与「配置里还有没有这个动作」无关。
 *
 *  跟着 `tokens` 的 `LaunchedEffect` 跑在 IO 上；删错一张的后果只是下一次进设置页重画一遍，
 *  所以这里不为「列目录失败」做任何补偿。
 */
private fun pruneActionIcons(
    ctx: Context,
    keep: Set<String>,
) {
    val dir = File(ctx.filesDir, FluidCard.SHARE_DIR)
    val stale =
        dir.listFiles { f ->
            f.isFile && f.name.startsWith(FluidCard.ACTION_PREFIX) && f.name !in keep
        } ?: return
    if (stale.isEmpty()) return
    var gone = 0
    for (f in stale) {
        if (f.delete()) gone++
    }
    if (gone > 0) XLog.d("动作图标：清掉 $gone 张已经不在配置里的旧图")
}
