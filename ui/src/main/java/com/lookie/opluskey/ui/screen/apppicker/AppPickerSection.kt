package com.lookie.opluskey.ui.screen.apppicker

import com.lookie.opluskey.core.model.appKeyOf
import com.lookie.opluskey.ui.model.target.LaunchableApp

/**
 * OEnhance 风格的分组键：拼音段 / 分类走同一把尺子，分组内保持原顺序。
 *
 *  与 `BuildSections` 同构：把「进页那一刻的选中快照」与其余项分开，
 *  其余项按 [LaunchableApp.sortKey] 的**首字母类别**分组，而不是把 200+ 行摊成一张长卡。
 *  分组本身只产出下标区间 —— 目标字符串、状态、行内容一律不动，列表仍按原有下标账滚动定位。
 */
internal data class AppPickerSection(
    val key: String,
    val title: String,
    val fromIndex: Int,
    val toIndex: Int,
)

/**
 * 把排序后的 [apps] 切成 [AppPickerSection]，快照里的选中项恒在第一组。
 *
 *  @param selectedKeys 分组置顶用的选中快照（进页 / 刷新时取，页里点选不重排）
 *  @param selectedTitle 第一组标题（由调用点按 single / multi 给 i18n 文案，不新增 Strings 键）
 *  @param sectionTitle 按首字母分组时那一组的标题生成函数（`{ it }` 即首字母本身）
 */
internal fun buildAppSections(
    apps: List<LaunchableApp>,
    selectedKeys: Set<String>,
    selectedTitle: String,
    sectionTitle: (String) -> String = { it },
): List<AppPickerSection> {
    if (apps.isEmpty()) return emptyList()
    val picked = ArrayList<LaunchableApp>()
    val rest = ArrayList<LaunchableApp>()
    apps.forEach { app ->
        if (appKeyOf(app.target) in selectedKeys) picked.add(app) else rest.add(app)
    }
    val result = ArrayList<AppPickerSection>()
    var index = 0
    if (picked.isNotEmpty()) {
        result.add(AppPickerSection("selected", selectedTitle, index, index + picked.size))
        index += picked.size
    }
    // 只按 sortKey 的首字符切组，连续同组不另起一张卡；用区间而不是复制列表，热路径零额外行分配
    var cursor = 0
    while (cursor < rest.size) {
        val groupKey = sectionKeyOf(rest[cursor].sortKey)
        var end = cursor + 1
        while (end < rest.size && sectionKeyOf(rest[end].sortKey) == groupKey) end++
        result.add(AppPickerSection(groupKey, sectionTitle(groupKey), index + cursor, index + end))
        cursor = end
    }
    return result
}

/** OEnhance 的 `AppPickerNameOrder.sectionKey` 口径：字母 / 数字 / 其余三段。 */
private fun sectionKeyOf(sortKey: String): String {
    val first = sortKey.firstOrNull()?.uppercaseChar() ?: return "#"
    return when {
        first in 'A'..'Z' -> first.toString()
        first in '0'..'9' -> "#"
        else -> "#"
    }
}
