# Build and run

What the project is and how it works: [README.md](../README.md).

## What you need

- JDK 25. CI uses Temurin.
- Docker with Compose, and it must be running. The server tests start their own PostgreSQL and remove it at the end. They do not touch the
  local database.
- The Android SDK with platform 37.0 and accepted licences, for example from Android Studio. Set `ANDROID_HOME`, or `sdk.dir` in
  `local.properties`.
- For the iOS app a Mac with Xcode 27 and an iOS simulator. The common code runs its tests there too. Linux only compiles it.
- `curl` and `jq` for the requests by hand, `adb` from the Android SDK for the Android app.

## Build

This builds everything and runs all tests that need no phone. It needs no API key and costs nothing:

```bash
./gradlew build
```

GitHub runs the same build after every push: [.github/workflows/ci.yml](../.github/workflows/ci.yml) (ADR-017). When the common code of the apps
changes, a Mac of GitHub also runs its tests on the iOS simulator: [ios.yml](../.github/workflows/ios.yml) (ADR-038). The same on your Mac:

```bash
./gradlew :shared:iosSimulatorArm64Test :client:iosSimulatorArm64Test :iosClient:iosSimulatorArm64Test
```

## Add code to the apps

- **A new file** goes into `domain`, `data` or `presentation`, and there into the folder of its function. The rules are in ADR-044. `LayersTest` fails when a
  layer sees too much.
- **A new class with parts** gets `@Inject`, and Metro gives it what its constructor asks for (ADR-045). When there must be only one, add
  `@SingleIn(AppScope::class)`.
- **A new interface** also needs a line with `@Binds` in `ClientBindings`. A part of the platform is a new parameter of the factory of `ClientGraph`. `AndroidGraph`
  and `PhoneClient` give it.
- **A new ViewModel** gets a function in `ClientGraph`, one in `PhoneClient` for Swift, and a line in `ClientGraphTest`.
- **A worker of WorkManager** has to be in `AppWorkers`. Its full name is in the databases of phones, so after a rename the old name stays there too.

## The iOS app

Open `iosApp/JobHunter2.xcodeproj` in Xcode and run the scheme `JobHunter2` on a simulator. Xcode calls Gradle for the Kotlin code and the texts, so
the first build takes minutes. The debug build works with a server on this Mac, `http://127.0.0.1:8080`.

For daily use there is one more simulator, "JobHunter", with the release build that works with the deployed server. This command makes the
simulator, builds the app and starts it. Run it again after a change of the code, the data stay:

```bash
deploy/ios-simulator.sh
```

Do not run tests on "JobHunter": they erase the app's data on their simulator. Reminders come only while the simulator runs.

The sign-in with Google and the address of the release server need a file that is not in git, `iosApp/Config/Local.xcconfig`:

```
GOOGLE_IOS_CLIENT_ID = ...
GOOGLE_WEB_CLIENT_ID = ...
GOOGLE_IOS_URL_SCHEME = com.googleusercontent.apps....
RELEASE_SERVER_URL = https:/$()/...
```

Without the window of Google a debug build takes a session from the variables of the launch, in Xcode under Product, Scheme, Edit Scheme:
`SESSION` is what `./gradlew -q :server:run --args=session` prints, and `OWNER` is any name. `CLEAN_START=1` makes a new phone.
`GOOGLE_ACCOUNT` answers instead of the window of Google, and `NOTIFY` with the ids of vacancies shows a reminder when the app goes to the background.
`OFFLINE=1` makes a phone without a network. A simulator always has the network of the Mac, so without it you only see a server that does not answer.

There are two kinds of tests, both with a small server of their own, so nothing else has to run. `Tests` is quick. CI runs it
without five tests that cannot pass on its machine, `ios.yml` names them, so run it here after a change of the reminders. `UITests` drives
the whole app and Safari and takes minutes. `ShareUITests` needs the port 8080, so stop your server first. `LooksUITests` puts pictures of every screen into its report: both
languages, the dark theme and a large font. If it says that the simulator is not dark, start the simulator again:

```bash
xcodebuild test -project iosApp/JobHunter2.xcodeproj -scheme JobHunter2 -destination "platform=iOS Simulator,name=iPhone 17" -only-testing:Tests
```

```bash
xcodebuild test -project iosApp/JobHunter2.xcodeproj -scheme JobHunter2 -destination "platform=iOS Simulator,name=iPhone 17" -only-testing:UITests
```

## Texts

Both apps take their words from `androidApp/src/main/res/values*/strings.xml`. What only the iPhone says is in `iosApp/Strings/values*/strings.xml`.
Gradle makes the String Catalog of Xcode out of them, and `./gradlew build` fails when a text has no translation (ADR-039):

```bash
./gradlew :client:iosStrings   # client/build/generated/strings/Localizable.xcstrings
```

## Run the server

An analysis calls Claude, so the server needs access to the Claude API. An analysis of an ad costs about $0.015:

