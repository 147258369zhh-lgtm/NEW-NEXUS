buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // 内置 Kotlin 与 Compose 编译插件共用版本目录，避免编译器版本不一致。
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

abstract class CheckNexoArchitecture : org.gradle.api.DefaultTask() {
    @get:org.gradle.api.tasks.InputFiles
    @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    abstract val sourceFiles: org.gradle.api.file.ConfigurableFileCollection

    @get:org.gradle.api.tasks.InputFiles
    @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    abstract val featureFiles: org.gradle.api.file.ConfigurableFileCollection

    @get:org.gradle.api.tasks.InputFiles
    @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    abstract val platformFiles: org.gradle.api.file.ConfigurableFileCollection

    @get:org.gradle.api.tasks.InputFiles
    @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    abstract val presentationFiles: org.gradle.api.file.ConfigurableFileCollection

    @get:org.gradle.api.tasks.InputDirectory
    @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    abstract val appSourceRoot: org.gradle.api.file.DirectoryProperty

    @get:org.gradle.api.tasks.InputDirectory
    @get:org.gradle.api.tasks.PathSensitive(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    abstract val metricsSourceRoot: org.gradle.api.file.DirectoryProperty

    @org.gradle.api.tasks.TaskAction
    fun checkArchitecture() {
        val forbiddenPrefixes = listOf(
            "android.",
            "androidx.",
            "io.github.mangi.nexo.",
            "top.yukonga.miuix.",
        )
        val violations = sourceFiles.files.asSequence()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence().mapIndexedNotNull { index, line ->
                    val imported = line.trim().removePrefix("import ").takeIf { line.trim().startsWith("import ") }
                    if (imported != null && forbiddenPrefixes.any(imported::startsWith)) {
                        "${file.absolutePath}:${index + 1}: $imported"
                    } else {
                        null
                    }
                }
            }
            .toList()
        check(violations.isEmpty()) {
            "Nexo API modules contain forbidden dependencies:\n${violations.joinToString("\n")}"
        }

        val hostReference = Regex("""\b(?:io\.github\.mangi\.(?:nexo|eta)|android|androidx|top\.yukonga\.miuix)\.""")
        val directProject = Regex("""\bproject\s*\(\s*":([^"\s]+)"\s*\)""")
        val permittedProjects = mapOf(
            "agent-memory" to emptySet<String>(),
            "agent-voice" to setOf("application-api"),
            "agent-run" to setOf("kernel-api"),
            "agent-approval" to setOf("kernel-api", "tool-permissions"),
            "tool-permissions" to emptySet<String>(),
        )
        val featureViolations = featureFiles.files.flatMap { file ->
            if (file.name == "build.gradle.kts") {
                val allowed = permittedProjects.getValue(file.parentFile.name)
                directProject.findAll(file.readText()).map { it.groupValues[1] }.filterNot { it in allowed }
                    .map { "${file.parentFile.name}: invalid project dependency $it" }.toList()
            } else {
                file.readLines().mapIndexedNotNull { index, line ->
                    val code = line.trim()
                    if (hostReference.containsMatchIn(code) &&
                        (code.startsWith("import ") || code.startsWith("package "))) {
                        "${file.absolutePath}:${index + 1}: $code"
                    } else null
                }
            }
        }
        check(featureViolations.isEmpty()) {
            "Nexo feature cores must not depend on host/platform code or unapproved modules:\n" +
                featureViolations.joinToString("\n")
        }
        val presentationReference = Regex("""\bio\.github\.(?:mangi|zhh_lgtm)\.nexo\.ui\.""")
        val platformProjects = mapOf(
            "agent-android" to emptySet<String>(),
            "agent-browser" to setOf("agent-android"),
            "agent-model" to setOf("agent-android", "run-metrics"),
        )
        val platformViolations = platformFiles.files.flatMap { file ->
            if (file.name == "build.gradle.kts") {
                val allowed = platformProjects.getValue(file.parentFile.name)
                directProject.findAll(file.readText()).map { it.groupValues[1] }.filterNot { it in allowed }
                    .map { "${file.parentFile.name}: invalid platform dependency $it" }.toList()
            } else {
                file.readLines().mapIndexedNotNull { index, line ->
                    val code = line.trim()
                    if (presentationReference.containsMatchIn(code)) {
                        "${file.absolutePath}:${index + 1}: platform integration must not depend on UI: $code"
                    } else null
                }
            }
        }
        check(platformViolations.isEmpty()) {
            "Nexo Android host integrations must not depend on presentation or unapproved modules:\n" +
                platformViolations.joinToString("\n")
        }

        val platformPackageViolations = platformFiles.files.filter { it.extension == "kt" && it.path.contains("${java.io.File.separator}agent-android${java.io.File.separator}") }
            .filter { file -> file.readLines().any { it.trim().startsWith("package io.github.zhh_lgtm.nexo.toolpermissions") } }
            .map { "${it.name}: agent-android must not split package io.github.zhh_lgtm.nexo.toolpermissions" }
        check(platformPackageViolations.isEmpty()) {
            "Split package detected between agent-android and tool-permissions:\n" + platformPackageViolations.joinToString("\n")
        }

        val presentationProjects = mapOf(
            "ui-metrics" to setOf("run-metrics"),
            "ui-foundation" to setOf("application-api"),
            "ui-plugins" to emptySet<String>(),
            "ui-chat" to emptySet<String>(),
            "ui-providers" to setOf("ui-foundation"),
            "ui-automation" to emptySet<String>(),
            "ui-terminal" to setOf("application-api"),
            "ui-capabilities" to emptySet<String>(),
        )
        val forbiddenPresentationImport = Regex("""^\s*import\s+io\.github\.(?:mangi\.nexo|zhh_lgtm\.nexo\.(?:agent(?:[a-z_]+)?|run|memory|voice|approval|toolpermissions|plugins?))\.""")
        val uiModuleViolations = presentationFiles.files.flatMap { file ->
            if (file.name == "build.gradle.kts") {
                val allowed = presentationProjects.getValue(file.parentFile.name)
                directProject.findAll(file.readText()).map { it.groupValues[1] }.filterNot { it in allowed }
                    .map { "${file.parentFile.name}: invalid project dependency $it" }.toList()
            } else {
                file.readLines().mapIndexedNotNull { index, line ->
                    if (forbiddenPresentationImport.containsMatchIn(line)) "${file.absolutePath}:${index + 1}: $line" else null
                }
            }
        }
        check(uiModuleViolations.isEmpty()) {
            "Nexo presentation modules must not depend on app, data, or Agent implementations:\n" +
                uiModuleViolations.joinToString("\n")
        }
        val appRoot = appSourceRoot.get().asFile
        val metricsRoot = metricsSourceRoot.get().asFile
        val hostOrPlatformImport = Regex("""^\s*import\s+(?:io\.github\.mangi\.(?:nexo|eta)\.|android\.|androidx\.(?!room\.(?:ColumnInfo|Ignore)\b))""")
        val metricsViolations = metricsRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> file.readLines().asSequence()
                .filter { hostOrPlatformImport.containsMatchIn(it) }
                .map { "${file.relativeTo(metricsRoot)}: $it" } }
            .toList()
        check(metricsViolations.isEmpty()) { "Run metrics core must not depend on host/platform code: $metricsViolations" }
        val metricsStorage = Regex("""\b(?:AgentRunMetricsStore|AgentMetricsDatabase|AgentMetricsDao|AgentMetricsExport|AgentTokenPriceStore)\b""")
        val metricsUiViolations = appRoot.resolve("ui").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { metricsStorage.containsMatchIn(it.readText()) }.map { it.relativeTo(appRoot) }.toList()
        check(metricsUiViolations.isEmpty()) { "UI must access run metrics through application ports: $metricsUiViolations" }

