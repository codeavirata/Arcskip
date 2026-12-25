# Building ArcSkip on GitHub Actions

Two workflows live in `.github/workflows/`:

| Workflow | When it runs | What you get |
| --- | --- | --- |
| **Build APK** (`build-apk.yml`) | Every push to `main`, every pull request, and by hand | A debug APK you can install on any phone. By hand with "signed_release" ticked, also a signed release APK |
| **Build for Google Play** (`build-google-play.yml`) | By hand, or when you push a tag such as `v0.4.1` | A signed release App Bundle (`.aab`) and R8 `mapping.txt`, and optionally an upload to Google Play |

*Build APK* also runs a **Release build with a throwaway key** job on every push and pull request: it builds the release APK and App Bundle (R8 and resource shrinking on) with a key made on the spot, so the release path is exercised without your real keystore. Nothing from it is kept.

Both start a second job, **Tests and module walls**, that runs `tools/verify-offline.sh --android-typecheck` (every JVM test suite, both
wall scanners, the golden vectors and the Android type-check). In *Build APK* it runs beside the APK build and does not block it. In
*Build for Google Play* it must pass before the bundle is built.

## Status of these workflows

What has run on GitHub, and what has not:

| Ran and passed | Has not run |
| --- | --- |
| *Tests and module walls* (every JVM suite, both wall scanners, golden vectors, Android type-check) | *Build for Google Play*: it needs your keystore and, to upload, a Play service account. Its signature check and secret check were tested locally with real keystores |
| *Build APK*: the debug APK builds and uploads (about 6.6 MB) | The signed release APK step with your real keystore (the throwaway-key job uses the same Gradle signing code) |
| *Release build with a throwaway key*: release APK and App Bundle build with R8 and resource shrinking on, and verify as signed | The upload to Google Play |
| | The app itself on a device: nothing here has launched it |

