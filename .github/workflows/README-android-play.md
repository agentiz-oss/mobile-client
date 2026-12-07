# Android → Google Play (GitHub Actions)

`android-play.yml` builds the Compose Multiplatform Android app on an Ubuntu runner, signs it with
the upload key and publishes the bundle to the **closed testing** track of Google Play — the one the
console shows as «Закрытое тестирование — Alpha».

It runs on every push to `main` and can be started manually
(**Actions → Build and Deploy Android to Google Play → Run workflow**), where two inputs are
offered: `upload` (turn it off for a build that only leaves an artifact behind) and `track`.

There is no Fastlane here — unlike iOS, nothing in the Android path needs a keychain, a
provisioning profile or Xcode, so Gradle plus one upload action is the whole conveyor.

## What the build actually does

1. Installs JDK 21, the Android SDK (`platforms;android-36`, `build-tools;36.0.0`) and Gradle.
2. Writes the two per-deployment secrets into the checkout: `composeApp/google-services.json`
   (Firebase, gitignored) and the upload keystore (into `RUNNER_TEMP`, never into the workspace).
3. Runs `:composeApp:bundleRelease` — the `.aab` Play wants — and `:composeApp:assembleGithub`,
   because a bundle cannot be sideloaded. The APK is the `github` build type: `release` plus the
   self-update (see «The GitHub channel» below). Both are kept as run artifacts for 30 days.
4. Verifies the APK (`apksigner verify --print-certs`, package and versionCode via `aapt2`), writes
   `update.json` from what it reads back, and checks that the *Play* manifest does not carry
   `REQUEST_INSTALL_PACKAGES`.
5. Publishes the APK and `update.json` as the GitHub release `android-<versionCode>`.
6. Uploads the bundle with `r0adkll/upload-google-play`.

## The GitHub channel (self-updating APK)

