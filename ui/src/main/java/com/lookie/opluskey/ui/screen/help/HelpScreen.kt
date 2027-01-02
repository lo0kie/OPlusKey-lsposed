package com.lookie.opluskey.ui.screen.help

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lookie.opluskey.core.i18n.I18n
import com.lookie.opluskey.ui.SettingsPage
import com.lookie.opluskey.ui.chrome.PageScrollColumn
import com.lookie.opluskey.ui.chrome.currentHeaderHeight
import com.lookie.opluskey.ui.input.markdownToAnnotated
import com.lookie.opluskey.ui.kit.SECTION_TITLE_PAD_TOP
import com.lookie.opluskey.ui.model.page.CARD_CORNER
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid

/**
 * 「帮助」页 —— 从首页「关于」卡里版本下方的「帮助」行进来（唯一入口）。
 *
 *  正文目前是占位文档（`help_document`，按 Markdown 渲染），后续直接替换字典里的正文即可，
 *  页面排版不需要跟着改。
 */
@Composable
internal fun SettingsPage.HelpScreen(scrollBehavior: ScrollBehavior) {
    PageScrollColumn(scrollBehavior = scrollBehavior) {
        Spacer(Modifier.height(currentHeaderHeight(scrollBehavior) + SECTION_TITLE_PAD_TOP))
        val style = COUITheme.textStyles.bodyM
        val accent = COUITheme.colorScheme.primary
        val codeBackground = COUITheme.colorScheme.cardPressed
        val document = I18n.get("help_document")
        val body =
            remember(document, style, accent, codeBackground) {
                markdownToAnnotated(
                    markdown = document,
                    style = style,
                    accent = accent,
                    codeBackground = codeBackground,
                )
            }
        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = COUILayoutGrid.CardMarginHorizontal),
            cornerRadius = CARD_CORNER,
        ) {
            Text(
                text = body,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                style = style,
                color = COUITheme.colorScheme.labelSecondaryVariant,
            )
        }
    }
}
