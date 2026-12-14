package com.lookie.opluskey.core.judge

/**
 * 下一条派发的 `sent_at`：取当前时刻，但必须严格大于上一条。
 *
 * 宿主按 `(键, 手势)` 记 `sent_at`，`sent_at <= 上次` 一律当补发丢掉。同一种手势在同一毫秒里
 * 派发两条是真会发生的（双击为无操作时，抬手那一刻连发两条 `Click(1)`），所以同一毫秒的
 * 第二条必须 +1。
 */
fun nextDispatchTime(
    now: Long,
    last: Long,
): Long = if (now > last) now else last + 1
