// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
  alias(libs.plugins.detekt) apply false
  alias(libs.plugins.spotless)
  alias(libs.plugins.openrewrite)
}

val versionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val ktlintVersion = versionCatalog.findVersion("ktlint").get().requiredVersion
val ktlintEditorConfigOverrides = mapOf(
  "ktlint_function_naming_ignore_when_annotated_with" to "Composable,Preview",
  "ktlint_standard_no-wildcard-imports" to "disabled",
  "ktlint_standard_max-line-length" to "disabled",
  "ktlint_standard_filename" to "disabled",
  "ktlint_standard_function-naming" to "disabled",
  "ktlint_standard_property-naming" to "disabled",
  "ktlint_standard_backing-property-naming" to "disabled",
  "ktlint_standard_package-name" to "disabled",
  "ktlint_standard_multiline-expression-wrapping" to "disabled",
  "ktlint_standard_function-signature" to "disabled",
  "ktlint_standard_class-signature" to "disabled",
  "ktlint_standard_parameter-list-wrapping" to "disabled",
  "ktlint_standard_argument-list-wrapping" to "disabled",
  "ktlint_standard_wrapping" to "disabled",
  "ktlint_standard_comment-wrapping" to "disabled",
  "ktlint_standard_statement-wrapping" to "disabled",
  "ktlint_standard_string-template-indent" to "disabled",
  "ktlint_standard_trailing-comma-on-declaration-site" to "disabled",
  "ktlint_standard_trailing-comma-on-call-site" to "disabled",
  "ktlint_standard_value-parameter-comment" to "disabled",
  "ktlint_standard_value-argument-comment" to "disabled",
  "ktlint_standard_binary-expression-wrapping" to "disabled",
  "ktlint_standard_chain-method-continuation" to "disabled",
  "ktlint_standard_condition-wrapping" to "disabled",
  "ktlint_standard_if-else-wrapping" to "disabled",
  "ktlint_standard_if-else-bracing" to "disabled",
  "ktlint_standard_blank-line-before-declaration" to "disabled",
  "ktlint_standard_discouraged-comment-location" to "disabled",
  "ktlint_standard_kdoc" to "disabled",
  "ktlint_standard_multiline-loop" to "disabled",
  "ktlint_standard_no-empty-first-line-in-class-body" to "disabled",
  "ktlint_standard_no-unit-return" to "disabled",
)

spotless {
  kotlinGradle {
    target("*.gradle.kts", "gradle/**/*.gradle.kts")
    targetExclude("**/build/**", ".gradle/**", ".trail/**", ".tokensave/**")
    ktlint(ktlintVersion)
      .setEditorConfigPath("$rootDir/.editorconfig")
      .editorConfigOverride(ktlintEditorConfigOverrides)
  }
}

rewrite {
  activeRecipe("org.openrewrite.staticanalysis.CodeCleanup")
}

dependencies {
  rewrite(libs.rewrite.static.analysis)
}

