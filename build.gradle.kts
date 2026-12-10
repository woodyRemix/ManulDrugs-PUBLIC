plugins {
    kotlin("jvm") version "2.0.21" apply false
    id("com.github.johnrengelman.shadow") version "8.1.1" apply false
}

import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

subprojects {
    val pluginDir = project.projectDir
    val kotlinDir = pluginDir.resolve("src/main/kotlin")
    val hasKotlin = kotlinDir.exists() || pluginDir.resolve("src/main/java").walkTopDown().any { it.extension == "kt" }

    apply(plugin = "java")
    if (hasKotlin) {
        apply(plugin = "org.jetbrains.kotlin.jvm")
    }

    group = "ru.manulcraft"

    val pluginYml = pluginDir.resolve("src/main/resources/plugin.yml")
    version = pluginYml.takeIf { it.exists() }?.readLines()
        ?.firstOrNull { it.trimStart().startsWith("version:") }
        ?.substringAfter(":", "")
        ?.trim()
        ?.trim('\'', '"')
        ?: "1.0.0"

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.extendedclip.com/content/repositories/placeholderapi/")
        maven("https://maven.enginehub.org/repo/")
        maven("https://repo.dmulloy2.net/repository/public/")
        maven("https://jitpack.io")
    }

    dependencies {
        "compileOnly"("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
        "compileOnly"(
            fileTree("${rootProject.projectDir}/libs/compile") {
                include("*.jar")
            }
        )
        "compileOnly"("com.sk89q.worldedit:worldedit-bukkit:7.3.10")
        "compileOnly"("com.sk89q.worldguard:worldguard-bukkit:7.0.13")
        "compileOnly"("me.clip:placeholderapi:2.11.6")
        "compileOnly"("com.github.stefvanschie.inventoryframework:IF:0.10.14")
        "compileOnly"("org.apache.commons:commons-lang3:3.14.0")
        "compileOnly"("org.projectlombok:lombok:1.18.34")
        "annotationProcessor"("org.projectlombok:lombok:1.18.34")
        "compileOnly"("com.zaxxer:HikariCP:5.1.0")
        "implementation"("com.googlecode.json-simple:json-simple:1.1.1")
        "implementation"("com.google.code.gson:gson:2.11.0")
        "implementation"("net.kyori:adventure-text-minimessage:4.17.0")
        "implementation"("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")

        if (project.name != "ManulCore") {
            val coreJar = rootProject.file("ManulCore/build/libs/ManulCore-2.jar")
            val coreRef = rootProject.file("ManulCore/reference/ManulCore-2.jar")
            if (coreJar.exists()) {
                "compileOnly"(files(coreJar))
            } else if (coreRef.exists()) {
                "compileOnly"(files(coreRef))
            }
        }

        pluginDir.resolve("reference").listFiles()?.firstOrNull { it.extension == "jar" }?.let { ref ->
            "compileOnly"(files(ref.absolutePath))
        }
    }

    val ifMavenPlugins = setOf("ManulHats", "ManulSimpleJobs", "ManulHelpersEditor")
    val townyWarsStubPlugins = setOf("ManulSimpleJobs")

    configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(21))
        sourceSets.named("main") {
            java {
                exclude("**/thirdparty/**")
                exclude("**/inventoryframework/**")
                if (project.name == "ManulPickaxeOfGod") {
                    srcDir("${rootProject.projectDir}/stubs/nocheatplus")
                }
                if (project.name == "ManulBuilds") {
                    srcDir("${rootProject.projectDir}/stubs/manulbuilds")
                }
                if (project.name in townyWarsStubPlugins) {
                    srcDir("${rootProject.projectDir}/stubs/simplejobs")
                }
            }
        }
    }

    if (project.name in ifMavenPlugins) {
        dependencies {
            "implementation"("com.github.stefvanschie.inventoryframework:IF:0.10.14")
        }
    }

    if (hasKotlin) {
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            sourceSets.getByName("main").kotlin.srcDirs("src/main/kotlin", "src/main/java")
        }
        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
                freeCompilerArgs.addAll("-Xskip-metadata-version-check", "-Xsuppress-version-warnings")
            }
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.add("-nowarn")
    }

    if (project.name != "ManulCore") {
        tasks.matching { it.name == "compileJava" || it.name == "compileKotlin" }.configureEach {
            dependsOn(":ManulCore:jar")
        }
    }

    val shadowProjects = setOf(
        "ManulBuilds", "ManulAssaultTNT", "ManulCustomization", "ManulBuyer",
        "ManulLockdown", "ManulSpawnerControl", "ManulSimpleJobs", "ManulHats",
        "ManulHelpersEditor", "ManulReport", "ManulDrugs", "Manulchristmas"
    )

    if (project.name in shadowProjects) {
        apply(plugin = "com.github.johnrengelman.shadow")
        tasks.named<Jar>("jar") { enabled = false }
        tasks.named<ShadowJar>("shadowJar") {
            archiveClassifier.set("")
            archiveBaseName.set(project.name)
            duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            mergeServiceFiles()
            exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
        }
        tasks.named("build") { dependsOn("shadowJar") }
    } else {
        tasks.named<Jar>("jar") {
            duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            archiveBaseName.set(project.name)
        }
    }
}

val shadowProjectNames = setOf(
    "ManulBuilds", "ManulAssaultTNT", "ManulCustomization", "ManulBuyer",
    "ManulLockdown", "ManulSpawnerControl", "ManulSimpleJobs", "ManulHats",
    "ManulHelpersEditor", "ManulReport", "ManulDrugs", "Manulchristmas"
)

val pluginCompileDeps = mapOf(
    "ManulAssaultTNT" to listOf("ManulBuilds"),
    "ManulEnderDragonGuns" to listOf("ManulGuns"),
    "ManulEndEvent" to listOf("ManulGuns"),
)

subprojects {
    pluginCompileDeps[project.name]?.forEach { depName ->
        dependencies {
            "compileOnly"(project(":$depName"))
        }
        val depTask = if (depName in shadowProjectNames) ":$depName:shadowJar" else ":$depName:jar"
        tasks.matching { it.name == "compileJava" || it.name == "compileKotlin" }.configureEach {
            dependsOn(depTask)
        }
    }
}
