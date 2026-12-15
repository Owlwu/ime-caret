plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "local.imecaret"
version = "1.2.0-preview.1"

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
            intellijIdea("2026.2.1")
        }
    }
}

intellijPlatform {
    buildSearchableOptions = false
    instrumentCode = false

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "262"
            untilBuild = "262.*"
        }
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
