import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType

plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.9.0"
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // 2026.2 => build 262
        create(IntelliJPlatformType.IntellijIdeaCommunity, "2026.2")
        // 便于本地调试 UI（打包时不影响）
        bundledPlugin("com.intellij.java")
    }
}

intellijPlatform {
    pluginConfiguration {
        name = providers.gradleProperty("pluginName")
        version = providers.gradleProperty("pluginVersion")

        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = providers.gradleProperty("pluginUntilBuild")
        }

        description = """
            根据输入法中英文状态自动改变编辑器光标颜色。
            - 中文：红色
            - 英文：绿色
            - CapsLock 锁定：黄色（优先级最高）
            兼容 IdeaVim 的 Normal / Insert 模式。
            状态由小狼毫（Rime/Weasel）lua 侧上报，插件只读监听。
        """.trimIndent()

        vendor {
            name = "local"
        }
    }

    buildSearchableOptions = false
    instrumentCode = false
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
    }
    compileTestJava {
        options.encoding = "UTF-8"
    }
}
