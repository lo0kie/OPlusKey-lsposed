package com.lookie.opluskey.core.intercept

// ROM 自己判出的「电源 + 音量」组合手势该不该让位给模块 —— 与 [KeyClaim] 同一族（纯函数，
//  不碰状态、不读时钟、不调 Android API）。
//
//  这两句原先分别内联在 `inject/.../ScreenshotViaHelper.ChordGuard` 与 `KeyHooks.comboConsumed` 里，
//  改一个条件就得真机手按一轮才知道对不对，而且踩过同一个坑两次（见 `ChordPolicyTest`）。
//  把判据搬到这里之后，`contract` 的单测（CI 的 `gate`）直接钉住整张真值表。

/** 一次 ROM 组合手势（`KeyGestureController.handleKeyGesture`）的处置。 */
enum class RomChordVerdict {
    /** 原样交给 ROM —— 系统原生截图照常发生。 */
    PASS,

    /** 吞掉 ROM 的这次判定 —— 这一对键归模块。 */
    SWALLOW,
}

/**
 * 一颗键在「ROM 组合让不让位」这件事上的角色。
 *
 * @param enabled 这颗键开着接管（`ConfigChannel.enabledOf`，已含总闸）
 * @param comboOnly 「只参与组合」：不判单键手势
 * @param handedBack 场景命中整键交还：这一颗此刻归系统
 */
data class ChordKeyRole(
    val enabled: Boolean,
    val comboOnly: Boolean,
    val handedBack: Boolean,
)

/**
 * ROM 判出的这一对组合键，模块吞不吞它。
 *
 * 吞的两档：
 *  · [comboFormed]：模块自己的组合已经成立并覆盖这组键 —— ROM 再判一次就是一次按压两个动作；
 *  · 这组键里有一颗是模块自己接管单键的键（开着、不是「只参与组合」）—— 模块要派发它的手势。
 *
 * 不吞的两档：
 *  · 全是「只参与组合」的键，且此刻没有任何组合成立 —— 模块不介入，系统什么样就什么样；
 *  · 任一成员被场景整键交还 —— 这一颗此刻归系统（与「交还」口径一致）。
 */
fun romChordVerdict(
    comboFormed: Boolean,
    roles: List<ChordKeyRole>,
): RomChordVerdict {
    if (comboFormed) return RomChordVerdict.SWALLOW
    if (roles.any { it.handedBack }) return RomChordVerdict.PASS
    val owns = roles.any { it.enabled && !it.comboOnly }
    return if (owns) RomChordVerdict.SWALLOW else RomChordVerdict.PASS
}

/**
 * ROM 已经把某颗键标成「这次组合已消费」（`KeyCombinationManager.isKeyConsumed`）之后，
 * 模块要不要维持这一位。
 *
 * 维持 ⇒ 系统跳过这颗键的原生处理；不维持 ⇒ 交回系统按单键处理。
 * 只有「模块自己的组合成立并覆盖这颗键」才维持；其余一律交回 —— 音量键于是走原生的音量减。
 * 电源键不归这里管：它由侧键判定器接住，ROM 的消费位对它没有意义。
 */
fun keepRomConsumed(
    original: Boolean,
    isVolumeKey: Boolean,
    comboFormed: Boolean,
): Boolean =
    when {
        !original -> false
        !isVolumeKey -> true
        else -> comboFormed
    }
