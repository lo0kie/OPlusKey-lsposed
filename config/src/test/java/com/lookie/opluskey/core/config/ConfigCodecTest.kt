package com.lookie.opluskey.core.config

import com.lookie.opluskey.core.model.Action
import com.lookie.opluskey.core.model.CommandBehaviorKey
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.KeyConfig
import com.lookie.opluskey.core.model.KeyId
import com.lookie.opluskey.core.model.NoticeMode
import com.lookie.opluskey.core.model.defaultCommandBehavior
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 配置编解码的**跨版本**判据。
 *
 *  这一族最贵的一次事故就出在这里：`ConfigDto` 加一个字段、忘了抬 `ConfigCodec.VERSION`，
 *  于是「按当前 DTO 重新编码再算 md5」这一支拿新 DTO 去校旧文件 —— 每一份已有配置当场判
 *  「读不懂」，页面只读、注入侧不接管。编译期没有任何信号（`tools/audit-config-version.py`
 *  是事后闸），所以行为这一侧也得有一条。
 *
 *  判据：往返不丢东西 / 老版本不看 md5 / **更新的版本（装回旧包）同样不看 md5，但仍要键段完整** /
 *  当前版本改过正文就拒收。
 */
class ConfigCodecTest {
    private val versionLine = Regex("""["]version["]\s*:\s*\d+""")
    private val md5Line = Regex("""["]md5["]\s*:\s*["][^"]*["]""")

    private fun serialized(): String = ConfigCodec.serialize(Config.DEFAULT)

    @Test
    fun roundTripKeepsTheSameConfig() {
        val text = serialized()
        assertEquals("往返之后配置变了形", Config.DEFAULT, ConfigCodec.parseOrNull(text))
    }

    @Test
    fun roundTripKeepsCommandBehaviors() {
        val behavior =
            defaultCommandBehavior().copy(
                vibrate = true,
                vibrateOnNone = true,
                noticeMode = NoticeMode.FLUID,
                stepNotice = true,
                toastTemplate = "\$action",
            )
        val config =
            Config.DEFAULT.copy(
                commandBehaviors = mapOf(CommandBehaviorKey.custom("测试命令") to behavior),
            )

        assertEquals(config, ConfigCodec.parseOrNull(ConfigCodec.serialize(config)))
    }

    @Test
    fun canonicalIgnoresNestedMapOrder() {
        val dto = ConfigDto.from(Config.DEFAULT, ConfigCodec.VERSION, md5 = "")
        val shuffled =
            dto.copy(
                keys =
                    dto.keys.mapValues { (_, key) ->
                        key.copy(
                            actions =
                                key.actions
                                    .toMap()
                                    .entries
                                    .reversed()
                                    .associate { it.key to it.value },
                            params =
                                key.params
                                    .toMap()
                                    .entries
                                    .reversed()
                                    .associate { it.key to it.value },
                        )
                    },
                appNames =
                    dto.appNames
                        .toMap()
                        .entries
                        .reversed()
                        .associate { it.key to it.value },
                global =
                    dto.global.copy(
                        commonCommands =
                            listOf(
                                CommonCommandDto(token = "app:two", name = "二"),
                                CommonCommandDto(token = "app:one", name = "一"),
                            ),
                    ),
            )
        val canonical = ConfigCodec.canonicalForTest(dto)
        val baseWithCommands =
            canonical.copy(
                global = canonical.global.copy(commonCommands = shuffled.global.commonCommands.sortedBy { it.token }),
            )
        assertEquals(baseWithCommands, ConfigCodec.canonicalForTest(shuffled))
    }

    @Test
    fun canonicalIgnoresCommandBehaviorOrder() {
        val config =
            Config.DEFAULT.copy(
                commandBehaviors =
                    mapOf(
                        CommandBehaviorKey.custom("甲") to defaultCommandBehavior(),
                        CommandBehaviorKey.custom("乙") to defaultCommandBehavior().copy(vibrate = true),
                    ),
            )
        val dto = ConfigDto.from(config, ConfigCodec.VERSION, md5 = "")
        val reversed =
            dto.commandBehaviors.entries
                .reversed()
                .associate { it.key to it.value }

        assertEquals(
            ConfigCodec.canonicalForTest(dto),
            ConfigCodec.canonicalForTest(dto.copy(commandBehaviors = reversed)),
        )
    }