```bash
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

Start the database, then the server. The server keeps this terminal busy, so give the next commands in another one:

```bash
docker compose up -d --wait
```

```bash
./gradlew :server:run
```

The server creates and updates the tables when it starts. `docker compose stop` stops the database and keeps the data,
`docker compose down -v` deletes the data.

| Request | Answer |
|---|---|
| `POST /vacancies` with `{"text": "..."}` | `202` and the `id`. The text is a vacancy or a link to it. The analysis runs in the background and costs about $0.015. A link that was analysed before: `200` and the old `id`, for free |
| `GET /vacancies/{id}` | Status, verdict, facts with quotes, questions for the recruiter, and `cv_match`: the comparison with the CV. `page_unavailable` with a `reason`: send the text with `PUT` |
| `POST /vacancies/{id}/cv-match` | `202`. Compares the vacancy with the CV in the background. With criteria and a CV, and without a stop factor, this starts by itself after the analysis. A comparison that runs or is up to date is not paid for again |
| `PUT /vacancies/{id}/text` with `{"text": "..."}` | `202`. Replaces the text and analyses it again |
| `DELETE /vacancies/{id}` | `204`. Deletes the vacancy and its application. The journal keeps the model, tokens, price and time of the analysis and the name of the site |
| `GET /applications` | All applications with short data of their vacancies, the newest first. Every vacancy is an application |
| `PATCH /applications/{id}` with `status`, `next_step_on`, `note` | The changed application. An absent field stays, `null` clears it |
| `GET /profile` | The criteria and the CV, or `404` when there are none |
| `PUT /profile` with `criteria`, `cv` or both | The saved profile. New criteria change all verdicts at once, without the LLM. Contacts are removed from the CV |
| `DELETE /profile` | `204`. Deletes the account with its profile and all vacancies |
| `POST /sign-in/nonce` | `{"nonce": "..."}`. A number for the token of Google, good for 10 minutes and one sign-in |
| `POST /sign-in` with `{"id_token": "..."}` | `{"session": "...", "account_id": "..."}`. Only for people from `INVITED_EMAILS`, others get `403 not_invited` |
| `POST /sign-out` | `204`. Closes the session of the request |
| `GET /health` | `{"status":"ok"}`, or `503` when the database does not answer |

Only `GET /health` and the two requests of the sign-in are open. Every other one needs the header `Authorization: Bearer <session>`, otherwise
the answer is `401 unauthorized`. Everybody sees only their own data: for a record of somebody else the answer is the same as for a record
that does not exist: `404`, and `204` for `DELETE`.
When the money for today is spent, `POST` and `PUT` of a vacancy and `POST` of a comparison answer `429 limit_reached` with the time when the next day begins. Reading and links that were analysed before still work.

The contract is in section 6 of the specs [001](specs/001-vacancy-analysis.md), [002](specs/002-vacancy-intake.md),
[003](specs/003-analysis-and-applications.md), [004](specs/004-profile-and-criteria.md), [005](specs/005-sign-in-and-limits.md) and
[006](specs/006-cv-match.md).

Requests by hand need no Google. This command makes a session for one hour. In a new database it also makes an account:

```bash
SESSION=$(./gradlew -q :server:run --args=session)
```

A new database has no criteria, so an analysis has facts but no verdict. This command saves the invented criteria. Use
`evals/private/criteria.json` for your own:

```bash
jq '{criteria: .}' evals/synthetic/criteria.json | curl -s -X PUT -H "Authorization: Bearer $SESSION" -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/profile
```

An example with an invented vacancy. The first command starts the analysis, the second one shows the result some seconds later:

```bash
ID=$(jq -Rs '{text: .}' evals/synthetic/texts/hidden-office.txt | curl -s -H "Authorization: Bearer $SESSION" -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/vacancies | jq -r .id)
```

```bash
curl -s -H "Authorization: Bearer $SESSION" http://127.0.0.1:8080/vacancies/$ID | jq '{status, verdict, stop_factors, questions}'
```

The server loads a page once and respects `robots.txt` of the site. It opens only public addresses, so a link to `localhost` does not work.

| Variable | Default | Meaning |
|---|---|---|
| `HOST` | `127.0.0.1` | Address to listen on. `0.0.0.0` lets other computers connect |
| `PORT` | `8080` | Port to listen on |
| `DATABASE_URL` | none | `jdbc:postgresql://host:port/name` |
| `DATABASE_USER` | none | User of the database |
| `DATABASE_PASSWORD` | none | Password of the database |
| `GOOGLE_CLIENT_ID` | none | Number of the app in Google Cloud, the client of the type "Web application" |
| `INVITED_EMAILS` | none | Who may sign in: addresses of Google accounts with commas between them |
| `DAILY_LIMIT_USD` | `1` | What all analyses and comparisons of one UTC day may cost, of all people together. `0` stops all paid work |
| `DAILY_LIMIT_PER_PERSON_USD` | `DAILY_LIMIT_USD` | The same for one person |
| `ANTHROPIC_API_KEY` | none | Key of the Claude API. Not needed after `ant auth login` |

The server does not start without the `DATABASE_…`, `GOOGLE_CLIENT_ID` and `INVITED_EMAILS` variables. Only `./gradlew :server:run` fills them
in: the database from [compose.yaml](../compose.yaml), and a client id and an address with which nobody can sign in.

## Run the Android app

The app shows nothing without a sign-in with Google, and that needs your own project in Google Cloud:
[deploy/README.md](../deploy/README.md#the-sign-in-with-google). Without it you can see the app only in [the demo](demo/demo.mp4) and in the emulator tests.

Start the server with the client id of the project and with your address:

```bash
GOOGLE_CLIENT_ID=... INVITED_EMAILS=... ./gradlew :server:run
```

With a phone or an emulator connected, install the app with the same client id:

```bash
./gradlew :androidApp:installDebug -PgoogleClientId=...
```

The debug app looks for the server at `127.0.0.1:8080`. This command makes that address lead from the phone to your computer. Repeat it
after you connect the phone again:

```bash
adb reverse tcp:8080 tcp:8080
```

The release for an Android phone has its own key and address: [docs/RELEASE.md](RELEASE.md).

The emulator tests delete the app and its session from the device at the end:

```bash
./gradlew :androidApp:connectedDebugAndroidTest
```

## See the metrics

The report shows on one page if the product keeps its promises: quality, decisions in a day, price, time and failures
([spec 007](specs/007-metrics-report.md)). It is free and opens `build/metrics.html`. With the address of the deployed server it takes
the numbers from there:

```bash
deploy/metrics.sh
```
