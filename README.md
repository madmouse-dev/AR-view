# AR View

Android-приложение для AR/VR-очков формата Cardboard: браузер в пространстве,
трекинг рук, 3D-игры и VR-окружения. Пакет `com.arview.cardboard`.

Текущая версия: **1.9.0-beta1** (`versionCode 31`).

## Возможности

- **Браузер** в стерео-окне: WebView, адресная строка, прокрутка жестами,
  экранная клавиатура (русская и английская).
- **Трекинг рук** через MediaPipe: две руки, фильтр One Euro с предсказанием,
  луч-указатель, щипок, кулак.
- **Док** внизу: браузер, приложения, фон, настройки. Скрывается касанием
  большого и мизинца, в играх сворачивается в полоску.
- **Управление без рук:** взглядом и тапом в очках или просто пальцем по экрану.
- **Игры:** "Гора" (45 деревянных ручек, подъем за движением рук), "Кубики", "Тир".
- **PBR-фоны VR:** шесть карт окружения и затемнение фона.
- **Режимы AR/VR**, 6DoF через ARCore, 3DoF-резерв, монорежим, IPD,
  дисторсия линз, сведение глаз и настройки размера/положения окон.
- **Рисование** на виртуальной стене.

## Управление

| Что | Рукой | Без рук, в очках | Без очков |
|---|---|---|---|
| Навести | рука смотрит на кнопку | взгляд | - |
| Нажать | свести большой и указательный | тап по экрану или громкость + | тап |
| Листать, двигать, рисовать | свести и вести | держать и вести головой | вести пальцем |
| Скрыть или вернуть меню | подержать большой и мизинец вместе | посмотреть в сторону и тапнуть | - |
| Окна к себе | кнопка с прицелом | громкость - | кнопка с прицелом |
| Выйти | крайняя кнопка дважды | долгая громкость - | крайняя кнопка дважды |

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

Тесты: `gradlew.bat :app:testDebugUnitTest`. Заодно они рисуют все окна в
`app/build/previews/`, удобно смотреть вид без телефона.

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
  - `MainActivity`, `SettingsActivity`, `VrActivity` - экраны телефона и запуск VR;
  - `tracking/` - история поворотов головы и общие часы кадров;
  - `hands/` - MediaPipe, закрепление рук за слотами, фильтр, жесты;
  - `input/HandPointer` - луч от руки;
  - `camera/` - Camera2 (когда нет ARCore) и перевод YUV для MediaPipe;
  - `gl/ArRenderer` - кадр: поза, руки, указатель, сцена, линзы;
  - `gl/Shell` - окна, док, наведение и нажатия;
  - `gl/GameRenderer`, `gl/MountainScene` - игры;
  - `ui/` - рисование окон, общий вид в `Theme`, список настроек в `SettingItem`;
  - `browser/` - WebView, клавиатура, стартовая страница и справка.
- `app/src/test/` - юнит-тесты и превью окон.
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