The first runs found six real problems, all fixed: the Android Gradle plugin was not declared once in the root build, AndroidX was
switched off, androidx.core 1.19 and androidx.window 1.5 were too new for AGP 8.7.3 (fixed then by older versions; the build has since moved to AGP 9.5, API level 37 and current AndroidX), and three wrong names in the
SDK adapters (Play Billing's nested constants, a Play Integrity error code, a banner view call). The ads, Play Games, Play Integrity
and Billing versions in `gradle/libs.versions.toml` all resolved.

## Download a build

Actions, pick the run, then **Artifacts** at the bottom: `arcskip-debug-apk`, `arcskip-release-apk`, `arcskip-release-aab`, `verify-log`.
Artifacts are kept for 30 days.

## Secrets and variables

Add them under **Settings, Secrets and variables, Actions**. For every `ARCSKIP_*` name below you can use either a secret or a variable;
the workflow reads the secret first.

### Signing (secrets)

| Name | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The upload keystore, base64 on one line |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Key password |
| `PLAY_SERVICE_ACCOUNT_JSON` | Full JSON key of the Google Play service account (only to upload) |

Make a keystore once, on your own computer, and keep two copies somewhere safe. Never commit it (`.gitignore` blocks `*.jks`).

    keytool -genkeypair -v -keystore arcskip-upload.jks -alias arcskip -keyalg RSA -keysize 2048 -validity 10000
    base64 -w0 arcskip-upload.jks        # macOS: base64 -i arcskip-upload.jks

Use Play App Signing: this keystore is then only your *upload* key, and Google keeps the real app-signing key.

### App configuration (secrets or variables)

An empty value switches that feature off in the build; it does not stop the build.

| Name | Gradle property | Used for |
| --- | --- | --- |
| `ARCSKIP_BASE_URL` | `arcskip.baseUrl` | `https://` address of the ArcSkip server (uploads, sign-in) |
| `ARCSKIP_LEADERBOARD_URL` | `arcskip.leaderboardUrl` | `https://` address of the leaderboard Worker (see `cloudflare/leaderboard/README.md`), no trailing slash; empty means the Ranks screen says it is not connected |
| `ARCSKIP_ADMOB_REWARDED_UNIT`, `ARCSKIP_ADMOB_INTERSTITIAL_UNIT`, `ARCSKIP_ADMOB_BANNER_UNIT` | `arcskip.admob*Unit` | AdMob ad unit ids; leave them out to use ArcSkip's own, written in `app/build.gradle.kts` |
| `ARCSKIP_PGS_APP_ID` | `arcskip.pgsAppId` | Play Games project id (a number). **Required for the Google Play build**; empty skips Play Games start-up |
| `ARCSKIP_PGS_SERVER_CLIENT_ID` | `arcskip.pgsServerClientId` | OAuth web client id used for the server sign-in code |
| `ARCSKIP_PGS_BOARD_ALL_TIME`, `ARCSKIP_PGS_BOARD_DAILY` | `arcskip.pgsBoard*` | Leaderboard ids. Google sign-in works without them; only Google's own leaderboard screen needs them |
| `ARCSKIP_INTEGRITY_CLOUD_PROJECT` | `arcskip.integrityCloudProject` | Google Cloud project number for Play Integrity |
| `ARCSKIP_ADMOB_APP_ID` | `arcskip.admobAppId` | AdMob app id; leave it out like the unit ids. It must belong to the same AdMob app as the units |

## Firebase

Crash reports (Crashlytics) and usage statistics (Analytics) use `app/google-services.json`, from the Firebase console, Project settings, Your
apps (project `arcskip`). It is committed: it holds public ids, not a secret. Without the file the build still works, with both off. Debug builds never send anything. The release build
uploads its R8 mapping to Crashlytics by itself, which needs network access but no secret.

## One-time Google Play setup

The Play Developer API cannot create an app or accept its very first upload, so:

1. In Play Console create the app with package name `app.arcskip` and turn on Play App Signing.
2. Run **Build for Google Play** once by hand *without* "publish", download `arcskip-release-aab`, and upload it by hand to the internal
   testing track. Finish the store listing and the app-content forms.
3. In Google Cloud enable the **Google Play Android Developer API**, create a service account, download its JSON key, and in Play Console
   (Users and permissions) invite that account with permission to release to the tracks you want.
4. Put the JSON in the `PLAY_SERVICE_ACCOUNT_JSON` secret. From then on, run the workflow with **publish** ticked, or push a tag.

## Running it

- **APK for testing:** push to `main`, or Actions, *Build APK*, Run workflow. Download `arcskip-debug-apk` and install it.
- **Play bundle only:** Actions, *Build for Google Play*, Run workflow, leave **publish** off.
- **Upload to Play:** same, with **publish** on and a track. `draft` leaves the release waiting for you in Play Console; `completed` rolls
  it out to everyone on that track; `inProgress` uses the percentage you give.
- **By tag:** `git tag v0.4.1 && git push origin v0.4.1` builds, then uploads to the **internal** track as a **draft**. The tag, without
  the `v`, becomes the version name.

## Version codes

Google Play rejects a version code it has already seen. CI sets `versionCode` to `100 + run number`, which only grows. If you ever
upload a higher code by hand, raise the `100` in both workflows. Without CI, `versionCode` stays at the value in `app/build.gradle.kts`.

## Things worth knowing

- The release build turns on R8 (`isMinifyEnabled`) with no custom keep rules, and the ad, billing, Play Games and Integrity SDKs have
  never run in this project. Test the release build on a device before sending it beyond the internal track.
- The release bundle is refused unless it carries a signature that is not an Android debug certificate.
- The keystore and Gradle properties are written to the runner for the build and deleted at the end of the job.
- For stricter control, put the Play secrets in a GitHub *environment* with required reviewers and add `environment: <name>` to the
  `bundle` job (environments on private repositories need a paid GitHub plan).
- Dependabot opens a pull request when a workflow action has a newer release.
