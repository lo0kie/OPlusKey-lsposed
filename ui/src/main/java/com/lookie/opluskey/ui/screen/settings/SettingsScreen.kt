package com.lookie.opluskey.ui.screen.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.screen.about.AppearanceConfigContent
import io.github.suqi8.coui.kmp.basic.ScrollBehavior

/**
 * 「设置」一级页 —— 底栏第四个 tab。
 *
 *  「更多选项」不再单占一页：外观与配置直接平铺在这里；整体状态与「关于」在首页，
 *  按键设置在按键列表页顶栏，捐赠打赏在首页。
 */
@Composable
internal fun SettingsPage.SettingsScreen(scrollBehavior: ScrollBehavior) {
    PageScrollColumn(scrollBehavior = scrollBehavior) {
        Spacer(Modifier.height(currentHeaderHeight(scrollBehavior)))
        // 第一段是带小标题的卡（`SectionTitle` 自带 16dp 上边距），这里不再补 `Spacer`。
        AppearanceConfigContent()
    }
}