// Unified static analysis (Spotless + Ktlint, Detekt + Compose rules, Android Lint, Architecture checks)
// for every module. See AGENTS.md for the agent self-healing workflow.
subprojects {
  apply(plugin = "io.gitlab.arturbosch.detekt")

  val catalog = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

  extensions.configure<io.gitlab.arturbosch.detekt.extensions.DetektExtension> {
    buildUponDefaultConfig = true
    autoCorrect = false
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    basePath = rootProject.projectDir.absolutePath
    baseline = file("detekt-baseline.xml")
  }

  dependencies {
    add("detektPlugins", catalog.findLibrary("compose-rules-detekt").get())
  }

  tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
    jvmTarget = "11"
    doFirst {
      System.setProperty("java.version", "21.0.12")
    }
    reports {
      html.required.set(false)
      xml.required.set(false)
      txt.required.set(true)
      sarif.required.set(true)
    }
  }

  tasks.withType<io.gitlab.arturbosch.detekt.DetektCreateBaselineTask>().configureEach {
    jvmTarget = "11"
    doFirst {
      System.setProperty("java.version", "21.0.12")
    }
  }

  plugins.withId("com.android.base") {
    apply(plugin = "com.diffplug.spotless")

    extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
      kotlin {
        target("src/**/*.kt")
        targetExclude("**/build/**", "**/generated/**")
        ktlint(ktlintVersion)
          .setEditorConfigPath("$rootDir/.editorconfig")
          .editorConfigOverride(ktlintEditorConfigOverrides)
      }
      kotlinGradle {
        target("*.gradle.kts")
        targetExclude("**/build/**")
        ktlint(ktlintVersion)
          .setEditorConfigPath("$rootDir/.editorconfig")
          .editorConfigOverride(ktlintEditorConfigOverrides)
      }
    }

    if (tasks.findByName("detektMain") == null) {
      tasks.register<io.gitlab.arturbosch.detekt.Detekt>("detektMain") {
        group = "verification"
        description = "Runs type-resolved Detekt static analysis on Android debug main sources."
        setSource(files("src/main/java", "src/main/kotlin"))
        include("**/*.kt")
        exclude("**/build/**", "**/generated/**")
        buildUponDefaultConfig = true
        autoCorrect = false
        config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
        baseline.set(file("detekt-baseline.xml"))
        basePath = rootProject.projectDir.absolutePath
        jvmTarget = "11"
        jdkHome.set(file(System.getProperty("java.home")))
        classpath.from(
          tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileDebugKotlin").map { it.libraries },
        )
        dependsOn("generateDebugRFile")
      }
    }

    tasks.register<io.gitlab.arturbosch.detekt.DetektCreateBaselineTask>("detektBaselineMain") {
      group = "verification"
      description = "Creates type-resolved Detekt baseline on Android debug main sources."
      setSource(files("src/main/java", "src/main/kotlin", "src/test/java", "src/test/kotlin"))
      include("**/*.kt")
      exclude("**/build/**", "**/generated/**")
      buildUponDefaultConfig.set(true)
      ignoreFailures.set(true)
      config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
      baseline.set(file("detekt-baseline.xml"))
      basePath = rootProject.projectDir.absolutePath
      jvmTarget = "11"
      jdkHome.set(file(System.getProperty("java.home")))
      classpath.from(
        tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileDebugKotlin").map { it.libraries },
      )
      dependsOn("generateDebugRFile")
    }

    tasks.register("checkArchitecture") {
      group = "verification"
      description = "Verifies Gradle module dependency rules and package architectural boundaries."
      val modulePath = project.path
      val buildFile = project.file("build.gradle.kts")
      if (modulePath == ":app") {
        dependsOn("testDebugUnitTest")
      }
      doLast {
        if (modulePath == ":lib:speech-kit" && buildFile.exists()) {
          val text = buildFile.readText()
          if (text.contains("""project(":app")""") || text.contains("""project(':app')""")) {
            throw GradleException("Forbidden module dependency: :lib:speech-kit must not depend on :app")
          }
        }
      }
    }

    tasks.register("qualityFast") {
      group = "verification"
      description = "Fast pre-commit checks: Spotless/Ktlint formatting check, untyped Detekt, and fast module boundary checks."
      dependsOn("spotlessCheck", "detekt")
      if (project.path == ":lib:speech-kit") {
        dependsOn("checkArchitecture")
      }
    }

    tasks.register("qualityCheck") {
      group = "verification"
      description = "Full pre-push/CI quality gate: formatting, type-resolved Detekt, Lint, compilation, unit & architecture tests."
      dependsOn(
        "spotlessCheck",
        "detektMain",
        "compileDebugKotlin",
        "lintDebug",
        "testDebugUnitTest",
        "checkArchitecture",
      )
    }

    tasks.register("qualityFix") {
      group = "formatting"
      description = "Applies deterministic Spotless/Ktlint formatting fixes without modifying baselines or behavior."
      dependsOn("spotlessApply")
    }

    tasks.register("agentCheck") {
      group = "verification"
      description = "Unified agent verification gate (alias for qualityCheck)."
      dependsOn("qualityCheck")
    }
  }
}

tasks.register("qualityFast") {
  group = "verification"
  description = "Runs qualityFast across the root project and all Android modules."
  dependsOn("spotlessCheck", ":app:qualityFast", ":lib:speech-kit:qualityFast")
}

tasks.register("qualityCheck") {
  group = "verification"
  description = "Runs qualityCheck across the root project and all Android modules."
  dependsOn("spotlessCheck", ":app:qualityCheck", ":lib:speech-kit:qualityCheck")
}

tasks.register("qualityFix") {
  group = "formatting"
  description = "Applies deterministic formatting fixes across the root project and all Android modules."
  dependsOn("spotlessApply", ":app:qualityFix", ":lib:speech-kit:qualityFix")
}
