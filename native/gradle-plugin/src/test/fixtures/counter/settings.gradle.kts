pluginManagement {
    plugins {
        id("dev.goldberry.application") version providers.gradleProperty("goldberry.version").get()
    }
    repositories {
        val pluginRepository = providers.gradleProperty("goldberry.pluginRepository")
            .orElse(providers.gradleProperty("goldberry.repository"))
        if (pluginRepository.isPresent) {
            exclusiveContent {
                forRepository { maven { url = uri(pluginRepository.get()) } }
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
