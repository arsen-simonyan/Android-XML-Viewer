# Сборка

- Kotlin/JVM и Compose Compiler 2.3.0 поддерживают Kotlin metadata Paparazzi.
- В приложении сохранены Compose Multiplatform Desktop 1.7.3, Skiko 0.8.18 и Apache Batik 1.18.
- Сборка требует полный JDK 21 с jpackage и jlink. Maven Central и Google Maven используются при подготовке зависимостей.
- Gradle Wrapper 9.8.0 входит в проект.

```bash
./gradlew test
./gradlew :desktop-app:run
./gradlew :desktop-app:createDistributable
./gradlew :desktop-app:packageDeb       # Linux x86_64
./gradlew :desktop-app:packageDmg       # macOS ARM64 или Intel
# Windows x86_64: gradlew.bat :desktop-app:packageMsi
```

Для DEB необходимы fakeroot и штатные инструменты Debian. Для MSI нужны WiX Toolset, совместимый с jpackage JDK 21, и Windows Script Host. Compose Desktop размещает пакеты в `desktop-app/build/compose/binaries/main/`. Задача `:layout-engine:installDist` собирает отдельный комплект Layoutlib в `layout-engine/build/install/layout-engine/`.

Версия по умолчанию 1.1.0. Передайте `-PappVersion=1.2.3` для другой версии. CI использует суффикс метки `vMAJOR.MINOR.PATCH` для пакетов, ZIP и GitHub Release. Матрица использует ubuntu-24.04, windows-2022, macos-15 (ARM64) и macos-15-intel. Каждая задача запускает тесты, проверяет содержимое пакета и ZIP и составляет SHA-256. Срок хранения промежуточных артефактов один день. [Справочник GitHub-hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