Phones that did not come from Play install `agentiz-<versionCode>.apk` from this repository's
[releases](https://github.com/agentiz-oss/mobile-client/releases) and from then on update
themselves: every 6 hours (and from Settings → «Обновления») the app lists the releases, takes the
highest `android-<versionCode>` that carries `update.json`, and offers it. «Обновить» downloads the
APK, checks size, SHA-256, package, versionCode and that it is signed by the **same key** as the
installed app, and hands it to `PackageInstaller` — Android asks to confirm (and, the first time,
to allow «install unknown apps»).

- The code is Superizer's `cx.m42.superizer:updates` (its docs: 05 §Updates), taken as a
  dependency of the `github` build type only; the app adds `composeApp/src/androidGithub` (the
  repository name, the manifest with the permission and Superizer's two receivers) and a null stub in
  `release`/`debug`. It is a separate **build type**, not a runtime flag: Play forbids an app it
  distributes to update itself, and `REQUEST_INSTALL_PACKAGES` in the Play manifest would need a
  declaration. The workflow fails if that permission ever reaches Play.
- Same `applicationId` as Play, same versionCode in the same run — «сборка 1042» is one binary on
  both channels, and push keeps working.
- **A Play install cannot switch to the GitHub APK in place.** Play App Signing re-signs what Play
  delivers with Google's key, the APK here is signed with the upload key, and Android refuses an
  update under a different signer. Uninstall first; the app says so instead of failing obscurely.
- For this channel the upload key *is* the signing key. Resetting the upload key in Play Console
  (or losing it) means every GitHub-installed phone has to uninstall and reinstall once.
- Releases are created by `GITHUB_TOKEN` (`contents: write`), and the repository has to stay
  public: the app reads the releases API without a token.

## Which track a build lands on

Play names its tracks in the API, and the name is **not** the label the console shows. The four
built-in ids are `internal`, `alpha` (closed testing), `beta` (open testing) and `production`; a
console that shows «Закрытое тестирование — Alpha» is showing the built-in `alpha` track, which is
what a push to `main` publishes to.

A closed track created by hand in the console is a different matter: it gets an id of its own that
CI cannot guess, so it is named in the `PLAY_TRACK` repository variable (**Settings → Secrets and
variables → Actions → Variables**) instead of in this file. The manual run's `track` input beats the
variable, which beats the `alpha` default. An id no track has fails the upload with `Track not
found` and nothing else — the error does not list the tracks that exist, so read the id off the
Play Developer API (`edits.tracks.list`) rather than off the console's heading.

Two things a closed track wants that internal testing did not:

* **A tester list** — Play Console → Testing → Closed testing → the track → *Testers*, an e-mail
  list or a Google Group. Without one the release is created and visible in the console, and
  nobody can install it.
* **The content forms filled in** (privacy policy, data safety, content rating, target audience,
  ads declaration). Internal testing tolerates most of them being incomplete; closed testing does
  not, and the upload itself still succeeds — the release simply stays undistributed with the
  reason under the app's *Dashboard*.

## Required repository secrets

| Secret | What it is |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 upload.jks` — the upload key |
| `ANDROID_KEYSTORE_PASSWORD` | Its store password |
| `ANDROID_KEY_ALIAS` | Alias inside the keystore (`agentiz-upload`) |
| `ANDROID_KEY_PASSWORD` | Password of that key; equal to the store password for a PKCS12 keystore |
| `GOOGLE_SERVICES_JSON_BASE64` | `base64 -w0 composeApp/google-services.json` — the Firebase Android config, gitignored and therefore absent from the checkout. Without it the Google Services plugin is not applied and the app never receives a push |
| `PLAY_SERVICE_ACCOUNT_JSON` | The whole service-account JSON, pasted as-is, of an account with Play Developer API access |

`printf '%s' "$VALUE" | gh secret set NAME --repo agentiz-oss/mobile-client` — `printf` rather than
`echo`, a trailing newline breaks a base64 blob in the runner.

## Version numbers

* **versionCode** — `1000 + github.run_number`, read by `composeApp/build.gradle.kts` from
  `ANDROID_VERSION_CODE`. Play refuses a code it has already accepted, and a run number only ever
  grows within a repository, so re-running an old commit cannot collide with another CI upload.
  The offset reserves everything below 1000 for bundles built by hand — which is not a hypothetical
  case, because the first release of this app had to be uploaded that way (it went up as `1`).
  A local build with the variable unset keeps `1`.
* **versionName** — `appVersionName` in `composeApp/build.gradle.kts` (`1.0`). Play shows it to
  testers and does not care whether it repeats.
* **release name** — the bare `github.run_number`, which is what Play Console lists the release
  under. Only ever read by a person, so it is the one number that opens the run that built it;
  the run knows its own commit, which is why the SHA it used to carry is gone. It tracks the
  versionCode by construction — release `4` is versionCode `1004`.

## The upload key

`cx.m42.agentiz` uses **Play App Signing**: Play holds the key that actually signs what users
install, and the key in these secrets is only the *upload* key — the credential that proves a
bundle comes from us. Losing it is recoverable (Play Console resets an upload key on request);
losing an app signing key would not be, which is why Play holds it.

The key in use here was generated as:

```bash
keytool -genkeypair -v \
  -keystore ~/.android-keys/agentiz-upload.jks -storetype PKCS12 \
  -alias agentiz-upload -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=Agentiz, OU=Mobile, O=AVTOTREID OOO, C=RU"
```

**Keep that file backed up outside this machine.** It is not in the repository and not in Play;
the only other copy is the `ANDROID_KEYSTORE_BASE64` secret, which GitHub will not show you again.

## Before the first run

Three things have to exist, and none of them can be created from CI:

1. **The app record in Play Console**, package `cx.m42.agentiz`.
2. **One release uploaded by hand.** Google does not let the API create the very first release of
   an app: upload the signed `.aab` through Play Console → Testing → any track → Create new
   release. That upload is also what registers the upload key above with Play App Signing, so it
   must be the bundle signed with this keystore, not one built by Android Studio with a debug key.
   (For this app that has already happened — it went up as versionCode `1`.)
3. **A service account with Play Developer API access:**
   * Play Console → **Setup → API access** → link (or create) a Google Cloud project;
   * in that project create a service account, then **Keys → Add key → JSON**;
   * back in Play Console → **Users and permissions** → invite the service account's e-mail and
     grant it, for this app, *Release to testing tracks* (production upload needs *Release apps to
     production*);
   * paste the whole JSON into `PLAY_SERVICE_ACCOUNT_JSON`.

   The permission grant takes a few minutes to propagate; a run started immediately after it can
   fail with `The caller does not have permission` and succeed on a re-run with nothing changed.

Also fill in the app's Play Console content forms (privacy policy, data safety, content rating,
target audience) — internal testing tolerates a lot of them being incomplete, but a release to any
other track, closed testing included, does not.

## Building a signed binary by hand

The signing values come from the environment, or from a gitignored
`composeApp/keystore.properties` when there is no environment to speak of:

```properties
storeFile=/home/you/.android-keys/agentiz-upload.jks
storePassword=...
keyAlias=agentiz-upload
keyPassword=...
```

```bash
./gradlew :composeApp:bundleRelease     # composeApp/build/outputs/bundle/release/*.aab
./gradlew :composeApp:assembleRelease   # composeApp/build/outputs/apk/release/*.apk
```

With neither the environment variables nor that file, `release` builds **unsigned** — which is what
this project did before signing existed, and is what keeps a fresh clone compiling without any
credentials.
