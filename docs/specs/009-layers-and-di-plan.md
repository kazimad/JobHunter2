# 009. План: слои Domain, Data, Presentation и Metro DI

- **Статус:** принят автором 2026-12-30, выполнен 2026-12-30
- **Поведение приложений не меняется.** Поэтому новой спеки нет, есть только этот план

## 1. Цель и границы

1. Код клиентов лежит в папках `domain`, `data`, `presentation`. Тест не даёт слоям смешаться.
2. Объекты создаёт Metro. Ручной `ClientContainer` исчезает.

**Входит:** `:client`, `:androidApp`, `:iosClient`, `iosApp`.

**Не входит:** `:server` и остальные модули, новые функции, новые Gradle-модули для слоёв, изменения схемы базы.

## 2. Решения

| Вопрос | Решение | Почему |
|---|---|---|
| Порядок | Проба Metro, потом слои, потом Metro | Слои дают интерфейсы. Граф пишем один раз, сразу для них |
| Структура папок | Сначала слой, внутри функция: `domain/outbox`, `data/outbox` | Так сформулирована задача |
| Чем разделены слои | Пакеты и тест на импорты | Модули усложнят Swift export. Разработчик один (ADR-016) |
| Где Domain | Только в `:client` | Вся логика уже общая (ADR-038). В `:androidApp`, `:iosClient` и `iosApp` остаются Data и Presentation |
| Модели `:shared` в Domain | Разрешены | `Vacancy`, `Facts`, `Criteria` это контракт с сервером. Копия этих классов ничего не даёт |
| Таблицы Room в Domain | Запрещены | `SavedApplication`, `OpenApplication`, `Outgoing` делим на модель и строку таблицы |
| Версия Metro | 1.6.1 | Первая версия с модулем для Kotlin 2.5.0 |
| Где граф | `ClientGraph` в `:client`, части платформы приходят в фабрику | Граф из другого модуля не видит `internal`-конструкторы ViewModel |
| Граф Android | `AndroidGraph` в `:androidApp` создаёт части Android и `ClientGraph` | `JobHunterApp` перестаёт собирать объекты руками |
| `@Contributes…` | Не используем, связи пишем в графе через `@Binds` и `@Provides` | Связей мало. Такие файлы Metro перекомпилирует при каждой сборке |
| `metrox-viewmodel` | Не берём | 8 ViewModel граф отдаёт сам, iOS вызывает их через `PhoneClient` |
| `metrox-android` | Не берём | Нужен API 28, у нас `minSdk` 26 |

Решения записаны в ADR-044 (слои) и ADR-045 (Metro). ADR-045 заменяет слова «no library» в ADR-018 и ADR-038.

## 3. Слои

**Правила импортов.** Их проверяет `LayersTest` в `:client`, без новой библиотеки.

| Слой | Может видеть | Не может видеть |
|---|---|---|
| `domain` | `:shared`, coroutines, datetime, `@Inject` и `@SingleIn` | `data`, `presentation`, Room, Ktor, lifecycle |
| `data` | `domain`, Room, Ktor, службы системы | `presentation` |
| `presentation` | `domain`, lifecycle, Compose | `data` |
| `di` и точки входа | всё | |

### `:client`, пакет `com.jobhunter2.app`

| Слой | Что туда попадает |
|---|---|
| `domain` | `Account`, `DataDeletion`, `Reminders`, `NextStep`, `ApiResult`, `ApiFailure`, `OutgoingStatus`, `SessionStore`, `GoogleAccounts`, `StepNotice`, модели `SavedApplication`, `OpenApplication`, `Outgoing`, новые интерфейсы |
| `data` | `JobHunterApi`, `AppDatabase`, оба DAO, строки таблиц, `ReadAgain`, реализации репозиториев и очереди |
| `presentation` | 8 ViewModel, `MviViewModel`, `Sections`, `CriteriaForm`, `FactWords`, `Words`, `navigation`, `SharedText` |
| `di` | `ClientGraph`, `ClientBindings` |

**Новые интерфейсы в `domain`:**

| Интерфейс | Зачем |
|---|---|
| `ApplicationRepository`, `Outbox` | Сейчас это классы, которые знают Room и Ktor |
| `ProfileRepository` | `ProfileViewModel`, `CriteriaViewModel` и `CvViewModel` сейчас ходят в `JobHunterApi` напрямую |
| `SignInServer` | `Account` сейчас знает `JobHunterApi` |
| `ReminderStore` | `Reminders` сейчас знает `ApplicationDao` |
| `Network`, `SendingSchedule`, `ReminderSchedule` | Сейчас это лямбды. У разных зависимостей один тип `() -> Unit`, граф их не различит |

