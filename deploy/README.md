# Deployment

One small server in AWS Lightsail runs four containers: Caddy (HTTPS), the server, PostgreSQL and a daily copy of the database.
The decision is ADR-019 in [docs/decisions.md](../docs/decisions.md).

| File | What it does |
|---|---|
| `setup.sh` | Prepares a new server: installs Docker, switches on security updates, asks for the settings |
| `deploy.sh` | Builds the last commit on your computer, copies it to the server and starts it |
| `pull-backup.sh` | Makes a fresh copy of the database and brings it to `~/JobHunter2-backups` |
| `setup-release.sh` | Makes the key of the app and its settings, see [docs/RELEASE.md](../docs/RELEASE.md) |
| `metrics.sh` | Builds the report about quality, product and operation, see [spec 007](../docs/specs/007-metrics-report.md) |
| `files/` | What lies on the server in `~/jobhunter2` |

## The first time

1. **Create the server** in the Lightsail console: "Create instance", region Stockholm, Linux, "OS Only", Ubuntu 24.04, the plan with
   2 GB of memory for $12, dual-stack network, name `jobhunter2`.
2. **Give it a permanent address:** "Networking", "Create static IP", attach it to `jobhunter2`. Do it before the next steps: the
   certificate belongs to this address.
3. **Open the port for HTTPS:** on the page of the server, tab "Networking", add the rule "HTTPS" (TCP 443) to the IPv4 firewall. Ports
   22 and 80 are open from the start. Leave 80 open: the certificate needs it.
4. **Download the SSH key:** the menu at the top right, "Account", tab "SSH keys", the key of the region Stockholm. It must be the key
   that the server was created with. Then tell your computer about the server. Put the real address instead of `203.0.113.7`:

   ```bash
   mv ~/Downloads/LightsailDefaultKey-eu-north-1.pem ~/.ssh/jobhunter2.pem && chmod 400 ~/.ssh/jobhunter2.pem
   ```

   ```bash
   printf '\nHost jobhunter2\n  HostName 203.0.113.7\n  User ubuntu\n  IdentityFile ~/.ssh/jobhunter2.pem\n  IdentitiesOnly yes\n' >> ~/.ssh/config
   ```

   `ssh jobhunter2` must work now. "Permission denied (publickey)" means that the server knows another key. Then print the public half
   with `ssh-keygen -y -f ~/.ssh/jobhunter2.pem`, open "Connect using SSH" on the page of the server and add that line there to
   `~/.ssh/authorized_keys`.

5. **Create a separate key of the Claude API** for this server in the Claude Console, with its own spending limit. Then the server can
   lose its key without harm to your computer.
6. **Register the app in Google Cloud**, see [below](#the-sign-in-with-google). You need the client id of the type "Web application".
7. **Prepare the server.** It asks for the key of the API, the client id and the addresses of the people who may sign in. The key stays
   invisible. All answers go only into a file on the server:

   ```bash
   scp deploy/setup.sh jobhunter2: && ssh -t jobhunter2 bash setup.sh
   ```

8. **Start it:**

   ```bash
   deploy/deploy.sh jobhunter2
   ```

Then build the app with the same client id and sign in. The first person who signs in gets the data that the database already has.

## The sign-in with Google

Google signs a token that says who has signed in and for which app. It needs a project of your own in
[Google Cloud](https://console.cloud.google.com). Names of the pages are from December 2026.

1. Create a project, for example `jobhunter2`.
2. Open [Google Auth Platform](https://console.cloud.google.com/auth/overview) and press "Get started". App name: `JobHunter`. Audience:
   "External". Your address goes into "User support email" and "Contact information".
3. "Audience": leave the status "Testing" and add your account to "Test users". The app asks only for the name and the address, so the
   sign-in of a test user does not expire after 7 days.
4. "Clients", "Create client", type **Web application**, name `server`. Leave the origins and the redirect URIs empty. The id of this client
   goes to the server (`GOOGLE_CLIENT_ID`) and into the app. It is not a secret. The client secret is not needed anywhere.
5. "Create client" once more, type **Android**. Package name: `com.jobhunter2.app`. The SHA-1 is of the key that signs the app. For the debug
   app on this computer:

   ```bash
   keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android | grep SHA1
   ```

   The id of this client goes nowhere: Google finds it by the package and the key. Every other key, for example the one of the
   [release](../docs/RELEASE.md), needs its own client.
6. Build the app with the id of the client `server`:

   ```bash
   ./gradlew :androidApp:installDebug -PgoogleClientId=NUMBER.apps.googleusercontent.com
   ```

   To write it once, put the line `googleClientId=...` into `~/.gradle/gradle.properties`.
7. Only for the iOS app: "Create client", type **iOS**, bundle ID `com.jobhunter2.app`. Its page shows the client ID and the "iOS URL scheme".
   Write both, the id of the client `server` and the address of the server into `iosApp/Config/Local.xcconfig`:
   [docs/DEVELOPMENT.md](../docs/DEVELOPMENT.md#the-ios-app).

When the window of Google closes at once and nothing happens, the setup is wrong. Check the package name and the SHA-1 of the Android client,
and that the app has the id of the web client. The reason is in `adb logcat -s SignIn`, only in the debug app.

## Later

- **A new version:** commit, then `deploy/deploy.sh jobhunter2`. It brings a copy of the database to your computer first and stops when
  that fails. The server is away for about ten seconds.
- **An older version:** `git checkout` the commit and deploy it. This works only when no migration was added since then. Otherwise put
  back the copy that was made before the deploy.
- **Put a copy back.** Everything that the database has now is replaced:

  ```bash
  ssh jobhunter2 jobhunter2/restore.sh < ~/JobHunter2-backups/jobhunter2-DATE.dump
  ```

  It also brings back what a person has deleted since then. If the profile was deleted, delete it again.

- **What happens there:** `ssh jobhunter2 'cd jobhunter2 && docker compose ps'`. "unhealthy" at `backup` means that there is no copy from
  the last 25 hours. The log: `docker compose logs --tail 50 server`.
- **Look at the metrics.** One page with the prices, the time, the failures and the decisions of the last 12 weeks. It opens in the browser:

  ```bash
  deploy/metrics.sh ubuntu@ADDRESS
  ```

- **Change the key, the daily limits (`DAILY_LIMIT_USD`, `DAILY_LIMIT_PER_PERSON_USD`) or the list of invited people:** edit `~/jobhunter2/.env` on the server, then `docker compose up -d` in that
  folder. Do not change `DATABASE_PASSWORD`: PostgreSQL remembers the first one.
- **Shut somebody out:** remove the address from `INVITED_EMAILS` as above, then close the sessions of all people. The server does not keep
  addresses, so it cannot close the sessions of one person. The others sign in again, their data stay:

  ```bash
  ssh jobhunter2 'cd jobhunter2 && docker compose exec -T server /app/bin/server close-sessions'
  ```

- **Make a request by hand.** This prints a session for one hour. With several accounts it asks for the number of one:

  ```bash
  ssh jobhunter2 'cd jobhunter2 && docker compose exec -T server /app/bin/server session'
  ```

- **Move to another provider:** the same steps on any Ubuntu server, then put the last copy back. The app needs a new build with
  the new address.

## Check the files without a server

The configuration of Caddy asks Let's Encrypt for a real certificate, so it works only on a public address. For a test on your
computer use `issuer internal` there instead of `issuer acme`.
