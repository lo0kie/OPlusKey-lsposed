package com.lookie.opluskey.core.config

import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.ComboKey
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.GlobalConfig
import com.lookie.opluskey.core.model.KeyConfig
import com.lookie.opluskey.core.model.KeyId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * **v98 及更早的逐字段格式，读进来必须一分不差。**
 *
 *  这一条是这次改格式的兜底：新格式只有 `actions` + `params` 两层，老文件全靠
 *  [LegacyConfigDto] 那一份冻结副本还原。它一坏，用户机器上所有存量配置当场变默认
 *  （页面还照常打开、不报错），比任何别的回归都难查。
 *
 *  做法：拿一份冻结的 v98 JSON 文本，走正式的 `parseOrNull` 读回来，与等价领域模型逐字段比。
 *  夹具独立于 `LegacyConfigDto` 的代码，避免测试跟着被删掉的写侧实现一起失真。
 */
class LegacyMigrationTest {
    /** 每一族都放一个非出厂值：单键动作 / 后长按 / 多击 / 独立设置、组合的成员连击与窗口。 */
    private fun sample(): Config {
        val plus =
            KeyConfig
                .defaultFor(KeyId.PLUS)
                .copy(
                    single = Action.parse("flashlight"),
                    long = Action.parse("flashlight"),
                    longPressMs = 420,
                    clickThenLongOn = true,
                    clickThenLong = Action.parse("flashlight"),
                    clickThenLongPressMs = 380,
                    extraClicksOn = setOf(3),
                    extraClicks = mapOf(3 to Action.parse("flashlight")),
                    useOwnSettings = true,
                    vibrate = true,
                    vibrateStrength = 2,
                    toastTemplate = "开了 %s",
                    multiWaitMs = 0,
                )
        val combo =
            ComboKey(
                id = "cmb1",
                keys = listOf(KeyId.PLUS.id, "volup"),
            ).copy(
                mode = ComboKey.MODE_HOLD,
                single = Action.parse("flashlight"),
                memberClicks = mapOf(3 to Action.parse("flashlight")),
                memberClicksOn = setOf(3),
                memberClickThenLongPressMs = 300,
                holdWindowMs = 260,
            )
        return Config.DEFAULT.copy(
            keys = Config.DEFAULT.keys + (KeyId.PLUS to plus),
            global = GlobalConfig.DEFAULT.copy(multiWaitMs = 0, comboWaitPairMs = 350),
            combos = listOf(combo),
        )
    }

    @Test
    fun `v98 的逐字段格式读回来一分不差`() {
        val expected = sample()
        val read = ConfigCodec.parseOrNull(text)
        assertNotNull("v98 文件读不出来（Legacy 那条路断了）", read)
        assertEquals(expected, read)
    }

    /** 新格式往返：写出 → 读回 → 再写出，两段文本逐字相同（md5 与全量写两条口径一起验）。 */
    @Test
    fun `新格式往返之后的文本逐字相同`() {
        val first = ConfigCodec.serialize(sample())
        val read = ConfigCodec.parseOrNull(first)
        assertNotNull("新格式读不回来", read)
        assertEquals(first, ConfigCodec.serialize(read!!))
    }

    private val text =
        """
        {
          "version": 98,
          "global": {
            "multi_wait_ms": 0,
            "combo_wait_pair_ms": 350
          },
          "keys": {
            "plus": {
              "single": "flashlight",
              "long": "flashlight",
              "longPressMs": 420,
              "click_then_long_on": true,
              "click_then_long": "flashlight",
              "click_then_long_press_ms": 380,
              "extra_clicks": { "3": "flashlight" },
              "extra_clicks_on": [3],
              "useOwnSettings": true,
              "vibrate": true,
              "vibrateStrength": 2,
              "toastTemplate": "开了 %s",
              "multi_wait_ms": 0
            }
          },
          "combos": [
            {
              "id": "cmb1",
              "keys": ["plus", "volup"],
              "single": "flashlight",
              "member_clicks": { "3": "flashlight" },
              "member_clicks_on": [3],
              "member_click_then_long_press_ms": 300,
              "mode": 1,
              "holdWindowMs": 260
            }
          ]
        }
        """.trimIndent()
}