        val forbiddenFeatureImports = appRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                val relative = file.relativeTo(appRoot).invariantSeparatorsPath
                // appSourceRoot already points at io/github/mangi/nexo, not src/main/kotlin.
                val sourceSection = relative.substringBefore('/')
                if (sourceSection !in setOf("application", "data", "fork", "agent")) emptySequence()
                else file.readLines().asSequence().mapIndexedNotNull { index, line ->
                    if (presentationReference.containsMatchIn(line)) {
                        "${file.absolutePath}:${index + 1}: ${line.trim()}"
                    } else null
                }
            }
            .toList()
        check(forbiddenFeatureImports.isEmpty()) {
            "Application, data and Agent code must not reference presentation implementations:\n" +
                forbiddenFeatureImports.joinToString("\n")
        }

        // UI across the entire app must go through application ports for database/DAO/transaction access.
        val storageAccess = Regex("""\b(?:NexoDatabase|MeetingDatabase|AgentTaskDatabase|ConversationDao|conversationDao|withTransaction)\b""")
        // Source-level guard: even alias or member imports name the repository at the import site.
        val directModelRepository = Regex("""\bLocalModelRepository\b""")
        val allUiViolations = appRoot.resolve("ui").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence().mapIndexedNotNull { index, line ->
                    if (storageAccess.containsMatchIn(line)) "${file.relativeTo(appRoot)}:${index + 1}: ${line.trim()}" else null
                }
            }.toList()
        val presentationViolations = listOf("ui/app", "ui/screens/localmodel", "ui/screens/conversations").asSequence().flatMap { path ->
            appRoot.resolve(path).walkTopDown().filter { it.isFile && it.extension == "kt" }
        }.flatMap { file ->
            file.readLines().asSequence().mapIndexedNotNull { index, line ->
                if (directModelRepository.containsMatchIn(line)) {
                    "${file.relativeTo(appRoot)}:${index + 1}: ${line.trim()}"
                } else null
            }
        }.toList() + allUiViolations
        check(presentationViolations.isEmpty()) {
            "UI must access databases/DAOs and protected model repositories through application services:\n" + presentationViolations.joinToString("\n")
        }
        val forbiddenMutations = Regex("""(?:AgentRunMetricsStore\s*\.\s*clear\s*\(|AutomationRepository\s*\([^)]*\)\s*\.\s*(?:save|setEnabled|delete)\s*\()""")
        val directMutations = appRoot.resolve("ui/screens").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { forbiddenMutations.containsMatchIn(it.readText()) }.map { it.relativeTo(appRoot) }.toList()
        check(directMutations.isEmpty()) { "Task and metrics mutations must go through application services: $directMutations" }
        val automationEditor = appRoot.resolve("ui/screens/tasks/AutomationCenterScreen.kt")
        val directEditorAccess = Regex("""\b(?:AgentTaskDatabase|A2ADatabase|ProjectRepository|MeetingRepository|RuntimeConfigRepository|AgentModelClient|SkillRuntime|AgentBoundaryStore|agentTaskDao|triggerDao)\b""")
        check(!directEditorAccess.containsMatchIn(automationEditor.readText())) {
            "Automation editor reads, setup checks and actions must go through application services"
        }
    }
}

