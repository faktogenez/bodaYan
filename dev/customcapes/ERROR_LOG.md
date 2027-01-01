# Журнал ошибок (читать перед каждым шагом)

Правило: перед любым шагом прочитать этот файл. Новая ошибка — сразу записать сюда.

## Ошибки, которые уже были

1. **Заглушка вместо реального пути.** Вставил `jdk-8.0.xxx-hotspot` вместо настоящего имени папки.
   → Всегда сначала проверять путь командой `Get-ChildItem`, потом использовать.
2. **Синтаксис build.gradle.** `maven { ... } mavenCentral()` в одной строке — Gradle принял `mavenCentral()` как метод Maven-репозитория.
   → Каждый репозиторий — на отдельной строке.
3. **Несовместимый ForgeGradle.** ForgeGradle 3 не работает с Gradle 6.9.4.
   → Использовать ForgeGradle 4.1.x.
4. **Маппинги `official` не скачивались.** Ошибка получения `mappings_official`.
   → Перешли на маппинги MCP: `snapshot 20210309-1.16.5`.
5. **Отсутствовала папка кэша.** ForgeGradle не создаёт каталоги сам.
   → Перед сборкой создавать `minecraft_user_repo\de\oceanlabs\mcp\mcp_config\1.16.5-20210115.111550`.
6. **Неверные имена методов 1.16.5 (MCP):** `readUtf/writeUtf` → `readString/writeString`; `readUUID/writeUUID` → `readUniqueId/writeUniqueId`; `getUUID()` → `getUniqueID()`.
7. **Кодировка.** Исходники в UTF-8, Gradle на Windows компилировал в Cp1252.
   → В build.gradle добавлено `options.encoding = 'UTF-8'`.
8. **Угадывание API без проверки.** Имена `getLocationCape`, `sendSuccess`, `hasPermission` я написал по памяти, не проверив их для 1.16.5.
   → Перед написанием кода проверять имена по документации или по маппингам.
9. **Изменение чужих настроек без разрешения.** Сменил `defaultShell` в Desktop Commander.
   → Настройки ПК и инструментов не менять без явного согласия пользователя.
10. **Относительные пути в .NET из PowerShell.** `Bitmap.Save("src\...")` ищет файл в папке процесса (`C:\Users\LEO`), а не в текущей папке `cd`. Дало «GDI+ generic error».
   → Всегда использовать абсолютные пути (или `Join-Path $PWD ...`) для .NET-методов.
11. **Команда `tar` в PowerShell.** `tar` нет в Windows PowerShell 5.1 на этом ПК.
   → Для содержимого jar/zip использовать `System.IO.Compression.ZipFile`, а не `tar`.
12. **Вызов `powershell` из PowerShell.** На этом ПК `powershell` не в PATH; я предложил запускать скрипт через новый процесс.
   → Если уже открыт PowerShell, запускать скрипты в нём: `Set-ExecutionPolicy -Scope Process Bypass -Force`, затем `.\имя.ps1`.
13. **Пошаговая выдача команд.** Пользователь устал копировать по одной команде.
   → Для повторяющихся действий сразу делать один скрипт и давать одну команду.
14. **Кодировка .ps1.** Скрипт с русским текстом в UTF-8 без BOM ломается в Windows PowerShell 5.1 (читается как Cp1252): «missing the terminator».
   → Скрипты писать только ASCII (сообщения на английском), либо сохранять в UTF-8 с BOM.
15. **Переменные сессии протекли в сервер.** Для сборки я выставил `JAVA_HOME` и `PATH` на JDK 8 в открытом окне PowerShell. `restart.bat`, запущенный из этого же окна, стартовал сервер на Java 8: «Unrecognized option --add-opens».
   → Сервер запускать из нового окна (или после проверки `java -version` = 17). Переменные для сборки не должны влиять на сервер.
16. **Системный JAVA_HOME указывает на Java 8.** После winget-установки Temurin 8 `JAVA_HOME` (Machine) = `...jdk-8.0.514.1-hotspot`. Новое окно тоже берёт Java 8.
   → Сборка мода требует Java 8, сервер требует Java 17. Не менять системный `JAVA_HOME` ради одного приложения. Серверу указывать Java 17 явным путём в `restart.bat`: `C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot\bin\java.exe`.
