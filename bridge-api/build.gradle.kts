// `:bridge-api` —— 注入侧与宿主侧共用的 Android 事实层与 ROM 私有协议封装
// （模型运行时、日志、反射、ROM 事实与桥协议；ROM 类型仍按字符串反射）。
// 不得依赖 :config / :ui / :host / :inject / :command / :core。
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.diffplug.spotless")
    id("io.gitlab.arturbosch.detekt")
}

android {
    namespace = "com.lookie.opluskey.bridge"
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
    api(project(":contract"))
    api(project(":domain"))
    api(project(":wire"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    compileOnly("io.github.libxposed:api:102.0.0")
}
