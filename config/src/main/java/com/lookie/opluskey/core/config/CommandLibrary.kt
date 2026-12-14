package com.lookie.opluskey.core.config

import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.model.ComboKey
import com.lookie.opluskey.core.model.Command
import com.lookie.opluskey.core.model.CommandKind
import com.lookie.opluskey.core.model.Config
import com.lookie.opluskey.core.model.KeyId
import com.lookie.opluskey.core.model.isSerialCommand
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.Locale

/**
 * 自定义命令库的读写：JSON 编解码（kotlinx.serialization）加文件 IO。
 * 磁盘上正文之外套了一层外皮（[FileObfuscation]），[loadState] / [save] 负责剥与包。
 */
object CommandLibrary {
    /** 当前格式版本，解析时不做版本兼容，只写进文件备查。 */
    const val VERSION = 1

    /**
     * 预设命令补齐到第几版 —— 写进命令库文件的 `seed` 位，只增不减。
     *
     *  用户删掉某条预设之后，这个标记保证它不会被下一次进设置页又补回来；以后要再加预设就抬这一位。
     *  与 [VERSION] 分开：格式版本会因为别的字段变，不能拿来当「补过没有」的判据。
     *
     *  3 = 按预设的默认开态（微信两条开 root、支付宝两条不开）修正已有命令的 root 位；
     *  2 = 命令与「常用命令」清单里的引用一起补；1 是只补命令的旧标记。
     */
    const val SEED_VERSION = 3

    /**
     * 读命令库的结果 —— 与 [ConfigStore.Load] **同一条口径**：「读不懂」必须与「空」分两态。
     *
     *  为什么这条纪律在命令库上更要紧：界面把空表当真相之后，用户**随便改一条命令**就会
     *  把这份空表写回盘（[save]），那份读不懂的文件被彻底覆盖 —— 用户的命令就这么没了。
     *  主配置那边靠这三态 + `configReadOnly` 挡住同一件事，命令库原来没有，只有个空表兜底。
     */
    sealed interface Load {
        /**
         * 读到了（可能是空表 —— 用户确实一条都没建）。
         *
         * @param seed 文件里记的「预设已补齐到第几版」；老文件没有这一位，按 0 算
         */
        data class Ok(
            val commands: List<Command>,
            val seed: Int = 0,
        ) : Load

        /** 文件不存在（首装 / 刚清过数据）—— 空表就是真相，可以写回。 */
        data object Absent : Load

        /** 文件在、但读不懂（外皮解不开 / 被截断 / 解析失败）—— **不许**把它当空表写回。 */
        data object Unreadable : Load
    }

    // 这一张表是**命令库自己那份文件**的格式（`opluskey_commands.conf`），与主配置的
    //  `core/model/ConfigFields` 各管一份文件。三个 `"version"` 与两个 `"commands"` 是
    //  **同字面量不同义**（命令库版本 / 主配置版本 / 导出信封版本各一个），所以常量名带上前缀
    //  区分 —— 别把它们并成一个：它们的版本号各涨各的。
    private const val KEY_LIBRARY_COMMANDS = "commands"

    /** 「预设命令已补齐到第几版」—— 与 `commands` 同一层，缺键按 0。 */
    private const val KEY_LIBRARY_SEED = "seed"

    /** 清洗命令名：去掉换行（换行会撑开列表行），掐掉首尾空白。存库 / 比对用。 */
    fun sanitizeName(raw: String): String = sanitizeNameInput(raw).trim()

    /**
     * 输入侧清洗：只把换行换成空格，**不 trim** —— 名称框边输边调它，
     * 掐掉首尾空白的话空格就打不进去（打一个被吃一个）。
     */
    fun sanitizeNameInput(raw: String): String =
        raw
            .map { if (it == '\n' || it == '\r') ' ' else it }
            .joinToString("")

