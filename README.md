# Sıçışmatik

An Android app where friends log their bathroom visits and compete for the weekly throne. Everyone plays in a small private group, pets included. In Turkish and English.

- A shit is worth **3 points**, a piss **1**. The week starts on Monday, on the group's own clock.
- Each week has a winner, plus a crown for the most of each kind.
- Groups are private and joined by invite: up to 8 members, people and pets together. Everyone can log for the pets.
- A log can say where it happened, in words and with a pin on the map. Friends rate the place with 1 to 5 stars, and one map shows all of the group's places.
- Against made-up logs: the app asks before logging the same thing twice within 5 minutes, and marks it if you do. Friends can call bullshit on a log, and it gets no points when most of them agree. There is also a daily limit: 10 shits, and 20 pisses (50 for pets).
- Works offline. Logs are saved on the phone and sent later.
- Live updates, reactions, pokes, notifications and reminders.
- Two home screen widgets: one for logging, and a small scoreboard.
- Sign-in with Google. People can report and block each other, download their data and delete their account.

## What's in here

| Folder | Contents |
|---|---|
| `app/` | The Android app: Kotlin, Jetpack Compose, Glance widgets. Android 9 and up |
| `server/pb_hooks/` | Server logic for [PocketBase](https://pocketbase.io), in JavaScript |
| `server/pb_migrations/` | The database, step by step |
| `server/web/` | Web pages: privacy, terms, account deletion, invites |
| `server/deploy/` | Installing, backups, nginx |
| `server/test/` | Server tests |

The code says `sicmatik` where the app says Sıçışmatik. The application ID is `com.sicismatik.app`.

## How it works

The phone keeps its own SQLite copy of everything it shows, and syncs with the server in the background. Changes from others arrive over a live connection while the app is open, and through Firebase Cloud Messaging when it isn't.

A **player** is a seat in a group. An account has one seat at a time. Whoever leaves a group gets a new seat somewhere else, and the old group keeps its results. The server decides from the sign-in which group someone may see.

The point values are in both `domain/Model.kt` and `server/pb_hooks/lib/push.js`, and have to match. So do the 5 minutes in `domain/Repeats.kt` and `push.js`, and the rules for doubting a log in `domain/Crew.kt` and `server/pb_hooks/lib/doubts.js`.

## Building the app

You need a JDK (17 or newer), the Android SDK with `ANDROID_HOME` set, and Linux with systemd, because the build scripts limit their own memory use.

1. Put `google-services.json` from your Firebase project in `app/app/`. In Firebase, turn on Google under Authentication and add the SHA-1 of your signing key first, or nobody can sign in.
2. For a signed release, create `app/keystore.properties`:
   ```properties
   file=/path/to/release.jks
   password=...
   alias=...
   ```
3. Build:
   ```sh
   cd app
   ./build.sh assembleDebug
   ./build.sh assembleRelease
   ```
   The release ends up in the project's main folder as `sicismatik-<version>.apk`.

To use your own server, change `domain` in `app/app/build.gradle.kts`. For invite links to open the app, put the SHA-256 of your signing key in `server/web/.well-known/assetlinks.json`.

## Tests

The server tests need Node.js, `openssl`, `sqlite3` and a PocketBase binary. They start a throwaway server with a stand-in for Google.

```sh
PB_BIN=/path/to/pocketbase node --test server/test/*.test.mjs
```

The app tests run without a phone. With `PB_BIN` they also test syncing against a real server.

```sh
cd app
PB_BIN=/path/to/pocketbase ./test.sh   # everything
./test.sh ScoringTest                  # one class
```

They also draw the screens and widgets to `app/app/build/shots/`.

## Running the server

For a Linux machine with systemd, nginx, certbot, `sqlite3` and `unzip`, and a domain that points to it:

```sh
sudo server/deploy/install.sh <domain> live
```

This installs PocketBase, the web pages, a certificate and a nightly backup. To update it later, see [Updating the server](#updating-the-server).

Then:

1. Put `GOOGLE_CLIENT_ID=...` in `/etc/sicmatik/env`. It's the web client ID (`client_type` 3) from `google-services.json`. Restart with `sudo systemctl restart sicmatik`.
2. For notifications, run `sudo server/deploy/install-push.sh <service-account.json>` with a Firebase service account key.
3. For Google's button on `/delete`, add `https://<domain>` as an authorized JavaScript origin of the web client in Google Cloud.

`install.sh <domain> test` installs a second, separate server with its own data. Give it a domain of its own.

| Command | What it does |
|---|---|
| `sudo sicmatik reports` | Lists what people reported |
| `sudo sicmatik reports <id> ok\|clear\|ban` | Leaves it, removes the content, or closes the account |
| `sudo sicmatik moderator <name>` | Sends new reports to that person's phone |

Backups go to `/var/backups/sicmatik` and are kept for 7 days. They are on the same machine, so keep a copy elsewhere too. `server/deploy/backup.sh` explains how to restore one.

## Updating the server

The server doesn't follow this folder by itself. After changing anything in `server/`, install it again. Update the server before you hand out a new app that needs it.

```sh
sudo systemctl stop sicmatik
sudo cp -a /var/lib/sicmatik /var/backups/sicmatik-before-update
sudo server/deploy/install.sh <domain> live
```

1. Stopping it first makes the copy complete. Logs made meanwhile wait on the phones and are sent later.
2. The copy is for when something goes wrong. The nightly backup can be a day old.
3. `install.sh` copies the new code to `/opt/sicmatik` and starts the server, which brings the database up to date by itself. It is done when it says `installed on https://<domain>`.

Delete the copy within 10 days, because the privacy page promises that deleted accounts are gone from backups by then:

```sh
sudo rm -r /var/backups/sicmatik-before-update
```

## Never commit

`google-services.json`, `keystore.properties`, `service-account.json`, signing keys and APKs. They are in `.gitignore`. Back up the signing key and its password: without them, installed apps can't be updated.
