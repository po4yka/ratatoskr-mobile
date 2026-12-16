plugins {
    `kotlin-dsl`
}

group = "com.ratatoskr.mobile.buildlogic"

dependencies {
    implementation("com.android.tools.build:gradle:9.5.3")
    implementation("org.jlleitschuh.gradle:ktlint-gradle:15.0.1")
    implementation("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.5.0")
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    implementation("org.jetbrains.kotlin:kotlin-serialization:2.5.0")
    implementation("org.jetbrains.compose:compose-gradle-plugin:1.13.0")
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "ratatoskr.android.application"
            implementationClass = "RatatoskrAndroidApplicationPlugin"
        }
        register("kmpLibrary") {
            id = "ratatoskr.kmp.library"
            implementationClass = "RatatoskrKmpLibraryPlugin"
        }
    }
}