`AnalysisViewModel` тоже ходит в `JobHunterApi`. Запросы «сравнить», «заменить текст», «повторить» переезжают в `ApplicationRepository`.

### Остальные клиенты

| Клиент | `data` | `presentation` | Остаётся на месте |
|---|---|---|---|
| `:androidApp` | `EncryptedSessionStore`, `SessionCipher`, `PhoneGoogleAccounts`, `ShownActivity`, `OutboxWorker`, `ReminderWorker`, `ClockReceiver`, `Crashes` | Экраны, `navigation`, `theme`, `ui`, `ShareActivity`, `StepNotification` | `JobHunterApp`, `MainActivity` |
| `:iosClient` | `SessionVault`, `DeletionMark` | `EnumSets`, `FactLines` | `PhoneClient` |
| `iosApp/App` | `PhoneGoogleAccounts` | Экраны, `Navigator`, `RootView` | `AppDelegate`, `JobHunterApp`, `DebugLaunch` |
| `iosApp/Common` | `SessionKeychain`, `PhoneNetwork`, `SendingTask`, `Settings` | `Ui`, `Vacancy`, `Paste`, `StepNotification`, `Live`, `SharedText`, `NotificationAccess` | `KotlinNames`, `MakeClient` |
| `iosApp/Share` | | `ShareWindow`, `ShareViewController` | `NoGoogle` |

Папки `App`, `Common`, `Share` остаются: по ним Xcode делит файлы между целями. Проект Xcode менять не нужно.

## 4. Где можно сломать

| Риск | Что делаем |
|---|---|
| **Swift export и код Metro.** В документации Metro о нём нет ни слова | T62 проверила: Swift не меняется. Граф, фабрики и новые интерфейсы графа не видны в Swift |
| **Имена для Swift.** Swift видит пакеты Kotlin, 18 файлов пишут `App.<пакет>` | Правим `KotlinNames.swift` и эти файлы в одном коммите с переездом |
| **Функции-расширения для Swift.** Swift export делает из них методы, только когда они лежат в корневом пакете модуля | `has` и `hasRemoved` переехали в `presentation`. Swift вызывает их так: `Ios.presentation.has(form, mode: …)` |
| **Схемы Room.** Папка схем названа по полному имени `AppDatabase` | Переименовываем папку вместе с классом. `identityHash` в `4.json` не меняется, миграция не нужна |
| **WorkManager.** Полное имя класса лежит в его базе. После переезда старая задача не запустится | Своя `WorkerFactory` знает старые и новые имена. Она же передаёт зависимости в конструктор. Стандартный запуск WorkManager отключаем в манифесте |
| **Сохранённый стек экранов.** В нём лежат полные имена классов `Screen` | `@SerialName` со старыми именами |
| **Иконка приложения.** Лаунчер помнит имя `MainActivity` | `MainActivity` не переезжает |
| **Старт напоминаний.** `reminders.follow()` запускается вместе с репозиторием | Оставляем это в `@Provides` для `ApplicationRepository` |
| **Цикл `Account` → `resume()` → контейнер** | `resume()` выносим в отдельный класс `AppResume` |
| **R8.** С AGP 9.5 был сбой на коде Metro | T62 проверила: на AGP 9.3.0 release собирается |

## 5. Задачи

После каждой задачи приложения работают как раньше, проверки из раздела 6 зелёные.

| ID | Задача | Готово, когда | Зависит от | Размер |
|---|---|---|---|---|
| T62 | **Сделано 2026-12-30.** Проба Metro в отдельной ветке: граф в `:client`, одна ViewModel с параметром, вызов из Swift | Есть ответы: собирается ли Swift export, Room с KSP, release с R8 | – | S |
| T63 | **Сделано 2026-12-30.** Интерфейсы и модели Domain, без переезда файлов | ViewModel не импортируют `JobHunterApi` и Room. Тесты зелёные | – | L |
| T64 | **Сделано 2026-12-30.** Переезд `:client` по слоям, папка схем, `@SerialName`, `LayersTest`, имена в Swift | `identityHash` тот же, миграции 1→4 проходят, `LayersTest` ловит чужой импорт | T63 | M |
| T65 | **Сделано 2026-12-30.** Переезд `:androidApp`: манифест, `WorkerFactory` | Задача старой версии выполняется после обновления | T64 | M |
| T66 | **Сделано 2026-12-30.** Переезд `:iosClient` и `iosApp` | Тесты `Tests` и `UITests` зелёные | T64 | M |
| T67 | **Сделано 2026-12-30.** `ClientGraph` вместо `ClientContainer` | `ClientContainer` удалён, `ClientGraphTest` открывает все 8 экранов | T62, T64 | M |
| T68 | **Сделано 2026-12-30.** `AndroidGraph`, зависимости workers через конструктор | `JobHunterApp` создаёт только граф | T65, T67 | S |
| T69 | **Сделано 2026-12-30.** ADR-044, ADR-045, ARCHITECTURE, DEVELOPMENT, ROADMAP | Документы описывают слои и граф | T68, T66 | S |

