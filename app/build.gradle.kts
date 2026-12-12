import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    // Stable applicationId and monotonically increasing versionCode ensure Android APK updates
    // install cleanly over prior builds signed with the same keystore certificate.
    applicationId = "com.aistudio.vtneo.terminal"
    minSdk = 24
    targetSdk = 36
    val versionPropsText = providers
      .fileContents(rootProject.layout.projectDirectory.file("version.properties"))
      .asText
      .orNull
    val fileVersionCode = versionPropsText
      ?.lineSequence()
      ?.firstOrNull { it.startsWith("VERSION_CODE=") }
      ?.substringAfter("VERSION_CODE=")
      ?.trim()
      ?.toIntOrNull()
      ?: 100
    val overrideVersionCode = providers.gradleProperty("versionCodeOverride").orNull?.toIntOrNull()
    val resolvedVersionCode = maxOf(overrideVersionCode ?: fileVersionCode, 100)
    versionCode = resolvedVersionCode
    versionName = "1.$resolvedVersionCode.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Signing alignment note:
  // - Debug builds explicitly use debugConfig (${rootDir}/debug.keystore, alias "androiddebugkey").
  // - Release builds require consistent KEYSTORE_PATH, STORE_PASSWORD, and KEY_PASSWORD credentials.
  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "$rootDir/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("$rootDir/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { test ->
        test.testLogging {
          events(TestLogEvent.FAILED, TestLogEvent.SKIPPED)
          exceptionFormat = TestExceptionFormat.FULL
          showCauses = true
          showExceptions = true
          showStackTraces = true
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  androidResources {
    noCompress += listOf("gz", "tgz", "tar")
  }
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
      excludes += "META-INF/*.SF"
      excludes += "META-INF/*.DSA"
      excludes += "META-INF/*.RSA"
      excludes += "META-INF/BCKEY.*"
      excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
  }
  lint {
    abortOnError = true
    warningsAsErrors = false
    checkReleaseBuilds = false
    textReport = true
    sarifReport = true
    htmlReport = false
    baseline = file("lint-baseline.xml")
    error += setOf(
      "LaunchDuringComposition",
      "WrongConstant",
      "NewApi",
      "InlinedApi",
      "ExportedService",
      "ExportedReceiver",
      "ExportedContentProvider",
      "SetJavaScriptEnabled",
      "CustomX509TrustManager",
    )
  }
}

kotlin {
  compilerOptions {
    allWarningsAsErrors.set(true)
    freeCompilerArgs.addAll(
      "-Xjsr305=strict",
      "-Xreturn-value-checker=full",
    )
  }
}

tasks.register<Exec>("setupEmbeddedLinux") {
  group = "embeddedLinux"
  description = "Downloads or prepares ARM64 libbusybox.so, libproot.so, and alpine-minirootfs.tar.gz for the embedded Alpine Linux environment."
  workingDir = rootProject.projectDir
  inputs.file(rootProject.file("scripts/setup_embedded_linux.sh"))
  outputs.files(
    file("src/main/jniLibs/arm64-v8a/libbusybox.so"),
    file("src/main/jniLibs/arm64-v8a/libproot.so"),
    file("src/main/jniLibs/arm64-v8a/libproot_loader.so"),
    file("src/main/assets/alpine-minirootfs.tar.gz"),
  )
  commandLine("bash", "scripts/setup_embedded_linux.sh")
}

tasks.named("preBuild") {
  dependsOn("setupEmbeddedLinux")
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(project(":lib:speech-kit"))
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  implementation(libs.jsch)
  implementation(libs.bcprov.jdk18on)
  testImplementation(platform(libs.androidx.compose.bom))
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.konsist)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "kspDebug"(libs.androidx.room.compiler)
  "kspRelease"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

abstract class KspSerialBuildService : org.gradle.api.services.BuildService<org.gradle.api.services.BuildServiceParameters.None> {
  init {
    installGuard()
  }

  companion object {
    fun installGuard() {
      val previous = Thread.getDefaultUncaughtExceptionHandler()
      if (previous?.javaClass?.name?.contains("KspSerialBuildService") == true) return
      val guard = Thread.UncaughtExceptionHandler { t, e ->
        val isKspAwtPostDisposalNpe =
          t.name.startsWith("AWT-EventQueue") &&
            e is NullPointerException &&
            (e.message?.contains("ksp.com.intellij.openapi.application.ApplicationManager.getApplication()") == true ||
              e.stackTrace.any { it.className.startsWith("ksp.com.intellij.") })
        if (!isKspAwtPostDisposalNpe) {
          previous?.uncaughtException(t, e)
        }
      }
      Thread.setDefaultUncaughtExceptionHandler(guard)
    }
  }
}

KspSerialBuildService.installGuard()

val kspSerialService = gradle.sharedServices.registerIfAbsent("kspSerialService", KspSerialBuildService::class.java) {
  maxParallelUsages.set(1)
}

tasks.matching { it.name.startsWith("ksp") && it.name.endsWith("Kotlin") }.configureEach {
  usesService(kspSerialService)
  if (name.contains("UnitTest") || name.contains("AndroidTest")) {
    enabled = false
  }
}

configurations.configureEach {
  exclude(group = "org.bouncycastle", module = "bcprov-jdk15on")
  exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
}
