pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
// Имя проекта по заданию: pz10[Фамилия][код группы]
rootProject.name = "pz10_Familiya_Gruppa"
include(":app")
