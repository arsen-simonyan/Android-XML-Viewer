# Android XML Viewer

Автономное desktop-приложение для Android Layout, Drawable и других XML-ресурсов. Android Layout отрисовывается в Layoutlib через Paparazzi. Для Vector Drawable, преобразуемых в SVG, используется исходный конвертер. SVG отображается через Apache Batik.

Откройте XML и SVG через **File → Open Files**, перетащите несколько файлов или передайте пути установленному приложению. Через **File → Open Project Folder** можно открыть дерево файлов. Поддерживаются вкладки, режимы Preview, XML Source и Split и обновление при изменении файлов.

В [samples/demo/res](samples/demo/res) есть примеры Layout, Drawable, Values и Menu. Для Android TV откройте `layout/focus_tv.xml`, выберите TV-профиль, компонент **Button #tv_action** и состояние **Focused** в **Android settings**.

Установщик и ZIP включают Java Runtime, Paparazzi, Layoutlib, ресурсы Android, шрифты и нативные библиотеки. После установки приложение работает без сети.

## Сборка

Задайте `JAVA_HOME` на полный JDK 21, затем запустите:

```bash
./gradlew :desktop-app:run
./gradlew test
```

В Windows используйте `gradlew.bat`. Установщики собираются на целевых ОС. [Инструкция по сборке](docs/BUILD.md)

- [Архитектура](docs/ARCHITECTURE.md)
- [Интеграция Paparazzi](docs/PAPARAZZI-INTEGRATION.md)
- [Разрешение ресурсов](docs/RESOURCE-RESOLUTION.md)
- [Системная интеграция](docs/PLATFORM-INTEGRATION.md)
- [Тестирование](docs/TESTING.md)
- [Известные ограничения](docs/KNOWN-LIMITATIONS.md)
- [Сторонние компоненты и лицензии](THIRD-PARTY-NOTICES.md)
