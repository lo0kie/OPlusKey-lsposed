package com.lookie.opluskey.core.wire

/**
 * `:wire` 侧需要日志时的极小端口 —— 本模块不许认识 `:config` 的 `XLog`。
 *
 *  实现由 `:config` 的 `XLog` 在类初始化时装进来（见那边的 `init`）；未安装时按
 *  「没有日志」处理：发送失败仍返回 `false`、日志导出仍回空包，不多抛任何异常。
 *
 *  三个成员正好是 `:wire` 真正用到的那三样：判据级一行、日志缓冲切片、构建标识。
 */
interface WireLogSink {
    /** 判据级（`w`）一行。 */
    fun warn(
        message: String,
        error: Throwable?,
    )

    /** 本进程的日志环形缓冲（按行）。 */
    fun lines(): List<String>

    /** 本进程跑的是哪一次构建（`ModuleInfo.BUILD_ID`）。 */
    val buildId: String
}

/** [WireLogSink] 的唯一安装点；读侧只走下面这三个同名入口。 */
object WireLog {
    private val none =
        object : WireLogSink {
            override fun warn(
                message: String,
                error: Throwable?,
            ) = Unit

            override fun lines(): List<String> = emptyList()

            override val buildId: String = ""
        }

    @Volatile
    private var sink: WireLogSink = none

    /** 唯一写入口：由 `:config` 的 `XLog` 安装。 */
    fun install(sink: WireLogSink) {
        this.sink = sink
    }

    fun warn(
        message: String,
        error: Throwable? = null,
    ) = sink.warn(message, error)

    fun lines(): List<String> = sink.lines()

    val buildId: String get() = sink.buildId
}
