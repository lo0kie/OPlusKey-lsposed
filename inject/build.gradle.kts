// `:inject` —— system_server 注入侧。叶子模块：只依赖 :contract / :domain /
// :bridge-api / Android framework / Xposed compileOnly。禁止引入 :config / :ui / :host /
// :command / androidx / COUI。
plugins {
    id("com.android.library")
    id("com.diffplug.spotless")
    id("io.gitlab.arturbosch.detekt")
}

android {
    namespace = "com.lookie.opluskey.inject"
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
    implementation(project(":contract"))
    implementation(project(":domain"))
    implementation(project(":bridge-api"))
    // 运行时由 LSPosed 提供
    compileOnly("io.github.libxposed:api:102.0.0")
}
