# VetrOFF Client

Нативный VPN-клиент для Android 10 и новее, ARM64. В отдельном репозитории используется собственный интерфейс VetrOFF. За основу пользовательских сценариев взят [форк Hiddify](https://github.com/SawaMEN/hiddify-app).

Первая сборка хранит несколько локальных профилей, принимает ссылки `vetroff://` вручную и из буфера обмена, позволяет выбрать профиль и запустить системный VPN. VetroffProxy напрямую обрабатывает IPv4 и IPv6 через официальный Android TUN AAR. Android исключает UID клиента из VPN по контракту модуля, чтобы его соединения с сервером проходили по обычной сети. Доступность сервера и прохождение трафика нужно проверять отдельно от запуска локального TUN.

## Официальные релизы

| Протокол | Версия | Интеграция Android |
| --- | --- | --- |
| [VetroffProxy](https://github.com/SawaMEN/VetroffProxy/releases/tag/v0.1.3) | v0.1.3 | Официальный TUN AAR в APK |
| [NaiveProxy](https://github.com/klzgrad/naiveproxy/releases/tag/v154.0.8037.49-5) | v154.0.8037.49-5 | Выбран официальный ARM64-плагин. Адаптер требуется |
| [Sudoku](https://github.com/SUDOKU-ASCII/sudoku/releases/tag/v0.5.2-1) | v0.5.2-1 | Выбран официальный ARM64-клиент. Адаптер требуется |
| [Hysteria2](https://github.com/HyNetworks/hysteria/releases/tag/app/v2.14.0) | 2.14.0 | Выбран официальный ARM64-клиент. Адаптер требуется |
| [Mieru](https://github.com/enfein/mieru/releases/tag/v3.40.0) | v3.40.0 | Выбран официальный ARM64-клиент. Адаптер требуется |

Версии и SHA-256 закреплены в [cores.lock.json](cores.lock.json). Сборка загружает только используемый AAR. Xray и sing-box отсутствуют в сборке.

## Сборка

Нужны JDK 17 или новее, Python 3.11 или новее, Android SDK Platform 35, Build Tools 35.0.0, `zip` и `unzip`.

```sh
export ANDROID_HOME=/path/to/android-sdk
bash tools/build-android.sh
```

Результат — `build/VetrOFF-Android-arm64-debug.apk`. Сборка подписывается отладочным ключом. Для проверки архивов всех пяти протоколов выполните `python3 tools/fetch-cores.py build/cores --all`.

## Оставшиеся работы

- Подключить NaiveProxy, Sudoku, Hysteria2 и Mieru через отдельные адаптеры и транспорт TUN → SOCKS, проверить DNS и доступность TCP/UDP для каждого протокола.
- Добавить подписки с обновлением, импорт QR, выбор и проверку серверов, маршрутизацию, диагностический журнал, настройки и темы.
- Проверить VPN на Android ARM64 с тестовыми серверами, включая смену сети, отказ сервера и отсутствие утечек трафика. Затем собрать релиз с постоянной подписью.