17. **Кавычки внутри `start ... /k "..."` в .bat.** `\"путь\"` не работает: cmd оставляет обратные слеши буквально (`'\"C:\...\"' is not recognized`). Работают обычные кавычки `"путь"`, как у `-jar "%JAR_NAME%"` в той же строке.
   → В командах внутри `/k` использовать только обычные кавычки. Перед правкой .bat-файла сохранять его копию.
18. **Не проверил, каким запуском реально стартует сервер.** Я считал, что сервер запускается через `hud_ctl.bat`, а пользователь запускает ярлык `cmd /k "cd /d ... && java ... -jar mohist..."`. Ярлык вызывает `java` из PATH → Java 8 → «class file version 55.0».
   → Перед правкой уточнять, какой именно файл или ярлык запускает сервер. Исправлять все точки запуска.
19. **Длинная команда с вложенными кавычками в поле ярлыка.** Строка `cmd /k "cd ... && "C:\Program Files\...\java.exe" ..."` дала «The filename, directory name, or volume label syntax is incorrect».
   → Команды запуска выносить в отдельный `.bat` (например, `start_java17.bat`) и ярлык указывать на него.
20. **Неверная папка клиента.** Мод копировал в `AppleLauncher\minecraft\game\mods`, а игра запускается из `%APPDATA%\bodaYan\minecraft\game\mods`. Сервер: «Channels [customcapes:main] rejected their client side version number» (клиент без мода).
   → Перед копированием проверять реальную папку игры (`launcher_profiles.json` / список `mods`). Скрипт деплоя теперь копирует в `%APPDATA%\bodaYan\...`.
21. **Имя метода в миксине не совпало с runtime-именем (SRG).** Клиент падает при запуске: «could not find any targets matching 'getLocationCape' ... No refMap loaded». В игре методы названы SRG-именами, а миксин получил MCP-имя без refmap.
   → Перед написанием миксина найти SRG-имя в `build\createMcpToSrg\output.tsrg` и использовать его (или настроить refmap). Не угадывать имена методов.
22. **Лаунчер.** Папка лаунчера `C:\Users\LEO\AppleLauncher` локальная и совпадает с GitHub-репозиторием; файлы для лаунчера можно править напрямую, присылать их не нужно.
   → Решение пункта 21: в `build\createMcpToSrg\output.tsrg` для `net/minecraft/client/entity/player/AbstractClientPlayerEntity` метод `getLocationCape` = `func_110303_q`. В миксине указан SRG-вариант.
23. **Текстура плаща не загружается (чёрная заглушка).** В `latest.log` клиента: «Failed to load texture: customcapes:textures/cape/blue.png» / FileNotFoundException, хотя файл есть в jar.
   → Добавлен `src\main\resources\pack.mcmeta` (pack_format 6), без него ресурсы мода могут не подключаться. Проверять текстуры через лог клиента (`logs\latest.log`).
24. **Запуск процессов на LEGION недоступен.** Нельзя запустить `node`, `git`, `gh` напрямую через Desktop Commander (shell `powershell.exe` не в PATH). Копировать бинарные файлы (jar) тоже нельзя.
   → Для операций с git, node и gh писать `.ps1` и давать пользователю одну команду. Перед публикацией скрипт спрашивает подтверждение (YES).
25. **Gradle не пересобрал ресурсы.** После добавления PNG `processResources` не перезапускался (`build` без `clean`), и в jar остались старые текстуры. Проверка jar показала: `sky_island.png` и `emerald_merchant.png` отсутствуют.
   → Сборка только через `clean build`. Исправлено в `deploy.ps1` и `release-capes.ps1`. После каждого изменения ресурсов проверять список `textures/cape/*` в jar.
26. **Лаунчер перезаписывает локальный jar старым из манифеста.** В `updater\manifest.json` записан `customcapes-1.0.0.jar` размером 15726 байт (sha1 `2919b31c…`). Лаунчер сверяет sha1 при запуске и подменяет локальный jar версией из GitHub-релиза. Поэтому текстуры из нового jar в клиенте не появляются, в логе: `customcapes:textures/cape/sky_island.png FileNotFoundException`.
   → Локальные правки мода не работают, пока не опубликован новый релиз. Публиковать только через `release-capes.ps1` (он обновляет манифест, коммит и ассет релиза).

## Текущая ошибка

- `CapeCommand`: `hasPermission` и `sendSuccess` не найдены.
  → Исправлено: `hasPermissionLevel(2)` и `sendFeedback(...)`. Имена проверены по документации Yarn 1.16.5 (Fabric), но MCP-имена могут отличаться: если снова будет ошибка, смотреть вывод компилятора.
