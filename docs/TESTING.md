# Тестирование

`./gradlew test` запускает 6 исходных тестов Vector Drawable и SVG и 8 проверок реальных кадров Android Layoutlib. Тесты анализируют пиксели текста, фона, вложенных layout и Drawable. Проверки также охватывают смену проекта, повторный рендер после правки, Android TV focus, изменение темы и локали, ресурсы при нестандартной DPI, некорректный XML и отсутствующие ресурсы.

Для DEB запустите `packaging/smoke-unix.sh path/to/package.deb`. Скрипт проверяет Desktop Entry, содержимое пакета, запускает приложение в сетевой изоляции без JAVA_HOME и переменных SDK и анализирует PNG. На macOS этот скрипт монтирует DMG. Windows workflow устанавливает MSI, проверяет Open With и PNG и удаляет пакет.

В GUI откройте два файла из samples, проверьте Preview, XML Source и Split, измените XML на диске и вызовите PNG-экспорт. Для фокуса Android TV откройте `layout/focus_tv.xml`, выберите TV-профиль, Button и Focused.
