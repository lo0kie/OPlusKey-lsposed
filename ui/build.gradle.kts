plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.diffplug.spotless")
    id("io.gitlab.arturbosch.detekt")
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
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:1.1.0-title2r16") {
        version { strictly("1.1.0-title2r16") }
    }
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:1.1.0")
    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("io.github.suqi8.coui.kmp:coui-nav-android:1.1.0")
    implementation("io.github.lyxnx.compose.ui:tabler-icons-android:3.52.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.savedstate:savedstate-ktx:1.5.0")
    implementation("androidx.navigationevent:navigationevent-compose:1.2.0")
    implementation("org.jetbrains:markdown:0.7.18")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation(project(":bridge-api"))
    compileOnly("io.github.libxposed:api:102.0.0")
}
