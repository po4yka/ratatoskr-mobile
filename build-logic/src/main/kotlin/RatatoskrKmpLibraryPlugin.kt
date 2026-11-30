import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class RatatoskrKmpLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        pluginManager.apply("com.android.kotlin.multiplatform.library")
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")
        pluginManager.apply("com.google.devtools.ksp")
        pluginManager.apply("org.jetbrains.compose")
        pluginManager.apply("org.jlleitschuh.gradle.ktlint")

        // Compose Multiplatform 1.12.2 registers this asset copy task for the AGP 9 device-test component
        // but never sets its output directory, so the task fails validation. The shared module has no
        // Compose resources, so the device-test APK needs no copied assets.
        tasks.matching { it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets" }.configureEach {
            enabled = false
        }

        extensions.configure<KtlintExtension> {
            filter {
                exclude("**/api/generated/**")
                exclude { element -> element.file.invariantSeparatorsPath.contains("/build/generated/") }
            }
        }

        extensions.configure<KotlinMultiplatformExtension> {
            jvmToolchain(17)
            targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).configureEach {
                namespace = "com.ratatoskr.mobile.shared"
                compileSdk {
                    version = release(37) { minorApiLevel = 2 }
                }
                minSdk = 26
                compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
                withHostTest {}
                withDeviceTest {
                    instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
            }
            iosArm64()
            iosSimulatorArm64()
            targets.withType(org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget::class.java).configureEach {
                binaries.framework {
                    baseName = "Shared"
                    isStatic = true
                }
            }
            compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")
            compilerOptions.allWarningsAsErrors.set(true)
        }
    }
}
