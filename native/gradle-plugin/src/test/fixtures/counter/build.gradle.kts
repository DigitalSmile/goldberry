plugins {
    id("dev.goldberry.application")
    application
}

dependencies {
    implementation("dev.goldberry:goldberry")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainModule = "com.example.hello"
    mainClass = "com.example.hello.Hello"
}

goldberry {
    packaging {
        name = "Counter"
        identifier = "com.example.counter"
        version = "1.2.0"
        vendor = "Example Software"
    }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
