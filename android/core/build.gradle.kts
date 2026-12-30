plugins { alias(libs.plugins.kotlin.jvm) }

// Plain Kotlin, no Android: the part a later app (or an iOS one) can reuse.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
}
