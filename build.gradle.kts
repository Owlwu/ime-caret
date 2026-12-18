plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "local.imecaret"
version = "1.2.0-preview.3"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    intellijPlatform {
        val localIde = providers.gradleProperty("localIde")
        if (localIde.isPresent) {
            local(localIde.get())
        } else {
            intellijIdea("2026.3.2")
        }
        bundledPlugin("com.intellij.modules.jna")
    }
}

intellijPlatform {
    buildSearchableOptions = false
    instrumentCode = false

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
            untilBuild = "263.*"
        }
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