**Что показала T62.** Код пробы лежит в ветке `t62-metro-spike`. В основную работу он не идёт.

| Вопрос | Ответ |
|---|---|
| Собирается ли Metro 1.6.1 с Kotlin 2.5.0, Room 3 и KSP в одном модуле | Да, для Android и iOS, без особых настроек |
| Работает ли Swift export | Да. `Client.swift` и `Phone.swift` до и после Metro совпадают байт в байт |
| Работает ли ViewModel с параметром из Swift | Да: `@AssistedInject` и `internal`-фабрика. `PhoneClient` не изменился |
| Нужны ли аннотации для параметров по умолчанию | Нет. Для `clock` и `time` Metro берёт значения из конструктора |
| Собирается ли release с R8 | Да. Размер вырос на 0,7 КБ |
| Один ли объект получают разные потоки на iOS | Да, проверено тестом: 8 потоков, 200 графов |

- Проба поймала ошибку из раздела 4. `follow()` запускался в `ClientContainer`, а ViewModel брали репозиторий из графа. Напоминания молча не
  планировались. Нашли это только тесты Swift. Теперь `follow()` запускает `@Provides`, и на это есть тест Kotlin. T67 берёт его себе.
- До пробы тесты прошли на AGP 9.3.0 без изменений: 170 и 172 теста `:client`, 11 `:iosClient`, 46 тестов приложения iOS.

- Переезд файлов идёт через `git mv` отдельным коммитом, без других правок. Так история файлов сохраняется.
- Если T62 провалится, задачи T63–T66 остаются в силе. `ClientContainer` тогда переезжает в `di`.

## 6. Проверка

| Что | Команда | Когда |
|---|---|---|
| Сборка, тесты JVM, ktlint, lint | `./gradlew build :androidApp:assembleDebugAndroidTest` | Каждая задача |
| Общий код на iOS | `./gradlew :shared:iosSimulatorArm64Test :client:iosSimulatorArm64Test :iosClient:iosSimulatorArm64Test` | Каждая задача |
| Приложение iOS | `xcodebuild test`, цель `Tests` (docs/DEVELOPMENT.md) | T62, T64, T66, T67 |
| Экраны iOS | `xcodebuild test`, цель `UITests` | T66, T67 |
| Экраны Android | `./gradlew :androidApp:connectedDebugAndroidTest` | T64, T65, T68 |
| Обновление Android | Поставить старую версию, сохранить вакансию без сети, поставить новую поверх | T65 |

Release собираем в T62 и T68: `./gradlew :androidApp:assembleRelease`.

Сервер удалён (ADR-042). Путь с настоящим сервером проверяем на локальном: `./gradlew :server:run`.

## 7. До начала

1. Закоммитить ADR-043 и AGP 9.3.0. Сейчас они лежат в рабочей копии ветки `t48-client`.
2. Прогнать тесты iOS на AGP 9.3.0. ADR-043 говорит, что их не запускали. Без этого непонятно, что сломала новая работа.
3. Создать ветку от этого коммита.
4. Android Studio: в Registry поставить `kotlin.k2.only.bundled.compiler.plugins.enabled` = `false`. Иначе редактор не покажет ошибки Metro. На сборку
   это не влияет.

## 8. Источники о Metro

- [Совместимость с Kotlin](https://zacsweers.github.io/metro/latest/compatibility/), [установка](https://zacsweers.github.io/metro/latest/installation/),
  [KMP](https://zacsweers.github.io/metro/latest/multiplatform/), [производительность](https://zacsweers.github.io/metro/latest/performance/)
- [Сбой R8](https://github.com/ZacSweers/metro/issues/3046)
- Таблица совместимости называет для Kotlin 2.5.0 версию 1.6.0, CHANGELOG называет 1.6.1. Модуль `compiler-compat-k250` есть в Maven только для 1.6.1.
