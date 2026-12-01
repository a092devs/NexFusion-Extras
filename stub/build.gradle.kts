plugins {
    id("com.android.library")
}

android {
    namespace = "stub"

    sourceSets {
        named("main") {
            java.directories += arrayOf(
                "src/main/java",
                // Extra bundle stubs will be added here as apps are ported
            )
        }
    }
}

androidComponents {
    beforeVariants(selector().all()) { variant ->
        variant.enableAndroidTest = false
    }
}

// Extras stub module