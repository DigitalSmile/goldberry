pluginManagement {
    plugins {
        id("dev.goldberry.application") version providers.gradleProperty("goldberry.version").get()
    }
    repositories {
        val goldberryRepository = providers.gradleProperty("goldberry.repository")
        if (goldberryRepository.isPresent) {
            exclusiveContent {
                forRepository { maven { url = uri(goldberryRepository.get()) } }
                filter { includeGroupByRegex("dev\\.goldberry(\\..*)?") }
            }
        }
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        val goldberryRepository = providers.gradleProperty("goldberry.repository")
        if (goldberryRepository.isPresent) {
            exclusiveContent {
                forRepository { maven { url = uri(goldberryRepository.get()) } }
                filter { includeGroup("dev.goldberry") }
            }
        }
        mavenCentral()
    }
}

rootProject.name = "hello"
