# AR View

Android-приложение для AR/VR-очков формата Cardboard: браузер в пространстве,
трекинг рук, 3D-игры и VR-окружения. Пакет `com.arview.cardboard`.

Текущая версия: **1.8.0-beta13** (`versionCode 30`).

## Возможности

- **Браузер** в стерео-окне: WebView, адресная строка, прокрутка жестами,
  экранная клавиатура, изменение размера окна.
- **Трекинг рук** через MediaPipe: две руки, сглаживание, луч-курсор,
  щипок, кулак.
- **Жесты меню:** нижняя панель скрывается и показывается касанием большого и
  мизинца; на ладони появляется круг готовности.
- **Экраны поворачиваются к лицу** при перемещении и остаются вертикальными.
- **Игра «Гора»:** статичная гора из Blender, 45 деревянных ручек, подъём
  следует за движением рук, падение при отпускании обеих рук.
- **PBR-фоны VR:** шесть equirectangular-карт окружения и ползунок затемнения
  фона в отдельной панели «Фон».
- **Режимы AR/VR**, 6DoF через ARCore, 3DoF-резерв, монорежим, IPD,
  дисторсия линз, сведение глаз и настройки размера/положения экранов.
- **Рисование** на виртуальной стене и мини-игры в приложениях.

## Сборка

Требования:

- JDK 17;
- Android SDK с платформой 35 и build-tools 35;
- Gradle 8.9 (обёртка `gradlew` скачает его сама).

PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-17.0.17.10-hotspot'
$env:ANDROID_HOME = 'C:\Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = 'C:\Gradle'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

.\gradlew.bat --no-daemon :app:assembleDebug
```

APK появится в `app/build/outputs/apk/`. `local.properties` в репозиторий не
входит: путь к SDK задаётся через `ANDROID_HOME`/`ANDROID_SDK_ROOT` или
создаётся Android Studio.

### Подпись

Ключ подписи в репозиторий не входит. Для сборки подписанного release:

1. Положите свой keystore в `keystore/arview-demo.jks` (или измените путь в
   `keystore.properties`).
2. Создайте `keystore.properties`:

   ```properties
   storeFile=keystore/arview-demo.jks
   storePassword=...
   keyAlias=...
   keyPassword=...
   ```

3. Соберите `:app:assembleRelease`.

Если `keystore.properties` и файл ключа отсутствуют, debug-сборка
подписывается стандартным debug-ключом Android, а release остаётся без
подписи.

## Структура

- `app/src/main/java/com/arview/cardboard/` — код приложения:
  - `gl/ArRenderer.java` — рендерер AR/VR, UI, руки, фон и браузер;
  - `gl/GameRenderer.java`, `gl/MountainScene.java` — игра «Гора»;
  - `gl/EnvironmentSpec.java` — панель PBR-фонов;
  - `hands/HandTracker.java` — MediaPipe и жесты;
  - `browser/BrowserController.java` — WebView;
  - `camera/`, `telemetry/` — камера и вспомогательные классы.
- `app/src/main/assets/mountain/` — статичная гора, 45 ручек, текстуры.
- `app/src/main/assets/environment/` — шесть PBR-карт и миниатюры.
- `tools/` — скрипты экспорта ассетов из Blender и HDRI.
- `gradle/`, `gradlew`, `gradlew.bat` — Gradle wrapper.

Исходная сцена Blender в репозиторий не включена; её экспортированные ассеты
уже лежат в `app/src/main/assets/mountain/`. Скрипты `tools/` содержат
абсолютные пути локальной машины и нужны для повторного экспорта.

## Технологии

- Java 17, Android SDK 35;
- MediaPipe Tasks Vision 0.10.14;
- Google ARCore 1.49.0;
- Android WebView;
- OpenGL ES 2.0.
