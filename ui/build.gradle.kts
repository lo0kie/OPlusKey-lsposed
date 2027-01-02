import org.w3c.dom.Element
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.diffplug.spotless")
    id("dev.detekt")
}

android {
    namespace = "com.lookie.opluskey.ui"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig { minSdk = 33 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildTypes { create("releaseLog") }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        allWarningsAsErrors = true
        freeCompilerArgs.add("-Xjsr305=strict")
        freeCompilerArgs.add("-Xno-param-assertions")
    }
}

dependencies {
    api(project(":designsystem"))
    api(project(":core"))
    api(project(":command"))
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:2.3.0")
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:2.3.0")
    implementation("io.github.suqi8.coui.kmp:coui-blur-android:2.3.0")
    implementation("io.github.suqi8.coui.kmp:coui-nav-android:2.3.0")
    implementation("io.github.lyxnx.compose.ui:tabler-icons-android:3.52.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.savedstate:savedstate-ktx:1.5.0")
    implementation("androidx.navigationevent:navigationevent-compose:1.2.0")
    implementation("org.jetbrains:markdown:0.7.18")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation(project(":bridge-api"))
}

// —— Tabler 全集：只提交版本 / 地址 / 校验值和这套生成配置，下载物与生成源码都不入库 ——
//
//  Maven 上的 `tabler-icons-android` 3.52.0 落后于上游：3.55 才有的 `filled/zsh` 它没有。
//  这里直接拉官方的 `@tabler/icons` npm 包（全部 outline + filled SVG，不含文档 / 站点），
//  固定版本与 SHA-512；清掉 `ui/build/` 后会自动重新下载。
//
//  代码里写 `TablerUpstream.Filled.Zsh` / `TablerUpstream.Outline.Zsh` 即可，不需要逐个登记：
//  `generateTablerUpstream` 扫描 `ui/src/**/*.kt` 的引用，只为用到的图标生成 Kotlin。

val tablerUpstreamVersion = "3.60.0"
val tablerUpstreamUrl = "https://registry.npmjs.org/@tabler/icons/-/icons-3.60.0.tgz"
val tablerUpstreamIntegrity =
    "sha512-2oeGU2JMCYa8H4jBDmXYRywgKJokKq649wlYFK4M0u0yCYciPKNTujL8O+ENF/wIqviI3nECRvv9s5Yy7nrjhQ=="

/**
 * 下载并校验官方 Tabler 图标包，再把其中的 `package/icons/` 解到 [outputDir]。
 *
 *  整包校验通过才解包；解包或校验失败时清掉半成品目录，下一次构建不会把残片当成可用输入。
 */
abstract class SyncTablerUpstreamTask : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val integrity: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun sync() {
        val expected = integrity.get()
        val bytes = download(url.get())
        val actual = "sha512-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(bytes))
        if (actual != expected) {
            throw GradleException("Tabler ${version.get()} 校验失败：期望 $expected，实际 $actual")
        }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        try {
            extractIcons(bytes, out)
        } catch (error: Exception) {
            out.deleteRecursively()
            throw error
        }
    }

    private fun download(source: String): ByteArray =
        try {
            val connection = URI(source).toURL().openConnection()
            connection.connectTimeout = 30_000
            connection.readTimeout = 120_000
            connection.setRequestProperty("User-Agent", "oplus-key-build")
            connection.getInputStream().use { it.readBytes() }
        } catch (error: Exception) {
            throw GradleException("下载 Tabler 图标包失败：$source（${error.message}）", error)
        }

    private fun extractIcons(
        tgz: ByteArray,
        out: File,
    ) {
        val block = ByteArray(512)
        GZIPInputStream(tgz.inputStream()).use { gz ->
            while (readBlock(gz, block)) {
                if (block.all { it == 0.toByte() }) break
                val name = tarString(block, 0, 100)
                val prefix = tarString(block, 345, 155)
                val fullName = if (prefix.isEmpty()) name else "$prefix/$name"
                val size = tarSize(block)
                val type = block[156].toInt().toChar()
                val padded = ((size + 511) / 512) * 512
                val wanted = (type == '0' || type == '\u0000') && fullName.startsWith("package/icons/")
                if (wanted) {
                    if (size > 16 * 1024 * 1024) throw GradleException("Tabler 压缩包里有异常大的条目：$fullName")
                    val relative = fullName.removePrefix("package/")
                    val target = File(out, relative)
                    target.parentFile.mkdirs()
                    val content = ByteArray(size.toInt())
                    if (!readFully(gz, content)) throw GradleException("Tabler 压缩包数据截断：$fullName")
                    target.writeBytes(content)
                    val padding = (padded - size).toInt()
                    if (padding > 0) skipFully(gz, padding.toLong())
                } else {
                    skipFully(gz, padded)
                }
            }
        }
        if (!File(out, "icons/filled").isDirectory || !File(out, "icons/outline").isDirectory) {
            throw GradleException("Tabler 压缩包里缺少 icons/filled 或 icons/outline")
        }
    }

    private fun readBlock(
        input: InputStream,
        buffer: ByteArray,
    ): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) {
                if (offset == 0) return false
                throw GradleException("Tabler 压缩包截断：tar 头不完整")
            }
            offset += read
        }
        return true
    }

    private fun readFully(
        input: InputStream,
        buffer: ByteArray,
    ): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun skipFully(
        input: InputStream,
        count: Long,
    ) {
        var left = count
        val buffer = ByteArray(8192)
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (read < 0) throw GradleException("Tabler 压缩包数据截断")
            left -= read
        }
    }

    private fun tarString(
        block: ByteArray,
        offset: Int,
        length: Int,
    ): String {
        var end = offset
        val limit = offset + length
        while (end < limit && block[end] != 0.toByte()) end++
        return String(block, offset, end - offset, Charsets.UTF_8)
    }

    private fun tarSize(block: ByteArray): Long {
        val raw = tarString(block, 124, 12).trim()
        if (raw.isEmpty()) return 0
        return raw.toLongOrNull(8) ?: throw GradleException("Tabler 压缩包里的 tar 大小无法解析：$raw")
    }
}

