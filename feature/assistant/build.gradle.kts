plugins {
    alias(libs.plugins.bookstore.android.feature)
}

android {
    namespace = "io.github.utshabasak.bookstorebd.feature.assistant"
}

dependencies {
    implementation(libs.androidx.activity.compose)
}