    @Test
    fun olderVersionIsReadWithoutTheMd5Check() {
        // 老文件重编码出来的 md5 必然对不上（DTO 变过），所以 version < VERSION 这一支**不校验**
        val text =
            serialized()
                .replace(versionLine, "\"version\": ${ConfigCodec.VERSION - 1}")
                .replace(md5Line, """"md5": "00000000000000000000000000000000"""")
        assertNotNull("老版本文件被 md5 拦掉了（那一支不该校验）", ConfigCodec.parseOrNull(text))
    }

    @Test
    fun newerVersionIsReadWithoutTheMd5Check() {
        // 装回旧包（降级）时遇到的文件：版本号比本版大，多出来的字段本版不认识、重编码时被丢掉，
        //  于是 md5 必然对不上。判成「读不懂」会让整条链断掉（页面只读、切换与新建全被拒、
        //  每份配置在列表里都显示成「读不出来」），所以这一支同样不校验 md5。
        val text =
            serialized()
                .replace(versionLine, "\"version\": ${ConfigCodec.VERSION + 1}")
                .replace(md5Line, """"md5": "00000000000000000000000000000000"""")
        assertNotNull("更新的版本写下的文件被 md5 拦掉了（那一支不该校验）", ConfigCodec.parseOrNull(text))
    }

    @Test
    fun newerVersionStillNeedsAWholeKeySection() {
        // 「不校验 md5」不等于「什么都收」：缺键段仍然算读不懂 —— 那一档拿默认值补等于静默抹掉绑定
        assertNull("更新的版本文件缺键段却仍然解析成功", ConfigCodec.parseOrNull(newerVersionWithoutKeys()))
    }

    /** 一份「更新的版本」的文件，`keys` 段被整段删掉（`md5` 那格保持原样 —— 这一支本来就不校验它）。 */
    private fun newerVersionWithoutKeys(): String {
        val root = Json.parseToJsonElement(serialized()).jsonObject
        val stripped =
            JsonObject(
                root.toMutableMap().apply {
                    put("version", JsonPrimitive(ConfigCodec.VERSION + 1))
                    remove("keys")
                },
            )
        return stripped.toString()
    }

    @Test
    fun currentVersionWithTamperedBodyIsRejected() {
        // 当前版本必须逐字节对上 md5：手改正文 / 加字段忘抬版本，都走这一支。
        //  md5 是「按当前 DTO 重新编码」算的，所以只有**改一个取值**才算改正文 ——
        //  改空白、改键序都会被重编码抹平（那是设计如此：md5 认的是语义，不是字节）。
        val text = serialized()
        val tampered = text.replace(Regex("""["]language["]\s*:\s*["]auto["]"""), """"language": "en"""")
        assertNotEquals("这一条测试自己没改到正文（线格式的字段名变了？）", text, tampered)
        assertNull("当前版本改过正文却仍然解析成功 —— md5 那一支没起作用", ConfigCodec.parseOrNull(tampered))
    }

    @Test
    fun `v99 and v100 new format keep a non-default binding`() {
        //  v99 / v100 已经是新格式（`actions` + `params`）。按 `< VERSION` 一律走 LegacyConfigDto
        //  会把它们读成「全默认」：解析成功、结构完整，绑定却静默消失。
        val plus =
            KeyConfig
                .defaultFor(KeyId.PLUS)
                .copy(single = Action.parse("flashlight"))
        val config = Config.DEFAULT.copy(keys = Config.DEFAULT.keys + (KeyId.PLUS to plus))
        val text = ConfigCodec.serialize(config)
        listOf(99, 100).forEach { version ->
            val loaded = ConfigCodec.parseOrNull(text.replace(versionLine, "\"version\": $version"))
            assertNotNull("v$version 的新格式文件被当成旧格式读丢了", loaded)
            assertEquals(
                "v$version 的文件读回来时绑定被静默丢掉",
                Action.parse("flashlight"),
                loaded!!.key(KeyId.PLUS).single,
            )
        }
    }

    @Test
    fun garbageIsRejected() {
        assertNull(ConfigCodec.parseOrNull(""))
        assertNull(ConfigCodec.parseOrNull("{"))
        assertNull(ConfigCodec.parseOrNull("null"))
    }
}