/**
 * 扫描 `ui/src` 里的 `TablerUpstream.Filled.X` / `TablerUpstream.Outline.X` 引用，
 * 只为被引用的图标生成 Compose `ImageVector` 源码。
 *
 *  图标集是全集（4 位以上的图标名也能写）；这里只做名字映射与按引用裁剪。
 *  改名 / 删除引用后，生成文件下一次构建自动跟着变，不需要维护任何列表。
 */
abstract class GenerateTablerUpstreamTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val iconsDir: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val moduleDir: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val iconsRoot = iconsDir.get().asFile
        val available =
            mapOf(
                "Filled" to indexStyle(File(iconsRoot, "icons/filled")),
                "Outline" to indexStyle(File(iconsRoot, "icons/outline")),
            )
        val used = linkedMapOf("Filled" to sortedSetOf<String>(), "Outline" to sortedSetOf<String>())
        val wildcard = Regex("""(?<![A-Za-z0-9_])TablerUpstream\.(Filled|Outline)\.\*""")
        val reference = Regex("""(?<![A-Za-z0-9_])TablerUpstream\.(Filled|Outline)\.([A-Za-z0-9_]+)""")
        val root = File(moduleDir.get())
        sources.files.sortedBy { it.path }.forEach { file ->
            val relative = file.relativeTo(root).path.replace(File.separatorChar, '/')
            file.readLines().forEachIndexed { lineIndex, line ->
                if (wildcard.containsMatchIn(line)) {
                    throw GradleException(
                        "$relative:${lineIndex + 1}: 不支持 TablerUpstream 通配符导入，" +
                            "请直接写完整图标名（例如 TablerUpstream.Filled.Zsh）",
                    )
                }
                reference.findAll(line).forEach { match ->
                    val style = match.groupValues[1]
                    val name = match.groupValues[2]
                    if (available.getValue(style)[name] == null) {
                        throw GradleException("$relative:${lineIndex + 1}: 未知的 Tabler 图标 TablerUpstream.$style.$name")
                    }
                    used.getValue(style).add(name)
                }
            }
        }

        val rendered = mutableListOf<Pair<String, String>>()
        for (style in listOf("Filled", "Outline")) {
            for (name in used.getValue(style)) {
                val iconFile = available.getValue(style).getValue(name)
                rendered += "$style/$name" to renderIcon(style, name, iconFile)
            }
        }

        val imports = sortedSetOf<String>()
        if (rendered.isNotEmpty()) {
            imports += "androidx.compose.ui.graphics.vector.ImageVector"
            imports += "androidx.compose.ui.graphics.vector.PathParser"
            imports += "androidx.compose.ui.unit.dp"
            if (rendered.any { it.second.contains("SolidColor(") }) {
                imports += "androidx.compose.ui.graphics.Color"
                imports += "androidx.compose.ui.graphics.SolidColor"
            }
            if (rendered.any { it.second.contains("StrokeCap.") }) imports += "androidx.compose.ui.graphics.StrokeCap"
            if (rendered.any { it.second.contains("StrokeJoin.") }) imports += "androidx.compose.ui.graphics.StrokeJoin"
        }

        val text = StringBuilder()
        text.appendLine("package com.lookie.opluskey.ui.model.icon")
        text.appendLine()
        for (name in imports) text.appendLine("import $name")
        if (imports.isNotEmpty()) text.appendLine()
        text.appendLine("// 由 ui/build.gradle.kts 的 generateTablerUpstream 生成；不要手改，也不要入库。")
        text.appendLine("internal object TablerUpstream {")
        for (style in listOf("Filled", "Outline")) {
            val icons = rendered.filter { it.first.startsWith("$style/") }
            if (icons.isEmpty()) {
                text.appendLine("    internal object $style")
            } else {
                text.appendLine("    internal object $style {")
                icons.forEachIndexed { index, (_, code) ->
                    if (index > 0) text.appendLine()
                    text.append(code)
                }
                text.appendLine("    }")
            }
        }
        text.appendLine("}")

        val out = outputDir.get().asFile
        out.deleteRecursively()
        val target = File(out, "com/lookie/opluskey/ui/model/icon/TablerUpstream.kt")
        target.parentFile.mkdirs()
        target.writeText(text.toString(), Charsets.UTF_8)
    }

    private fun indexStyle(dir: File): Map<String, File> {
        val result = linkedMapOf<String, File>()
        val files =
            dir.listFiles { file -> file.isFile && file.name.endsWith(".svg") }
                ?: throw GradleException("Tabler 图标目录不存在：$dir")
        files.sortedBy { it.name }.forEach { file ->
            val base = file.name.removeSuffix(".svg")
            val name = pascalName(base)
            val previous = result.put(name, file)
            if (previous != null) {
                throw GradleException("Tabler 图标名冲突：$base 与 ${previous.name} 都映射到 $name")
            }
        }
        return result
    }

    private fun pascalName(base: String): String {
        val builder = StringBuilder()
        base.split('-').filter { it.isNotEmpty() }.forEach { part ->
            var uppercased = false
            part.forEach { char ->
                if (!uppercased && char.isLetter()) {
                    builder.append(char.uppercaseChar())
                    uppercased = true
                } else {
                    builder.append(char)
                }
            }
        }
        if (builder.firstOrNull()?.isDigit() == true) builder.insert(0, '_')
        return builder.toString()
    }

    private fun renderIcon(
        style: String,
        name: String,
        file: File,
    ): String {
        val paths = parseSvg(name, file)
        val builder = StringBuilder()
        builder.appendLine("        internal val $name: ImageVector by lazy {")
        builder.appendLine("            ImageVector.Builder(")
        builder.appendLine("                name = \"TablerUpstream.$style.$name\",")
        builder.appendLine("                defaultWidth = 24.dp,")
        builder.appendLine("                defaultHeight = 24.dp,")
        builder.appendLine("                viewportWidth = 24f,")
        builder.appendLine("                viewportHeight = 24f,")
        builder.appendLine("            ).apply {")
        paths.forEach { path ->
            builder.appendLine("                addPath(")
            builder.appendLine("                    pathData = PathParser().parsePathString(\"${escapeKotlin(path.d)}\").toNodes(),")
            if (path.fill) {
                builder.appendLine("                    fill = SolidColor(${colorExpression(path.opacity)}),")
            }
            if (path.stroke) {
                builder.appendLine("                    stroke = SolidColor(${colorExpression(path.opacity)}),")
                builder.appendLine("                    strokeLineWidth = ${formatFloat(path.strokeWidth)},")
                builder.appendLine("                    strokeLineCap = StrokeCap.${path.cap},")
                builder.appendLine("                    strokeLineJoin = StrokeJoin.${path.join},")
            }
            builder.appendLine("                )")
        }
        builder.appendLine("            }.build()")
        builder.appendLine("        }")
        return builder.toString()
    }

    private fun parseSvg(
        iconName: String,
        file: File,
    ): List<VectorPath> {
        val factory = DocumentBuilderFactory.newInstance()
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (error: Exception) {
            throw GradleException("初始化 SVG 解析器失败：${error.message}", error)
        }
        val root =
            try {
                factory.newDocumentBuilder().parse(file).documentElement
            } catch (error: Exception) {
                throw GradleException("解析 Tabler 图标 $iconName 失败：${error.message}", error)
            }
        if (root.tagName != "svg") throw GradleException("Tabler 图标 $iconName 不是 svg 根")
        if (root.getAttribute("viewBox").trim() != "0 0 24 24") {
            throw GradleException("Tabler 图标 $iconName 的 viewBox 不是 0 0 24 24")
        }
        val rootFill = root.getAttribute("fill").ifBlank { "none" }
        val rootStroke = root.getAttribute("stroke").ifBlank { "none" }
        val rootWidth = root.getAttribute("stroke-width").toFloatOrNull() ?: 1f
        val rootCap = root.getAttribute("stroke-linecap").ifBlank { "butt" }
        val rootJoin = root.getAttribute("stroke-linejoin").ifBlank { "miter" }
        val paths = mutableListOf<VectorPath>()
        val nodes = root.childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index) as? Element ?: continue
            if (node.tagName != "path") continue
            val d = node.getAttribute("d")
            if (d.isBlank()) continue
            val fill = attribute(node, "fill", rootFill)
            val stroke = attribute(node, "stroke", rootStroke)
            val hasFill = colorVisible(fill, iconName)
            val hasStroke = colorVisible(stroke, iconName)
            if (!hasFill && !hasStroke) continue
            val width =
                if (node.hasAttribute("stroke-width")) {
                    node.getAttribute("stroke-width").toFloatOrNull()
                        ?: throw GradleException("Tabler 图标 $iconName 的 stroke-width 无法解析")
                } else {
                    rootWidth
                }
            if (hasStroke && width <= 0f) throw GradleException("Tabler 图标 $iconName 的 stroke-width 必须大于 0")
            val cap = capName(attribute(node, "stroke-linecap", rootCap), iconName)
            val join = joinName(attribute(node, "stroke-linejoin", rootJoin), iconName)
            val opacity =
                if (node.hasAttribute("opacity")) {
                    node.getAttribute("opacity").toFloatOrNull()
                        ?: throw GradleException("Tabler 图标 $iconName 的 opacity 无法解析")
                } else {
                    1f
                }
            paths += VectorPath(d, hasFill, hasStroke, opacity.coerceIn(0f, 1f), width, cap, join)
        }
        if (paths.isEmpty()) throw GradleException("Tabler 图标 $iconName 没有可用的 path")
        return paths
    }

    private fun attribute(
        element: Element,
        name: String,
        fallback: String,
    ): String {
        val value = element.getAttribute(name)
        return if (value.isBlank()) fallback else value
    }

    private fun colorVisible(
        value: String,
        iconName: String,
    ): Boolean =
        when (value) {
            "none" -> false
            "currentColor" -> true
            else -> throw GradleException("Tabler 图标 $iconName 使用了不支持的颜色：$value")
        }

    private fun capName(
        value: String,
        iconName: String,
    ): String =
        when (value) {
            "round" -> "Round"
            "butt" -> "Butt"
            "square" -> "Square"
            else -> throw GradleException("Tabler 图标 $iconName 使用了不支持的 stroke-linecap：$value")
        }

    private fun joinName(
        value: String,
        iconName: String,
    ): String =
        when (value) {
            "round" -> "Round"
            "bevel" -> "Bevel"
            "miter" -> "Miter"
            else -> throw GradleException("Tabler 图标 $iconName 使用了不支持的 stroke-linejoin：$value")
        }

    private fun colorExpression(opacity: Float): String =
        if (opacity >= 1f) "Color.Black" else "Color.Black.copy(alpha = ${formatFloat(opacity)})"

    private fun formatFloat(value: Float): String {
        val text = value.toString()
        return if (text.endsWith("f")) text else "${text}f"
    }

    private fun escapeKotlin(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

    private data class VectorPath(
        val d: String,
        val fill: Boolean,
        val stroke: Boolean,
        val opacity: Float,
        val strokeWidth: Float,
        val cap: String,
        val join: String,
    )
}

val syncTablerUpstream =
    tasks.register<SyncTablerUpstreamTask>("syncTablerUpstream") {
        group = "build"
        description = "下载并校验 Tabler 全集图标包到 build/tabler（不入库）"
        version.set(tablerUpstreamVersion)
        url.set(tablerUpstreamUrl)
        integrity.set(tablerUpstreamIntegrity)
        outputDir.set(layout.buildDirectory.dir("tabler/$tablerUpstreamVersion"))
    }

val generateTablerUpstream =
    tasks.register<GenerateTablerUpstreamTask>("generateTablerUpstream") {
        group = "build"
        description = "按 ui/src 里的 TablerUpstream 引用生成对应图标的 Compose 源码"
        iconsDir.set(syncTablerUpstream.flatMap { it.outputDir })
        sources.from(fileTree("src") { include("**/*.kt") })
        moduleDir.set(projectDir.absolutePath)
        outputDir.set(layout.buildDirectory.dir("generated/tablerUpstream/kotlin"))
    }

androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(
            generateTablerUpstream,
            GenerateTablerUpstreamTask::outputDir,
        )
    }
}
