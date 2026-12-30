plugins {
    id("com.android.application") // AGP 9부터 Kotlin 지원 내장
}

android {
    namespace = "com.parkingfloor"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.parkingfloor"
        minSdk = 34 // 갤럭시 Z 폴드6 출시 버전(Android 14)
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