    /**
     * 唯一的编解码器 —— 写与读必须用同一份配置，否则「自己写的文件自己读不出来」。
     *
     * `encodeDefaults = true`：`commands` 那一段即使是空表也要写出来 —— [parseOrNull] 把
     * 「没有 commands 这一段」判成读不懂，省略它就等于让「空命令库」变成「文件坏了」。
     */
    private val json =
        Json {
            prettyPrint = true
            prettyPrintIndent = "  "
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

    /**
     * 取 `commands` 那一段的原始元素；不是合法 JSON / 没有这一段 ⇒ `null`。
     *
     * 先拿元素、再逐条解码，而不是整份 `decodeFromString`：命令库的纪律是**坏一条只丢一条**
     * （见 [parse] 的 KDoc），整份解码会让一条手改坏的条目带走整个命令库。
     */
    private fun libraryRoot(text: String): JsonObject? = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()

    private fun commandElements(text: String): JsonArray? =
        runCatching { libraryRoot(text)?.get(KEY_LIBRARY_COMMANDS)?.jsonArray }.getOrNull()

    /** 解一条命令；类型不对 / 认不出 → `null`（调用方决定是跳过还是整份判坏）。 */
    private fun decodeCommand(e: JsonElement): Command? = runCatching { toCommand(json.decodeFromJsonElement<CommandDto>(e)) }.getOrNull()

    /**
     * 线格式 → 领域模型；名字为空 / 类型认不出都返回 `null`（跳过它）。
     *
     * 认不出的类型（版本比我们新）**跳过这一条**，不要降级成单条：串行命令的 `steps` /
     * `stepDelayMs` 与 `single` 是两个字段，降级后只读 `single` ⇒ 那些步骤当场被掏空，
     * 而用户下一次保存会把这条空单条**固化**进文件（静默丢数据）。
     */
    private fun toCommand(dto: CommandDto): Command? {
        val name = sanitizeName(dto.name)
        if (name.isEmpty()) return null
        val kind = CommandKind.fromId(dto.kind)
        if (kind == null) {
            XLog.w("命令库：有一条的类型认不出（已跳过）：$name（kind=${dto.kind}）")
            return null
        }
        //  **必须一个类型一个分支**：这里是「不是 SERIAL 就当 SINGLE」的话，以后再加一档就会
        //  被静默读成单条，而用户下一次保存就把它固化进文件。
        return when (kind) {
            CommandKind.SINGLE -> {
                Command(
                    name = name,
                    kind = CommandKind.SINGLE,
                    single = dto.single,
                    root = dto.root,
                    viaShizuku = dto.viaShizuku,
                    showOutput = dto.showOutput || legacyOutputOn(dto.output),
                )
            }

            CommandKind.SERIAL -> {
                Command(
                    name = name,
                    kind = CommandKind.SERIAL,
                    steps = dto.steps.map { it?.trim().orEmpty() }.filter { it.isNotEmpty() },
                    stepDelayMs = dto.stepDelayMs.coerceIn(Command.MIN_STEP_DELAY_MS, Command.MAX_STEP_DELAY_MS),
                    parallel = dto.parallel,
                    root = dto.root,
                    viaShizuku = dto.viaShizuku,
                    showOutput = dto.showOutput || legacyOutputOn(dto.output),
                )
            }
        }
    }

    /**
     * 老文件里那一格 `output`（`none` / `toast` / `notify` / `fluid`）→ 这一版的布尔。
     *
     *  只认「当时确实显示过」：`none` 与缺键都算关。认不出的字面量按关处理 —— 那是手改坏的值，
     *  当开会让一条从没配过的命令突然开始念输出。
     */
    private fun legacyOutputOn(id: String): Boolean {
        val text = id.trim().lowercase(Locale.ROOT)
        return text.isNotEmpty() && text != "none"
    }

    /** 解析命令库文本，读不懂的条目跳过，绝不抛异常。 */
    fun parse(
        text: String,
        slot: String = ConfigStore.SLOT_COMMANDS,
    ): List<Command> =
        try {
            val arr = commandElements(text) ?: return emptyList()
            // 名字是主键：同一名字出现多次时**后写的覆盖先写的**
            //  —— 必须显式这么写：`distinctBy { it.name }` 留的是**第一个**，与上面这句话相反。
            val byName = LinkedHashMap<String, Command>()
            //  丢掉的条目要留一笔账（名字为空 / 结构解不开都由 [decodeCommand] 判成 `null`）：
            //  它们会连同绑定一起消失，而用户只会看到「那条命令不见了」。聚合计数、只带序号 ——
            //  一条坏文件里可能有几十条，逐条打会把判据行冲掉。
            val dropped = ArrayList<Int>()
            for ((index, e) in arr.withIndex()) {
                val cmd = decodeCommand(e)
                if (cmd == null) {
                    dropped += index
                    continue
                }
                byName[cmd.name] = cmd
            }
            if (dropped.isNotEmpty()) {
                val listed = dropped.take(MAX_LISTED_DROPS).joinToString()
                val more = if (dropped.size > MAX_LISTED_DROPS) " 等" else ""
                XLog.w("命令库（$slot）：${dropped.size} 条认不出（序号 $listed$more，从 0 起），已跳过")
            }
            byName.values.toList()
        } catch (e: Throwable) {
            XLog.w("命令库解析失败（按空表处理）：${e.message}")
            emptyList()
        }

    /** 一行聚合日志里最多列几个序号（其余只报总数，见 [parse]）。 */
    private const val MAX_LISTED_DROPS = 10

    /**
     * [parse] 的「分得清读不懂」版：**结构认不出**就返回 `null`，认得出就返回列表
     * —— **空表是合法结果**（命令库本来就是空的，那是用户的真实状态）。
     *
     * 与 [parse] 的差别有两处，都是给「导入配置」那一路用的（它必须**整份**过关才落盘）：
     *  · 没有 `commands` 数组 ⇒ `null`（[parse] 会当成空表）；
     *  · **有一条命令认不出 ⇒ `null`**（[parse] 是跳过那一条）。
     * 把「读不懂」当成「空表」再拿去覆盖用户的命令库，等于把用户的命令全删了。
     *
     * 注意：不要拿它替换 [parse]：文件加载那一路要的是「坏一条只丢一条」，
     * 一条手改坏的条目不该让整个命令库消失。
     */
    fun parseOrNull(
        text: String,
        slot: String = ConfigStore.SLOT_COMMANDS,
    ): List<Command>? {
        val arr = commandElements(text) ?: return null
        //  「类型认不出」是**已知形态**（老文件里的 `branch`、或比我们新的版本写进来的类型），
        //  跳过那一条、其余照常导入；真坏（名字空 / 结构不对）才整份判坏 ——
        //  否则用户拿着旧备份升级后就再也导不进来（报「未知的配置格式」）。
        val broken = arr.any { e -> decodeCommand(e) == null && !isUnknownKind(e) }
        if (broken) return null
        val parsed = parse(text, slot)
        //  **有元素、却一条都没剩下 ⇒ 读不懂**：全是「未知 kind」时 `broken` 上面那道判不出来，
        //  交出去就是一张空表 —— 导入那一路会把它当成功落盘，用户的命令库被清空。
        //  与 [parseState] 里那条护栏同一条判据（那一处是「读盘时按 Unreadable」）。
        if (arr.isNotEmpty() && parsed.isEmpty()) {
            XLog.w("导入命令库：${arr.size} 条一条都认不出 ⇒ 按读不懂处理（不拿空表覆盖）")
            return null
        }
        return parsed
    }

    /** 这一条是不是「名字读得出来、只是类型认不出」—— 与「真坏」分开，见 [parseOrNull]。 */
    private fun isUnknownKind(e: JsonElement): Boolean =
        runCatching {
            val dto = json.decodeFromJsonElement<CommandDto>(e)
            sanitizeName(dto.name).isNotEmpty() && CommandKind.fromId(dto.kind) == null
        }.getOrDefault(false)

    /**
     * 序列化成命令库文本，缩进两格、末尾一个换行（与老格式一致）。
     *
     *  写出的 `seed` 一律是 [SEED_VERSION]：任何一次落盘都表示「这一份已经看过预设」——
     *  导入 / 新建配置写进来的空库因此不会被下一次进设置页补上那几条。
     */
    fun serialize(commands: List<Command>): String =
        json.encodeToString(CommandLibraryDto(VERSION, commands.map { CommandDto.of(it) }, SEED_VERSION)) + "\n"

    /**
     * 读命令库（三态）。文件不存在 ⇒ [Load.Absent]；**文件在却读不出来**（权限 / IO）/ 外皮解不开 /
     * 被截断 / 解析抛异常 ⇒ [Load.Unreadable]（**不是**空表）；正常 ⇒ [Load.Ok]。全程不抛。
     *
     * 「文件真不在」与「文件在但没权限」的分辨（`FileNotFoundException` 的两种来路）、
     * 只剩 `.bak` 时的还原、BOM 剥离，全在 [ModuleFiles.read]——那里是全项目唯一一处，
     * 读配置 / 读界面状态走的是同一条判据。
     */
    fun loadState(): Load =
        try {
            when (val r = ConfigStore.files().read(ConfigStore.SLOT_COMMANDS)) {
                ModuleFiles.Load.Absent -> {
                    XLog.d("读命令库：主文件与 .bak 都不在，按没有命令处理")
                    Load.Absent
                }

                ModuleFiles.Load.Unreadable -> {
                    // 判据级（用 w）：命令库读不出来会让下一次保存被拒，用户看到的是「存不了」。
                    //  [ModuleFiles.read] 那边只有一句 d（它在按键路径上，w 会刷屏），
                    //  这一层知道「是命令库这一份」，说清楚是谁读不懂。
                    XLog.w("读命令库失败（文件在但读不出来）⇒ 按读不懂处理")
                    val previous = ConfigStore.files().readPrevious(ConfigStore.SLOT_COMMANDS)
                    if (previous != null) {
                        val unwrapped = FileObfuscation.unwrap(FileObfuscation.MAGIC_RUNTIME, previous)
                        val restored = unwrapped?.let(::parseState)
                        if (restored is Load.Ok) {
                            XLog.w("读命令库：主文件读不懂，已从 .prev 恢复 ${restored.commands.size} 条命令")
                            return restored
                        }
                    }
                    Load.Unreadable
                }

                is ModuleFiles.Load.Ok -> {
                    // 剥外皮（[FileObfuscation]）：首行不是魔数、或正文解不开，都算「读不懂」——
                    //  同一个判据、不抛。不做旧格式兼容（见 `FileObfuscation` 的类注释）。
                    val text = FileObfuscation.unwrap(FileObfuscation.MAGIC_RUNTIME, r.text)
                    if (text == null) {
                        XLog.w("读命令库：外皮解不开（文件可能被截断）⇒ 按读不懂处理")
                        val previous = ConfigStore.files().readPrevious(ConfigStore.SLOT_COMMANDS)
                        val restored =
                            previous
                                ?.let { FileObfuscation.unwrap(FileObfuscation.MAGIC_RUNTIME, it) }
                                ?.let(::parseState)
                        if (restored is Load.Ok) {
                            XLog.w("读命令库：主文件外皮坏了，已从 .prev 恢复 ${restored.commands.size} 条命令")
                            return restored
                        }
                        Load.Unreadable
                    } else {
                        // 解析这一层也分「读得懂」与「读不懂」：`parse` 兜底成空表，但外皮剥开了、
                        //  正文却不是合法 JSON，那同样是「文件坏了」而不是「用户没有命令」。
                        parseState(text)
                    }
                }
            }
        } catch (e: Throwable) {
            XLog.w("读命令库失败（按读不懂处理）：${e.message}")
            Load.Unreadable
        }

    private fun parseState(text: String): Load {
        val root = libraryRoot(text)
        val elements =
            runCatching { root?.get(KEY_LIBRARY_COMMANDS)?.jsonArray }.getOrNull() ?: run {
                // 外皮剥开了、正文却不是合法 JSON，或正文里没有那一段 ⇒ 文件坏了，不是「用户没有命令」
                XLog.w("读命令库：正文不是合法 JSON 或没有 $KEY_LIBRARY_COMMANDS 这一段 ⇒ 按读不懂处理")
                return Load.Unreadable
            }
        val seed = (root?.get(KEY_LIBRARY_SEED) as? JsonPrimitive)?.intOrNull ?: 0
        val commands = parse(text)
        // 「有元素、但一条都认不出」不是空表：那是整份格式变了解析不了。当 Ok(empty) 交出去，
        //  界面下一次保存就会把这张空表写回、把用户的命令全删掉。
        if (elements.isNotEmpty() && commands.isEmpty()) {
            XLog.w("读命令库：${elements.size} 条一条都认不出 ⇒ 按读不懂处理（不拿空表覆盖）")
            return Load.Unreadable
        }
        return Load.Ok(commands, seed)
    }

    /**
     * 带缓存的读，给执行侧用：按键每次都要展开 `cmd:` 动作，不能每次读盘。
     *
     * 缓存按**文件指纹**命中（修改时间 + 长度 + inode，见 [Cached]），与 [ConfigStore.load]
     * 同口径 —— 也**必须**同口径：这是同一个场景（写方 `:ui` 进程、读方宿主主进程）的同一份判据，
     * 两处各写一份就会演进成两版，漏掉 inode 那一版会在「等长 + 同秒改写」时把陈值当命中。
     *
     * 为什么不按「距上次读过了多久」算：写方清缓存清不到读方 —— 若只按「未满一秒」判命中，
     * 「改完命令库立刻按键」会在那一秒里读到上一版。指纹比对让「文件一被写、下一次读立刻重解析」
     * 这条语义成立。本进程自己的写盘（[save]）另外主动失效。
     */
    fun loadCached(): List<Command> {
        val stamp = fileStamp(ConfigStore.commandFile())
        cache?.let { if (it.stamp.sameAs(stamp)) return it.commands }
        //  **只缓存 Load.Ok**：读不懂（半截文件 / IO 抖动）塌成的空表一旦按指纹记下来，
        //  指纹不变就一直命中 —— 一次抖动被记成「命令库为空」，要等到下次写盘才恢复。
        val state = loadState()
        return if (state is Load.Ok) {
            cache = Cached(stamp, state.commands)
            state.commands
        } else {
            cache = null
            emptyList()
        }
    }

    /**
     * 写命令库；失败只记日志。必须走 [ModuleFiles.write]（`AtomicFile` 原子写，见那边的说明）：
     * 写方是设置页 `:ui` 进程、读方是宿主主进程（`host/action/CustomCommandRunner` 按键时现读），
     * 同 uid 不同进程 —— 直接 `writeText`（先截断再写）撞上读方就会读到半截 JSON，那一下
     * 按键的所有 `cmd:` 都报「命令库里没有」；写盘中途抛异常更会把命令库永久留在坏文件上。
     */
    fun save(commands: List<Command>): Boolean {
        //  **现在这份读得懂才留 `.prev`** —— 与 `ConfigStore.write` 同一口径：读不懂（外皮 / 截断 /
        //  解析失败）时那份快照往往是唯一还能救的副本，把它换成坏内容等于当场把退路毁掉。
        //  判据用 [loadState] 的三态（不是 `read()`）：外皮坏了、正文不是合法 JSON 时，
        //  文件层照样给 `Ok`，只有走完整解码链才判得出「读不懂」。
        if (loadState() is Load.Ok) snapshotModuleFile(ConfigStore.commandFile())
        val ok =
            ConfigStore.files().write(
                ConfigStore.SLOT_COMMANDS,
                // 与主配置同一层外皮（[FileObfuscation]）
                FileObfuscation.wrap(FileObfuscation.MAGIC_RUNTIME, serialize(commands)),
                openReadable = ConfigStore.OPEN_READABLE_COMMANDS,
            )
        cache = null
        if (!ok) return false
        //  刚写下去的这一份就是盘上的全部内容 ⇒ 按新文件的指纹直接记进缓存。写完立刻要读它两位
        //  （广播 payload 的 `longIsSerial`、页面那份本地指纹）否则会在调用线程上把整份文件
        //  重读并重解析一遍 —— 那两条路都在主线程上。指纹取不到（inode 0）时不记，下一次读照旧走盘。
        val stamp = fileStamp(ConfigStore.commandFile())
        if (stamp.inode != 0L) cache = Cached(stamp, commands)
        return true
    }

    /**
     * 执行侧的缓存：上一次读的结果与它对应的文件指纹。
     *
     *  指纹本身是 [FileStamp]（修改时间 + 长度 + inode，分着比、不合成一个数）：
     *  与 [ConfigStore] 是**同一个场景** —— 写方是设置页 `:ui` 进程、读方是宿主主进程，
     *  **写方清缓存清不到读方**，读方只能靠指纹自己发现「文件换了」。
     *  若新内容**长度恰好相同**、又落在同一个 mtime 粒度内，只看（修改时间, 长度）就会把陈值
     *  当命中，于是宿主永久读旧表 —— 而日志完全自洽，看不出问题。
     *  写盘走的是 `AtomicFile`（同目录改名换文件）（[ModuleFiles.write]），目标文件因此每次都是
     *  **新 inode**，inode 必变，能天然区分出每一次写。
     *
     *  指纹的取法与判定统一在 [fileStamp] / [FileStamp.sameAs] 一处：这两份指纹各自实现过一次，
     *  结果是其中一份没跟上 inode。
     */
    private class Cached(
        val stamp: FileStamp,
        val commands: List<Command>,
    )

    @Volatile
    private var cache: Cached? = null

    /**
     * 广播发送侧要的那一位：[config] 的长按动作是不是「多条命令」。
     *
     *  合在这里是为了**把读盘这一步留在 `core/config`** —— [isSerialCommand] 那条规则本身是纯的
     *  （在 `core/model`），而「读命令库」只有落盘包会做；广播构造器因此不必认识本包，
     *  注入侧那条「不许碰 `core/config`」的编译期保证才成立（见 `docs/architecture/decoupling.md` 动作 3）。
     */
    fun longIsSerial(
        config: Config,
        key: KeyId,
    ): Boolean = isSerialCommand(loadCached(), config.key(key).long.token)

    /**
     * 与 [longIsSerial] 同一条，问的是**「单击后长按」那一档**绑的动作。
     *
     *  分开两支而不是加个参数：两个动作在配置里是两个槽位，读的人一眼能看出问的是哪一档。
     */
    fun clickThenLongIsSerial(
        config: Config,
        key: KeyId,
    ): Boolean = isSerialCommand(loadCached(), config.key(key).clickThenLong.token)

    /**
     * 与上面两支同一条，问的是**组合键的成员「单击后长按」**那一档绑的动作。
     *
     *  组合的动作挂在 `ComboKey` 上，不在这颗键的 `KeyConfig` 里 —— 所以这一支按组合取，
     *  不像前两支那样要一份 `Config`（[ComboKey] 自己就带着那个动作）。
     */
    fun memberChainIsSerial(combo: ComboKey): Boolean = isSerialCommand(loadCached(), combo.memberClickThenLong.token)
}

/**
 * 命令库文件的**线格式模型**（`@Serializable`）。
 *
 * 与 `ConfigDto` 同一套理由：线格式要稳定（用户机器上的文件），领域模型会跟着功能演进，
 * 两者合一的话，以后往 `Command` 加字段就等于改文件格式。
 *
 * 每个字段都有默认值 ⇒ 缺字段不再是「静默变成某个合法但错误的值」（`org.json` 的
 * `optString` 会把 `null` 字面量读成字符串 `"null"`），而是走这里的默认值；类型不对则
 * 解析失败，由上层决定是「跳过这一条」还是「整份读不懂」。
 *
 * `steps` 的元素类型是 `String?`：手改文件时写成 `["a", null, "b"]` 很常见，原来那版把 null
 * 当空串丢掉；用可空类型接住它，而不是让整条命令解析失败。
 */
@Serializable
internal data class CommandLibraryDto(
    val version: Int = 0,
    val commands: List<CommandDto> = emptyList(),
    /**
     * 预设命令补齐到第几版（见 `CommandLibrary.SEED_VERSION`）。老文件缺键 ⇒ 0 ⇒ 下次进设置页补一次。
     * 每次落盘都写成当前版本：导入 / 新建的空库因此不会被补预设。
     */
    val seed: Int = 0,
)

/**
 * 一条命令。`kind` 取 `CommandKind.id`：单条用 `single`，多条用 `steps` + `stepDelayMs`。
 *
 *  条件执行**不在这里** —— 它是叠在按键绑定之上的一张顺序表（`KeyConfig.rules`），不是命令。
 *  老文件里可能还留着 `kind: "branch"` 的条目，读的时候按「认不出的类型」跳过。
 */
@Serializable
internal data class CommandDto(
    val name: String = "",
    val kind: String = "",
    val single: String = "",
    val steps: List<String?> = emptyList(),
    val stepDelayMs: Int = Command.DEFAULT_STEP_DELAY_MS,
    /** 多条命令是否并行执行各步骤；缺键 ⇒ `false`（保持原来的顺序执行）。 */
    val parallel: Boolean = false,
    /**
     * 是否以 root 执行（`shell:` 那一族才用得上）。缺键走默认 `true` ——
     * 老文件里没有这一位，读出来就是「以 root 执行」那一档（只走 `su`，不降级到 `sh`）。
     */
    val root: Boolean = true,
    /** 是否经 Shizuku 执行（同上：只有 `shell:` 用得上，缺键 ⇒ 不走）。 */
    val viaShizuku: Boolean = false,
    /**
     * 执行时用命令的实际输出代替命令名（[Command.showOutput]）；缺键 ⇒ `false`。
     *
     *  落点不在这里：「在哪提示」归「执行时提示」那一套设置，这一位只决定念什么。
     */
    val showOutput: Boolean = false,
    /**
     * **老文件里**「返回结果显示到哪」（`none` / `toast` / `notify` / `fluid`）—— 只读迁移用。
     *
     *  这一版之后落点归「执行时提示」，那四档只剩一个信息：这条命令**显示过**输出。
     *  读的时候非空且不是 `none` 就折成 [showOutput]（见 [CommandLibrary.toCommand]）；
     *  写侧恒为空串 —— 它会以 `"output": ""` 留在文件里（`encodeDefaults = true` 的口径），
     *  那是这份 DTO 的一格，不是还在用的配置。
     */
    val output: String = "",
) {
    companion object {
        fun of(c: Command): CommandDto =
            CommandDto(
                name = c.name,
                kind = c.kind.id,
                single = c.single,
                steps = c.steps,
                stepDelayMs = c.stepDelayMs,
                parallel = c.parallel,
                root = c.root,
                viaShizuku = c.viaShizuku,
                showOutput = c.showOutput,
            )
    }
}
