// The game's pure-Kotlin core on the plain JVM: the chart model, the judging
// and scoring (Run.kt), the level files' reader (LevelData.kt) and the
// campaign's rules (Campaign.kt), compiled straight from the app's own
// sources, so the tests read the bundled levels exactly as the game does.
//
// The audio analysis the chart tool uses (SoundShape.kt, BeatGrid.kt) lives
// here, not in the app: levels are charted ahead of time (LevelMaker).
//
//   ./gradlew :worlds-preview:test
plugins {
    id("org.jetbrains.kotlin.jvm")
}

// The JDK Gradle runs on (17 in CI); no toolchain download.
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

sourceSets {
    main {
        kotlin.srcDir("../app/src/main/java")
        kotlin.include(
            "com/media/app/Chart.kt",
            "com/media/app/Run.kt",
            "com/media/app/Hop.kt",
            "com/media/app/LevelData.kt",
            "com/media/app/Campaign.kt",
            // Tooling only: the chart tool's ears.
            "com/media/app/SoundShape.kt",
            "com/media/app/BeatGrid.kt"
        )
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // The bundled levels' files are read from the app's assets.
    systemProperty("levels.dir", rootProject.file("app/src/main/assets/levels").absolutePath)
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
