# DSP — Digital Sound Processing for Android

**DSP** is an Android application for audio processing, sound customization and integration with compatible automotive audio systems.

The project brings together an in-app audio player, online playback, audio-processing tools and experimental hardware integrations. Some capabilities depend on the Android version, device firmware, available permissions and connected audio hardware.

> **Current project version:** 1.0.92 (build 185)  
> **Package:** `app.carsound`  
> **Minimum Android version:** Android 10 (API 29)

## Project

DSP aims to provide more control over audio playback and sound processing on Android devices, including compatible Android head units. It combines software audio processing with interaction with supported audio hardware where the device allows it.

### Main capabilities

- Audio processing and sound customization.
- Built-in audio player.
- Online audio playback.
- Support for available Android audio paths and processing routes.
- Integration with compatible automotive DSP hardware.
- Optional advanced access modes using Root, Shizuku or ADB for supported operations.
- Experimental hardware and software integrations.

Not every capability is available on every device. Audio capture, modification and routing may be limited by Android, the device firmware, its audio architecture, permissions or connected hardware.

## Compatibility

| Requirement | Details |
| --- | --- |
| Platform | Android |
| Minimum Android version | Android 10 (API 29) |
| Package name | `app.carsound` |
| Project version | 1.0.92 |
| Build number | 185 |

DSP is developed for Android phones and compatible Android head units. Verify hardware-specific functionality on the target device; compatibility is not guaranteed for every model or firmware.

## Advanced access

Some optional features may require additional system access, depending on the operation and device:

- **Root** — for operations that require elevated system privileges.
- **Shizuku** — for supported privileged operations without traditional root access.
- **ADB** — for debugging, configuration and supported system-level operations.

These methods are not interchangeable, and their availability varies. DSP does not guarantee that every audio stream or system audio path can be captured or modified on every Android device.

## Installation

1. Download the APK from the [project repository](https://github.com/vlad6660/DSP/blob/main/DSP_1.0.92.apk) or a project release, if available.
2. Install it on an Android device. Android may ask you to allow installation from the selected source.
3. Grant only the permissions needed for the features you use.
4. Configure the available playback and audio-processing options.

Only install APKs from a source you trust. Check that you have the right to use and redistribute any downloaded build.

## Source code

The repository contains the Android project source and related documentation. Its current top-level structure includes:

- `app/` — Android application module.
- `site_server/` — website-related project files.
- `build.gradle.kts`, `settings.gradle.kts`, and `gradle.properties` — Gradle project configuration.
- `tools_autoeq_build.py`, `tools_opra_build.py` — project build/helper scripts.
- `ARCHITECTURE.md`, `PROCESSING_MAP.md`, `AUDIT_MAP.md`, `AUDIT_SPEC.md`, and `CHANGES.md` — architecture, processing, audit and change documentation.

The source is provided for project inspection and development. Check applicable rights and third-party notices before reusing or redistributing code, assets or other materials.

## Project links

- GitHub repository: https://github.com/vlad6660/DSP
- Project website: https://dsp-car.vercel.app/
- 4PDA discussion and DRIVE2 publications: see the project owner's respective pages.

## Development status

DSP is under active development. Audio processing, hardware compatibility, routing and integration features may change between versions. Some functionality is experimental and may require testing on specific devices.

Bug reports, compatibility feedback and technical suggestions are welcome through the repository's [Issues](https://github.com/vlad6660/DSP/issues), if enabled.

---

# DSP — цифровая обработка звука для Android

**DSP** — приложение для Android, предназначенное для обработки звука, управления воспроизведением и интеграции с совместимыми автомобильными аудиосистемами.

Проект объединяет встроенный музыкальный плеер, онлайн-воспроизведение, инструменты обработки звука и экспериментальную интеграцию с аудиооборудованием. Доступность функций зависит от версии Android, прошивки устройства, разрешений и подключённого оборудования.

> **Текущая версия проекта:** 1.0.92 (сборка 185)  
> **Пакет:** `app.carsound`  
> **Минимальная версия Android:** Android 10 (API 29)

## Возможности

- Обработка и настройка звука.
- Встроенный музыкальный плеер.
- Онлайн-воспроизведение.
- Работа с доступными аудиомаршрутами Android.
- Интеграция с совместимыми автомобильными DSP-системами.
- Дополнительные режимы доступа через Root, Shizuku и ADB для поддерживаемых операций.
- Экспериментальная поддержка оборудования и различных конфигураций Android.

Не все функции доступны на каждом устройстве. Возможности захвата, обработки и маршрутизации звука могут ограничиваться Android, прошивкой, аудиоархитектурой устройства, разрешениями или подключённым оборудованием.

## Совместимость

| Требование | Значение |
| --- | --- |
| Платформа | Android |
| Минимальная версия Android | Android 10 (API 29) |
| Имя пакета | `app.carsound` |
| Версия проекта | 1.0.92 |
| Номер сборки | 185 |

DSP разрабатывается для Android-смартфонов и совместимых автомобильных головных устройств. Совместимость аппаратных функций следует проверять на целевом устройстве; она не гарантируется для каждой модели и прошивки.

## Расширенный доступ

Для некоторых дополнительных функций в зависимости от операции и устройства может потребоваться системный доступ:

- **Root** — для операций, требующих повышенных системных привилегий.
- **Shizuku** — для поддерживаемых привилегированных операций без традиционного root-доступа.
- **ADB** — для отладки, настройки и поддерживаемых системных операций.

Эти способы не всегда взаимозаменяемы. DSP не гарантирует, что на любом Android-устройстве можно захватить или изменить каждый аудиопоток либо системный аудиомаршрут.

## Установка

1. Скачайте APK из [репозитория проекта](https://github.com/vlad6660/DSP/blob/main/DSP_1.0.92.apk) или из релиза проекта, если он опубликован.
2. Установите приложение на Android-устройство. Android может запросить разрешение на установку приложений из выбранного источника.
3. Выдавайте только разрешения, необходимые для используемых функций.
4. Настройте доступные параметры воспроизведения и обработки звука.

Устанавливайте APK только из источника, которому доверяете. Убедитесь, что у вас есть право использовать и распространять выбранную сборку.

## Исходный код

В репозитории находятся исходный код Android-проекта и сопутствующая документация. Основные элементы структуры:

- `app/` — модуль Android-приложения.
- `site_server/` — файлы, связанные с сайтом.
- `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` — конфигурация Gradle-проекта.
- `tools_autoeq_build.py`, `tools_opra_build.py` — вспомогательные скрипты проекта.
- `ARCHITECTURE.md`, `PROCESSING_MAP.md`, `AUDIT_MAP.md`, `AUDIT_SPEC.md`, `CHANGES.md` — документация по архитектуре, обработке, аудиту и изменениям.

Исходный код предоставлен для ознакомления и разработки. Перед повторным использованием или распространением кода, ресурсов и других материалов проверьте применимые права и уведомления о сторонних компонентах.

## Ссылки

- Репозиторий GitHub: https://github.com/vlad6660/DSP
- Сайт проекта: https://dsp-car.vercel.app/
- Обсуждение на 4PDA и публикации на DRIVE2: см. страницы проекта владельца.

## Статус разработки

DSP активно развивается. Обработка звука, совместимость с оборудованием, маршрутизация и интеграции могут меняться между версиями. Некоторые функции являются экспериментальными и могут требовать проверки на конкретных устройствах.

Сообщения об ошибках, отзывы о совместимости и технические предложения можно отправлять через [Issues](https://github.com/vlad6660/DSP/issues), если они включены в репозитории.

**DSP — больше контроля над звуком Android.**
