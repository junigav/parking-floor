plugins {
    id("com.android.application") // AGP 9부터 Kotlin 지원 내장
}

android {
    namespace = "com.parkingfloor"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.parkingfloor"
        minSdk = 30 // Android 11 이상: 노트20(테스트폰, 최대 Android 13), Z 폴드6
        targetSdk = 37
        versionCode = 5
        versionName = "0.4.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // 단위 테스트용(기기에는 내장)
}
