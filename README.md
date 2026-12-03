# VetrOFF Client

Нативный VPN-клиент для Android 10 и новее, ARM64. Интерфейс разработан для этого репозитория. Пользовательские сценарии ориентированы на [форк Hiddify](https://github.com/SawaMEN/hiddify-app).

Клиент хранит несколько локальных профилей, принимает параметры вручную и из буфера обмена, позволяет выбрать профиль и запустить системный VPN. VetroffProxy напрямую обрабатывает TUN через официальный Android AAR. Остальные протоколы используют отдельные клиенты и мост TUN → SOCKS5. Клиенты с SOCKS5 запускаются на loopback с отдельным паролем на каждую сессию. Android исключает UID клиента из VPN, чтобы соединения с сервером проходили по обычной сети. Xray и sing-box отсутствуют в сборке.

## Протоколы

| Протокол | Официальный релиз | Импорт и сборка Android |
| --- | --- | --- |
| VetroffProxy | [v0.1.3](https://github.com/SawaMEN/VetroffProxy/releases/tag/v0.1.3) | `vetroff://`. Официальный TUN AAR |
| NaiveProxy | [v154.0.8037.49-5](https://github.com/klzgrad/naiveproxy/releases/tag/v154.0.8037.49-5) | `naive+https://` и `naive+quic://`. Исполняемый файл из официального ARM64-плагина. TUN передаёт TCP, DNS обслуживает мост через отображение имён в IP |
| Sudoku | [v0.5.2-1](https://github.com/SUDOKU-ASCII/sudoku/releases/tag/v0.5.2-1) | `sudoku://`. Ядро собрано из исходников официального релиза. Изменения касаются запуска клиента и локального SOCKS5: привязка к loopback, пароль и отключение SOCKS4 и HTTP |
| Hysteria2 | [2.14.0](https://github.com/HyNetworks/hysteria/releases/tag/app/v2.14.0) | `hysteria2://` и `hy2://`. Официальный Android ARM64-бинарник |
| Mieru | [v3.40.0](https://github.com/enfein/mieru/releases/tag/v3.40.0) | Официальная JSON-конфигурация клиента с `profiles` и `activeProfile`. Официальный Android ARM64-бинарник |

Версии и SHA-256 релизных файлов закреплены в [cores.lock.json](cores.lock.json). Мост [hev-socks5-tunnel 2.20.0](https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.20.0) собирается из закреплённого коммита с его подмодулями. Проверка готовности в приложении относится к запуску локального туннеля. Для проверки удалённого сервера нужен реальный трафик.

## Сборка

Нужны JDK 17 или новее, Go 1.27.2, Python 3.11 или новее, Git, Android SDK Platform 35, Build Tools 35.0.0, NDK 29.0.14206865, `zip` и `unzip`.

```sh
export ANDROID_HOME=/path/to/android-sdk
bash tools/build-android.sh
```

Результат — `build/VetrOFF-Android-arm64-debug.apk` с отладочной подписью. Приложение использует отдельный идентификатор пакета `app.vetroff.client.standalone` и устанавливается рядом с клиентом из форка Hiddify. Исходники адаптации Sudoku со сборкой публикуются как `build/sudoku-v0.5.2-1-android-source.tar.gz`. Исходники Mieru доступны на [соответствующем релизном теге](https://github.com/enfein/mieru/tree/v3.40.0).

## Оставшиеся работы

- Проверить пять протоколов на физическом Android ARM64. Проверить подключение к серверам, DNS, IPv6, UDP там, где он предусмотрен, смену сети и остановку при обрыве.
- Добавить обновление подписок, импорт QR, выбор и проверку серверов, маршрутизацию, диагностический журнал, настройки и темы.
- Собрать релиз с постоянной подписью.
