# Интеграция Paparazzi

Paparazzi 2.0.0-alpha05.1 предоставляет публичный `PaparazziSdk` для Google Layoutlib 16.2.3. Используются JDK 21 и Android API 36. Для динамических XML приложение передаёт каталоги через `Environment`, получает ID через `Resources.getIdentifier()` и получает кадр как `BufferedImage` из `onNewFrame`. Android Gradle Plugin и сборка открываемого проекта не нужны.

Задача `:layout-engine:installDist` собирает JAR движка, framework resources и нативный runtime для архитектуры машины сборки. Комплект включает шрифты и ICU. Процесс получает пути через `paparazzi.layoutlib.resources.root` и `paparazzi.layoutlib.runtime.root`, которые выставляет и официальный Gradle-плагин.

Paparazzi сохраняет Renderer и SessionParamsBuilder в состоянии JVM. Они держат репозиторий ресурсов первого проекта. Для учёта внешних изменений и переключения проектов каждый запрос запускается в новом процессе. Это также отделяет Android-классы и патчи Byte Buddy от Compose Desktop и Skiko. Установленное приложение запускает рабочий процесс собственным launcher и использует Java Runtime из пакета.

ConstraintLayout 2.2.1 используется с core 1.1.1. Сборка берёт классы и ресурсы официального AAR и генерирует R-класс из опубликованного R.txt.

Автономный прототип отрисовал кадр Android 1080 × 1920 в Linux с отключённой сетью и без переменных Android SDK. Проверка нашла 202 176 пикселей включённого блока и 10 470 пикселей текста. Проверка воспроизводится через `packaging/VerifyPng.java`.

- [Исходники Paparazzi](https://github.com/cashapp/paparazzi/tree/2.0.0-alpha05.1)
- [Релиз Paparazzi](https://github.com/cashapp/paparazzi/releases/tag/2.0.0-alpha05.1)
- [Исходники Android Layoutlib](https://android.googlesource.com/platform/frameworks/layoutlib/)
