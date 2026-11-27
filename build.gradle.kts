import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

subprojects {
    tasks.withType<Test>().configureEach {
        // 与 gradle.properties 中的守护进程编码保持一致，避免中文工程路径下测试类加载失败。
        jvmArgs("-Dfile.encoding=GBK")
    }
}