val nexoFeatureModules = listOf("agent-memory", "agent-voice", "agent-run", "agent-approval", "tool-permissions")
val nexoPresentationModules = listOf("ui-metrics", "ui-foundation", "ui-plugins", "ui-chat", "ui-providers", "ui-automation", "ui-terminal", "ui-capabilities")

tasks.register<CheckNexoArchitecture>("checkNexoArchitecture") {
    group = "verification"
    description = "Checks contract dependencies and selected application/presentation boundaries."
    sourceFiles.from(
        fileTree(layout.projectDirectory.dir("kernel-api/src/main/kotlin")) { include("**/*.kt") },
        fileTree(layout.projectDirectory.dir("application-api/src/main/kotlin")) { include("**/*.kt") },
    )
    nexoFeatureModules.forEach { name ->
        featureFiles.from(
            fileTree(layout.projectDirectory.dir("$name/src/main/kotlin")) { include("**/*.kt") },
            layout.projectDirectory.file("$name/build.gradle.kts"),
        )
    }
    platformFiles.from(
        fileTree(layout.projectDirectory.dir("agent-android/src/main/kotlin")) { include("**/*.kt") },
        layout.projectDirectory.file("agent-android/build.gradle.kts"),
        fileTree(layout.projectDirectory.dir("agent-browser/src/main/kotlin")) { include("**/*.kt") },
        layout.projectDirectory.file("agent-browser/build.gradle.kts"),
        fileTree(layout.projectDirectory.dir("agent-model/src/main/kotlin")) { include("**/*.kt") },
        layout.projectDirectory.file("agent-model/build.gradle.kts"),
    )
    metricsSourceRoot.set(layout.projectDirectory.dir("run-metrics/src/main/kotlin"))
    nexoPresentationModules.forEach { name ->
        presentationFiles.from(
            fileTree(layout.projectDirectory.dir("$name/src/main/kotlin")) { include("**/*.kt") },
            layout.projectDirectory.file("$name/build.gradle.kts"),
        )
    }
    appSourceRoot.set(layout.projectDirectory.dir("app/src/main/kotlin/io/github/mangi/nexo"))
}

tasks.register("checkNexoBaseline") {
    group = "verification"
    description = "Runs Nexo architecture, API contracts, application tests and Kotlin compilation."
    dependsOn(nexoFeatureModules.map { ":$it:testDebugUnitTest" })
    dependsOn(":agent-model:testDebugUnitTest", ":agent-android:testDebugUnitTest", ":agent-browser:testDebugUnitTest")
    dependsOn(nexoPresentationModules.map { ":$it:testDebugUnitTest" })
    dependsOn("checkNexoArchitecture", ":kernel-api:testDebugUnitTest", ":application-api:testDebugUnitTest",
        ":run-metrics:testDebugUnitTest", ":app:testDebugUnitTest", ":app:compileDebugKotlin")
}
