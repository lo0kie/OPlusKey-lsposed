package com.lookie.opluskey.core.param

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三张设置项注册表的判据。
 *
 *  漏加一项的表现是「这一项永远存不进文件，运行时读到默认值」—— 编译期没有信号，
 *  所以 id 唯一性、出厂值落在区间内、空包与编码往返都交给这一组测试。
 */
class ParamsRegistryTest {
    private val registries =
        mapOf(
            "KeyParams" to KeyParams.ALL,
            "ComboParams" to ComboParams.ALL,
            "GlobalParams" to GlobalParams.ALL,
        )

    @Test
    fun `每张注册表的 id 唯一`() {
        registries.forEach { (name, specs) ->
            val duplicates = specs.groupBy { it.id }.filterValues { it.size > 1 }.keys
            assertTrue("$name 有重复 id：$duplicates", duplicates.isEmpty())
        }
    }

    @Test
    fun `每个整型项的出厂值都在区间内`() {
        registries.forEach { (name, specs) ->
            specs.filterIsInstance<IntParam>().forEach { spec ->
                assertTrue(
                    "$name.${spec.id} 的出厂值 ${spec.default} 不在 ${spec.range} 内",
                    spec.default in spec.range,
                )
            }
        }
    }

    @Test
    fun `空包读回每一项的出厂值`() {
        registries.forEach { (name, specs) ->
            specs.forEach { spec -> assertEmptyReadsDefault(name, spec) }
        }
    }

    @Test
    fun `全量编码之后的默认值仍能解码回出厂值`() {
        registries.forEach { (name, specs) ->
            specs.forEach { spec ->
                val raw = spec.encodeFrom(Params.EMPTY)
                assertEquals(
                    "$name.${spec.id} 的编码 / 解码不是同一个值",
                    spec.default,
                    Params.of(mapOf(spec.id to raw))[spec],
                )
            }
        }
    }

    private fun <T> assertEmptyReadsDefault(
        name: String,
        spec: Param<T>,
    ) {
        assertEquals("$name.${spec.id} 的默认值读错了", spec.default, Params.EMPTY[spec])
    }
}
