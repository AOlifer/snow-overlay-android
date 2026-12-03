---
name: p0-debug-delivery
description: Собрать и опубликовать диагностический APK Сугробы P0 через GitHub Actions и проверить канал обновлений
---

# Доставка диагностических сборок P0

Применять для `snow-overlay-android` и prerelease `p0-N` из `develop`.
Основной продукт и `master` этим процессом не выпускаются. Владелец — разработчик
проекта. Поручение на публикацию и правила Git — в [AGENTS.md](../../../AGENTS.md).

## Предпосылки

JDK 17, SDK 36/build-tools 36.0.0, wrapper с SHA-256, доступ к Actions и Releases
`AOlifer/snow-overlay-android`. Для CI нужен отдельный стабильный
`P0_DEBUG_KEYSTORE_BASE64` в GitHub Secrets. Ключ не помещается в Git или логи;
его внешняя передача требует соответствующего разрешения. Ошибка доступа
не разрешает обход approval.

## Порядок

1. Прочитать [план проверки](../../../docs/research/p0-first-check.md), проверить
   diff, README и `CHANGELOG.md`. Не объявлять совместимость по компиляции.
2. Выполнить `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
   В PowerShell свойства версии передавать целиком в кавычках:
   `'-Pp0VersionCode=1' '-Pp0VersionName=0.1-p0.1'`.
3. Выполнить `python -B -m unittest discover -s scripts -p 'test_*.py' -v`.
   При наличии actionlint проверить `.github/workflows/p0-debug.yml`.
4. По разрешённому поручению создать русский коммит в `develop` и сделать обычный
   push. Workflow срабатывает на изменения кода/сборки; для новой диагностической
   сборки без изменения кода использовать `workflow_dispatch` на `develop`.
5. Дождаться обоих jobs. Build проверяет тесты, lint, подпись и упаковку; publish
   берёт артефакт этого run, создаёт draft, загружает весь комплект и открывает
   prerelease. Проверять run SHA, вывод шагов и итоговый статус.
   На GitHub Ubuntu runner использовать SDK manager по пути
   `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager`: в PATH он может отсутствовать.
   Для `GITHUB_ACTIONS=true` в settings включено документированное Google зеркало
   Maven Central перед обычным Central: shared runner IP получал HTTP 429.
6. Сверить assets `p0-N`: APK, `build-info.json`, `SHA256SUMS`,
   `signing-certificate.txt`; versionCode/runNumber, sourceSha и хеш APK.
   Публичный сертификат не содержит приватного ключа.
7. Передать ссылку на выпуск и план первой проверки. Обновлятор использует список
   prerelease, а не GitHub `/latest`, который не возвращает prerelease.

## Ошибки и повтор

ApplicationId `ru.sugroby.p0.debug`, версия `0.1-p0.N`, versionCode `N`, tag `p0-N`.
Обновление требует большего versionCode и того же сертификата. При отсутствии
secret workflow прекращается: нельзя незаметно создать другую подпись.
Локальный стандартный debug-ключ может отличаться от ключа CI.

Опубликованный успешный `p0-N` повторно не изменять. Скрипт проверяет совпадение
содержимого при rerun; при конфликте сначала выяснить состояние. Частичный draft
после сбоя не считать опубликованным. Перед повтором проверить tag/source SHA
и существующие assets, не удалять чужой выпуск.

## Проверенность

03.12.2026: локально проверены build/test/lint, тесты упаковки и actionlint.
Доставка проверена на [run 47142093426](https://github.com/AOlifer/snow-overlay-android/actions/runs/47142093426)
и `p0-3`: build/publish прошли, публичный APK скачан и сверен по SHA-256,
сертификат совпал с отдельным ключом P0. По отчёту пользователя P0-3 установка
и включение службы на S26+ выполнены, дерево HOME доступно; опоры и обновление
через приложение пока не подтверждены. Данные и границы опыта — в плане проверки.
Приватные ключи и тестовые каталоги не входят в skill.

Повторная доставка исправления проверена на
[run 47146761706](https://github.com/AOlifer/snow-overlay-android/actions/runs/47146761706)
(`p0-4`): тот же сертификат, более высокий versionCode, метаданные и хеш публичного APK
совпали. Установка именно через обновлятор внутри приложения остаётся
отдельной ручной проверкой; наличие P0-4 на телефоне подтверждено отчётом пользователя.

Раздельная калибровка опубликована в `p0-5`, исходники
`08b24be81859e03a587e87bcd1abd87c6451e3a5`,
[run 47157175784](https://github.com/AOlifer/snow-overlay-android/actions/runs/47157175784).
Локально прошли 55 JVM-тестов и 8 тестов доставки, lint и сборка; оба jobs CI успешны.
Публичный APK скачан повторно, сверены версия, source SHA, размер и `SHA256SUMS`;
`apksigner` подтвердил прежний сертификат. Новый UI и возврат редактора с HOME
ещё требуют проверки на телефоне. Результаты — в
[протоколе калибровки](../../../docs/research/p0-calibration.md).
