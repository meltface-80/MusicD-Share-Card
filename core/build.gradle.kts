plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    // Pure-JVM, and equally happy inside an APK — the SOAP calls to the
    // players and the metadata lookups both go through it.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Android ships org.json in the platform, so it must NOT be packaged into
    // the APK. It is a compile-time dependency here and a real one only under
    // test, where there is no android.jar to provide it.
    compileOnly("org.json:json:20240303")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // The update manifest may only name an https URL, and that rule is worth
    // testing against a real TLS server rather than switching it off for the
    // test. This provides the throwaway certificate MockWebServer serves with.
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}

tasks.test {
    maxParallelForks = (Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(1)
    // The lookups wait between requests out of politeness. RateGateTest covers that.
    systemProperty("sharecard.unpaced", "true")

    // Some tests read the page and the Android half as text. Gradle does not see
    // that, and would skip them as up to date after a change to what they read.
    inputs.files(
        fileTree("$rootDir/app/src/main/assets/web") {
            include("**/*.js", "**/*.html", "**/*.css", "**/*.json")
        },
        fileTree("$rootDir/app/src/main") { include("**/*.kt", "**/*.xml") }
    ).withPropertyName("scannedSources").withPathSensitivity(PathSensitivity.RELATIVE)
}

/** The page in a browser, from the test sources. See PageServer.kt. */
tasks.register<JavaExec>("page") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.musicd.sharecard.PageServerKt")
    systemProperty("sharecard.assets", "$rootDir/app/src/main/assets/web")
}
