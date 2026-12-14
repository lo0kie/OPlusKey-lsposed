package com.lookie.opluskey.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 场景块里条件的落位。
 *
 *  同一个种类的几条条件必须相邻（判定按「或」，界面上也要读成一件事）：新加的一条接在
 *  最后一条同类之后，没有同类才落到表尾。占位行选完种类后也要按这条规则归位，不能被
 *  当成「编辑已有的一条」留在末尾。
 */
class SceneConditionOrderTest {
    private val wifi = BranchCondition.of(ConditionKind.WIFI, "on")
    private val wifiOff = BranchCondition.of(ConditionKind.WIFI, "off")
    private val charging = BranchCondition.of(ConditionKind.CHARGING, "charging")
    private val screenOn = BranchCondition.of(ConditionKind.SCREEN, "on")
    private val screenOff = BranchCondition.of(ConditionKind.SCREEN, "off")
    private val screenLocked = BranchCondition.of(ConditionKind.SCREEN, "locked")

    @Test
    fun sameKindsStayAdjacentAcrossAdds() {
        var rule = SceneRule()
        for (condition in listOf(wifi, charging, screenOn, wifi, charging, screenOff)) {
            rule = rule.addingConditionAt(condition).first
        }
        assertEquals(
            listOf(wifi, wifi, charging, charging, screenOn, screenOff),
            rule.conditions,
        )
    }

    @Test
    fun newConditionGoesAfterTheLastSameKind() {
        val (rule, at) =
            SceneRule(conditions = listOf(charging, screenOn, screenOff, wifi))
                .addingConditionAt(screenLocked)
        assertEquals(listOf(charging, screenOn, screenOff, screenLocked, wifi), rule.conditions)
        assertEquals(3, at)
    }

    @Test
    fun newConditionGoesToTheEndWhenNoSameKindExists() {
        val (rule, at) =
            SceneRule(conditions = listOf(charging, screenOn))
                .addingConditionAt(wifi)
        assertEquals(listOf(charging, screenOn, wifi), rule.conditions)
        assertEquals(2, at)
    }

    @Test
    fun pendingPlaceholderStillGoesToTheEnd() {
        val (rule, at) =
            SceneRule(conditions = listOf(wifi, charging))
                .addingConditionAt(BranchCondition(""))
        assertEquals(listOf(wifi, charging, BranchCondition("")), rule.conditions)
        assertEquals(2, at)
    }

    @Test
    fun pickingAKindForAPlaceholderMovesItIntoItsGroup() {
        val pending = BranchCondition("")
        val (rule, at) =
            SceneRule(conditions = listOf(charging, screenOn, wifi, pending))
                .placingCondition(3, screenOff)
        assertEquals(listOf(charging, screenOn, screenOff, wifi), rule.conditions)
        assertEquals(2, at)
    }

    @Test
    fun pickingAValueForAnUnusableRowAlsoMovesItIntoItsGroup() {
        val ringerVibrate = BranchCondition.of(ConditionKind.RINGER, "vibrate")
        val ringerPending = BranchCondition.of(ConditionKind.RINGER)
        val ringerSilent = BranchCondition.of(ConditionKind.RINGER, "silent")
        val (rule, at) =
            SceneRule(conditions = listOf(ringerVibrate, wifi, ringerPending))
                .placingCondition(2, ringerSilent)
        assertEquals(listOf(ringerVibrate, ringerSilent, wifi), rule.conditions)
        assertEquals(1, at)
    }

    @Test
    fun changingTheValueOfTheSameKindKeepsItsPosition() {
        val (rule, at) =
            SceneRule(conditions = listOf(wifi, charging))
                .placingCondition(0, wifiOff)
        assertEquals(listOf(wifiOff, charging), rule.conditions)
        assertEquals(0, at)
    }

    @Test
    fun changingTheKindMovesTheRowIntoItsGroup() {
        val (rule, at) =
            SceneRule(conditions = listOf(wifi, charging, screenOn, screenOff))
                .placingCondition(0, screenLocked)
        assertEquals(listOf(charging, screenOn, screenOff, screenLocked), rule.conditions)
        assertEquals(3, at)
    }

    @Test
    fun changingTheKindWithoutSameKindKeepsItsPosition() {
        val (rule, at) =
            SceneRule(conditions = listOf(wifi, charging))
                .placingCondition(0, screenOn)
        assertEquals(listOf(screenOn, charging), rule.conditions)
        assertEquals(0, at)
    }

    @Test
    fun missingSlotAppendsAndEmptyRuleTakesTheFirstCondition() {
        val (appended, appendedAt) =
            SceneRule(conditions = listOf(wifi))
                .placingCondition(-1, charging)
        assertEquals(listOf(wifi, charging), appended.conditions)
        assertEquals(1, appendedAt)

        val (first, firstAt) = SceneRule().placingCondition(0, wifi)
        assertEquals(listOf(wifi), first.conditions)
        assertEquals(0, firstAt)
    }
}
