plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-parcelize")
}

// Ordinary builds must target Core. The legacy integration input shares the
// UI package ID and must only be generated explicitly by the split pipeline.
val component = providers.gradleProperty("nemotronComponent").getOrElse("core")
require(component in setOf("core", "integrated")) {
    "nemotronComponent must be core or integrated"
}
val coreOnly = component == "core"

val prepareAndroidAutoPatchResource by tasks.registering(Copy::class) {
    require(providers.gradleProperty("androidAutoPatchApk").isPresent ==
        providers.gradleProperty("androidAutoPatchManifest").isPresent) {
        "androidAutoPatchApk and androidAutoPatchManifest must be supplied together"
    }
    val candidate = providers.gradleProperty("androidAutoPatchApk")
        .orElse(rootProject.file("artifacts/android-auto-rail/android-auto-rail-candidate.apk").absolutePath)
    val manifest = providers.gradleProperty("androidAutoPatchManifest")
        .orElse(rootProject.file("artifacts/android-auto-rail/android-auto-rail-candidate.apk.manifest").absolutePath)
    from(candidate) {
        rename { "android_auto_rail_candidate.apk" }
    }
    from(manifest) {
        rename { "android_auto_rail_manifest.txt" }
    }
    into(layout.buildDirectory.dir("generated/androidAutoPatchRes/raw"))
}

val coreResources = layout.buildDirectory.dir("generated/coreResources")
val prepareCoreResources by tasks.registering(Sync::class) {
    from("src/main/res") {
        exclude(
            "layout/activity_assist.xml",
            "layout/activity_chat.xml",
            "layout/activity_chats.xml",
            "layout/item_chat.xml",
            "layout/item_message.xml"
        )
    }
    into(coreResources)
}

android {
    namespace = "com.nemotron.voiceime"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = if (coreOnly) "com.nemotron.core" else "com.nemotron.voiceime2"
        minSdk = 29
        targetSdk = if (coreOnly) 33 else 35
        versionCode = 18
        versionName = "2.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        viewBinding = true
    }
    // JVM transport tests exercise HTTP/SSE, with Android Log treated as a no-op.
    testOptions.unitTests.isReturnDefaultValues = true
    sourceSets.getByName("main").assets.setSrcDirs(
        if (coreOnly) emptyList<Any>()
        else listOf(rootProject.file("apps/nemotron-keyboard/assets"))
    )
    sourceSets.getByName("main").res.setSrcDirs(
        if (coreOnly) listOf(coreResources) else listOf("src/main/res")
    )
    sourceSets.getByName("main").res.srcDir(layout.buildDirectory.dir("generated/androidAutoPatchRes"))
    if (coreOnly) {
        // The standalone Core package is the privileged tile/settings
        // controller, not the AI chat client. Keep chat in the legacy
        // integrated source build, but do not compile or package it in Core.
        sourceSets.getByName("debug").manifest.srcFile("src/core/AndroidManifest.xml")
    }
}

if (coreOnly) {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        exclude("**/com/nemotron/voiceime/chat/**")
    }
}

tasks.named("preBuild").configure {
    dependsOn(prepareAndroidAutoPatchResource)
    if (coreOnly) dependsOn(prepareCoreResources)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
    testImplementation("org.mockito:mockito-core:5.12.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlin:kotlin-parcelize-runtime:1.9.24")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")
    // Samsung Health Data SDK v1.1.0 (AAR oficial en app/libs)
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
}
