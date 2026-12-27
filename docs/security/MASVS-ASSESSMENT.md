# OWASP MASVS assessment

This page assesses BookStoreBD for Android against the
[OWASP Mobile Application Security Verification Standard](https://mas.owasp.org/MASVS/)
(MASVS) 2.1.0, all 24 controls. It covers version 0.11.0 and compares it with 0.10.0, the release
before the work described here.

| | |
| --- | --- |
| Date | 27 December 2026 |
| Builds | `githubRelease` and `playRelease`, built from source: 0.10.0 as it stood on `main`, with the December library updates, and 0.11.0 |
| Static analysis | MobSF 4.7.2, run locally in Docker with no network, and a read of the whole source |
| Tests on a device | A debug build on an Android 17 emulator, against a local copy of the server; the minified release build, on the same emulator with no network |
| Not tested | The live site and its server. The app under test talked to the local copy only; Android itself may have asked the site for its public app-link file, as it does for any app that lists a site |

## Result

| Verdict | 0.10.0 | 0.11.0 |
| --- | ---: | ---: |
| Pass | 7 | 17 |
| Fail | 12 | 2 |
| Not applicable | 5 | 5 |

Twenty findings were fixed, each with a test that fails without its fix. No serious issue is known to
remain in the app. The controls marked as failing are choices, explained [below](#accepted-gaps).

The target is the standard's baseline for an app that holds an account and personal details. The
RESILIENCE group is for apps that must resist being taken apart by the person holding the phone. This
app's source is public and rooted phones are out of scope in the [security policy](../../SECURITY.md),
so that group does not apply.

## Controls

"Before" is version 0.10.0 and "Now" is 0.11.0. Line links are to the code as of 0.11.0.

### Storage

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| STORAGE-1: sensitive data is stored securely | Pass | Pass | The refresh token is encrypted before it is written ([SessionStore.kt:46](../../core/datastore/src/main/kotlin/io/github/utshabasak/bookstorebd/core/datastore/SessionStore.kt#L46)); the access token is only ever in memory ([SessionManager.kt:64](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/session/SessionManager.kt#L64)). The offline copy is in the app's private storage and is filed per account ([ResponseCache.kt:49](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/cache/ResponseCache.kt#L49)) |
| STORAGE-2: sensitive data does not leak | Fail | Pass | Fixed: F3, F4, F5. Answers to signed-in requests are not stored ([Interceptors.kt:119](../../core/network/src/main/kotlin/io/github/utshabasak/bookstorebd/core/network/Interceptors.kt#L119)), chat photos stay in memory ([AppModule.kt:76](../../app/src/main/kotlin/io/github/utshabasak/bookstorebd/di/AppModule.kt#L76)), and backups name what they keep ([data_extraction_rules.xml:10](../../app/src/main/res/xml/data_extraction_rules.xml#L10)) |

### Cryptography

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| CRYPTO-1: strong, current cryptography | Pass | Pass | AES-256-GCM with a random IV ([Keystore.kt:122](../../core/datastore/src/main/kotlin/io/github/utshabasak/bookstorebd/core/datastore/Keystore.kt#L122)), ECDSA on P-256 ([Keystore.kt:169](../../core/datastore/src/main/kotlin/io/github/utshabasak/bookstorebd/core/datastore/Keystore.kt#L169)), SHA-256 and `SecureRandom` ([SettingsStore.kt:49](../../core/datastore/src/main/kotlin/io/github/utshabasak/bookstorebd/core/datastore/SettingsStore.kt#L49)) |
| CRYPTO-2: keys are managed properly | Fail | Pass | Two keys, one purpose each, made in the Android Keystore, in StrongBox where there is one ([Keystore.kt:111](../../core/datastore/src/main/kotlin/io/github/utshabasak/bookstorebd/core/datastore/Keystore.kt#L111)), and deleted on sign-out ([SessionManager.kt:233](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/session/SessionManager.kt#L233)). Fixed: F1, a key that stops working |

### Authentication

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| AUTH-1: secure authentication and authorization | Fail | Pass | Each renewal is signed by the phone's key ([SessionManager.kt:166](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/session/SessionManager.kt#L166)); the server decides what an account may do. Fixed: F2, a sign-out that could be undone, and F6, where the session is sent |
| AUTH-2: secure local authentication | N/A | N/A | The app has no fingerprint or PIN lock of its own |
| AUTH-3: sensitive operations ask again | Fail | Pass | The password or an e-mailed code for deleting the account, the e-mail address, the payout number and turning two-step sign-in off ([ProfileRepository.kt:219](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/repository/ProfileRepository.kt#L219)). Fixed: F16, actions on the lock screen |

### Network

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| NETWORK-1: traffic is secured | Pass | Pass | HTTPS only, with the system's certificate authorities ([network_security_config.xml:4](../../app/src/main/res/xml/network_security_config.xml#L4)); no custom trust manager or host name check anywhere in the source |
| NETWORK-2: endpoints are pinned | Fail | Fail | Not pinned: [accepted](#accepted-gaps) |

### Platform

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| PLATFORM-1: IPC is used securely | Fail | Pass | One activity is open to other apps, for links; every other component of the app is closed ([AndroidManifest.xml:74](../../app/src/main/AndroidManifest.xml#L74)). Pending intents are immutable, except the two Android has to fill in, which name their receiver ([PushNotifier.kt:122](../../app/src/main/kotlin/io/github/utshabasak/bookstorebd/push/PushNotifier.kt#L122)). Fixed: F13, F14 |
| PLATFORM-2: web views are used securely | Pass | Pass | One, for the bot check: no file or content access ([Challenge.kt:97](../../feature/auth/src/main/kotlin/io/github/utshabasak/bookstorebd/feature/auth/Challenge.kt#L97)), no JavaScript interface, messages from the site's own origin only ([Challenge.kt:101](../../feature/auth/src/main/kotlin/io/github/utshabasak/bookstorebd/feature/auth/Challenge.kt#L101)), and no leaving it ([Challenge.kt:133](../../feature/auth/src/main/kotlin/io/github/utshabasak/bookstorebd/feature/auth/Challenge.kt#L133)) |
| PLATFORM-3: the interface protects data | Fail | Pass | Passwords are hidden ([IdentityFields.kt:105](../../core/ui/src/main/kotlin/io/github/utshabasak/bookstorebd/core/ui/IdentityFields.kt#L105)) and never put in saved state. Fixed: F15, F16. Screens can be captured: [accepted](#accepted-gaps) |

### Code

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| CODE-1: an up-to-date platform is required | Fail | Fail | Built for Android 17 and runs from Android 8.0 ([libs.versions.toml:12](../../gradle/libs.versions.toml#L12)): [accepted](#accepted-gaps) |
| CODE-2: updates can be enforced | Fail | Pass | The GitHub build asks to be updated before it can be used, and the server can retire a version of either build ([UpdateRepository.kt:86](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/repository/UpdateRepository.kt#L86)). Fixed: F7, F8, F11, which could leave an app locked with nothing to install |
| CODE-3: no components with known vulnerabilities | Pass | Pass | Dependabot covers every library and action ([dependabot.yml:16](../../.github/dependabot.yml#L16)) and had no open alert on the day of the assessment |
| CODE-4: untrusted input is validated | Fail | Pass | Links, notifications, the update feed and the assistant's links are checked before use ([MainActivity.kt:150](../../app/src/main/kotlin/io/github/utshabasak/bookstorebd/MainActivity.kt#L150), [SiteLinks.kt:18](../../core/ui/src/main/kotlin/io/github/utshabasak/bookstorebd/core/ui/navigation/SiteLinks.kt#L18)); database queries are written by Room with bound values ([BookStoreDatabase.kt:53](../../core/database/src/main/kotlin/io/github/utshabasak/bookstorebd/core/database/BookStoreDatabase.kt#L53)). Fixed: F9, F10, F12, F13, F17, F18 |

### Resilience

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| RESILIENCE-1: the platform's integrity is checked | N/A | N/A | Outside the target, as [explained above](#result). The server decides what an account may do, whatever the app says |
| RESILIENCE-2: anti-tampering | N/A | N/A | As above. Android refuses an update signed by anybody else, and the app checks first ([ApkCheck.kt:25](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/update/ApkCheck.kt#L25)) |
| RESILIENCE-3: anti-static analysis | N/A | N/A | As above. The source is public; R8 is there to make the app smaller |
| RESILIENCE-4: anti-dynamic analysis | N/A | N/A | As above |

### Privacy

| Control | Before | Now | Evidence |
| --- | :---: | :---: | --- |
| PRIVACY-1: access to data is kept to a minimum | Fail | Pass | The camera and notifications are asked for when used, never at launch ([AndroidManifest.xml:5](../../core/scanner/src/main/AndroidManifest.xml#L5)); no location, contacts or storage permission. Fixed: F19, photos that carried where they were taken, and F20 |
| PRIVACY-2: the person is not identified | Fail | Pass | No analytics or advertising library: MobSF knows 432 trackers and finds none. A push carries an id and no text. Fixed: F5, an installation id that followed its owner to another phone |
| PRIVACY-3: data use is clear | Pass | Pass | The privacy policy is linked from Account, the assistant and, from 0.11.0, sign-up ([AuthScreens.kt:184](../../feature/auth/src/main/kotlin/io/github/utshabasak/bookstorebd/feature/auth/AuthScreens.kt#L184)) |
| PRIVACY-4: people control their data | Pass | Pass | Account → Privacy and data: what is remembered, a download of everything, and deleting the account ([PrivacyScreen.kt:288](../../feature/profile/src/main/kotlin/io/github/utshabasak/bookstorebd/feature/profile/PrivacyScreen.kt#L288)) |

## Findings and fixes

Severity is this project's own judgement of what someone could gain in practice.

| # | Finding in 0.10.0 | Severity | Test that fails without the fix |
| --- | --- | --- | --- |
| F1 | A phone whose keystore failed stopped the app at launch, again and again | Medium | SessionTest: "a signing key the phone can no longer use ends the session instead of stopping the app", and two more |
| F2 | A session renewal still on its way could undo a sign-out | Medium | SessionTest: "a renewal answered after signing out does not sign the person back in", and one more |
| F3 | Orders, messages and the profile stayed in the HTTP cache after signing out | Medium | SessionTest: "an answer to a signed-in request is not kept in the HTTP cache on disk", and one more |
| F4 | Chat photos stayed on disk after signing out | Medium | PrivateImagesTest: "chat photos are never written to the phone's storage", and one more |
| F5 | Backups carried the installation id, so a restored phone brought no new-device e-mail | Medium | BackupRulesTest: "only the settings and the language are backed up or moved to a new phone"; StoresTest: two more |
| F6 | The session was added to requests to any host. The server returns no such address | Low | NetworkTest: "the session goes to the API and to no other host" |
| F7 | Any host the app fetched from could lock it as out of date | Low | UpdateTest: "only the shop's server can say this version is too old" |
| F8 | A release that was withdrawn left the app locked for good | Medium | UpdateTest: "a withdrawn release does not leave the app locked" |
| F9 | An update could come from any address, at any size | Low | UpdateTest: "an APK from outside this repository's releases is not an update", and one more |
| F10 | An update's package, version and certificate were left to Android alone | Low | UpdateTest: "an APK with the right checksum but the wrong contents is thrown away" |
| F11 | An update that took over 90 seconds to download could never finish | Low | NetworkTest: "a slow download is given all the time it needs while it keeps moving" |
| F12 | A link's path was decoded twice, so it could name another screen | Low | AppEntryPointsTest: "a link's path is decoded once" |
| F13 | Another app could have this one open any https address in the browser | Low | AppEntryPointsTest: "only the website's own https pages are opened" |
| F14 | Another app could open a chat under a name and address of its choosing | Medium | MessageNotificationTest: "only this app's own notifications open a conversation" |
| F15 | Private notifications had no public version for the lock screen | Low | MessageNotificationTest: "a phone that hides private text while locked shows only what kind of thing arrived" |
| F16 | Reply and Mark as read did not ask for the phone to be unlocked | Medium | MessageNotificationTest: "answering or marking as read needs the phone unlocked" |
| F17 | A link could carry words of any length into the app | Low | SiteLinksTest: "an endless link is cut short" |
| F18 | A notification's link could change the website's address into another | Low | SiteLinksTest: "a page is opened on the website itself, whatever its link says" |
| F19 | A small photo was uploaded as the original file, with where it was taken | Medium | ImagePreparerTest: "a small photo is sent without the place it was taken", and two more |
| F20 | The phone's model was sent to GitHub and the picture host | Low | NetworkTest: "other hosts are not told what phone it is" |

## Areas looked at closely

### The updater in the GitHub build

- **Feed:** two sources, both over HTTPS: `update.json` on GitHub Releases and the server's
  configuration. The newer answer wins ([UpdateRepository.kt:73](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/repository/UpdateRepository.kt#L73)). Whichever says it, the APK now has to be one
  of this repository's release files (F9).
- **SHA-256:** computed as the file is written, and compared before anything else happens
  ([UpdateRepository.kt:157](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/repository/UpdateRepository.kt#L157)). It protects against a damaged download. It comes from the same
  place as the APK's address, so it cannot protect against a forged feed; the signature does.
- **Signature:** Android refuses an APK with another certificate. The app now reads the certificate,
  package and version itself first (F10). The published 0.10.0 APK was checked with `apksigner`: one
  signer, scheme v2, with the certificate in the [security policy](../../SECURITY.md).
- **Downgrade:** Android refuses a lower version, and the app now does too. On the emulator, an older
  build announced as 9.9.9 was downloaded, rejected and deleted.
- **Withdrawal:** in 0.10.0 a release that was taken back left the app locked. Now it unlocks (F8).

### Links and the main activity

`MainActivity` has to be open to other apps for links to work. Addresses such as
`https://evil.example`, `javascript:alert(1)`, `content://…`, `https://<site>@evil.example` and a
60,000-character search were sent to it on the emulator. Version 0.10.0 opened the two that led to
another https site in the browser. Version 0.11.0 ignores all of them, and cuts long ones short.

Android 13 and newer already hold back most intents from other apps that do not match what an
activity declares, so F13 and F14 matter most on Android 8 to 12.

### Backups

Version 0.10.0 left out two things by name, so everything else was included. Backing the app up and
restoring it on the emulator with Android's own backup manager brought back:

| Restored file | 0.10.0 | 0.11.0 |
| --- | :---: | :---: |
| `datastore/settings.preferences_pb`: theme, sorting, choices | Yes | Yes |
| The same file: installation id, push token, newest version seen, whether notifications were asked for | Yes | No longer in it |
| `androidx.appcompat…locales_record_file`: the app's language, on Android 12 and older | Yes | Yes |
| `shared_prefs/com.google.firebase.messaging.xml` | Yes | No |
| `datastore/FirebaseHeartBeat….preferences_pb` | Yes | No |
| `generatefid.lock`, `profileInstalled` | Yes | No |
| `datastore/session.preferences_pb`: the session | No | No |
| `databases/`: the offline copy | No | No |

The language file is read from the rules and appcompat's source; the emulator's Android keeps the
language itself. The push token is read from the code, as the emulator had not registered one.

### The refresh token, its key and signing out

- The token is stored encrypted, and is useless without the phone's signing key: the server checks a
  signature over the request, the time and the token's hash ([SessionManager.kt:185](../../core/data/src/main/kotlin/io/github/utshabasak/bookstorebd/core/data/session/SessionManager.kt#L185)).
- If the key can never be used again, the session ends and the person signs in afresh. If the
  keystore fails for a moment, the session is kept (F1).
- Signing out clears the phone first, then tells the server, and cannot be undone by a renewal still
  on its way (F2). It also empties the caches (F3, F4).
- Recent searches and viewed books belong to the phone rather than the account. They stay until they
  are cleared or turned off under Privacy and data.

### Notifications on the lock screen

A phone set to hide private notifications shows "Messages: Unlock your phone to see it", without a
name or a word (F15). A phone set to show everything shows the message, as its owner chose. Reply and
Mark as read need the phone unlocked on Android 12 and newer (F16). The update notice is public; it
names a version number only.

### What is left in the release APK

- **Keys:** one Google API key, the Firebase client key. It identifies the project and is
  [meant to be in the app](https://firebase.google.com/docs/projects/api-keys). There is no signing
  key, password, service account or server secret.
- **Addresses:** the shop's site and API, GitHub Releases or the Play listing, Google's Firebase and
  sign-in services, and links in libraries' error messages. No `localhost`, emulator or developer
  address, and no path from a developer's computer.
- **Logging:** HTTP logging is in debug builds only ([AppModule.kt:43](../../app/src/main/kotlin/io/github/utshabasak/bookstorebd/di/AppModule.kt#L43)). The app's own code logs one
  thing, an update that Android did not install.

## Accepted gaps

| Control | Why |
| --- | --- |
| NETWORK-2, certificate pinning | The site's certificate is issued and renewed by its host, on its own schedule. A pin that fell behind would cut everybody off, including from the update that would repair it. HTTPS with the system's authorities is what the web site relies on too |
| CODE-1, a recent Android only | Android 8.0 and newer keeps older phones able to use the shop. The protections that need a newer version, such as unlocking to reply, are used where they exist |
| PLATFORM-3, screenshots | Screens are not blocked from being captured: people keep pictures of orders and receipts, and share books. Password and code fields are the exception that matters, and passwords are drawn as dots |

## MobSF findings

Every finding MobSF reports on the 0.11.0 `githubRelease` APK. The `playRelease` APK has the same
ones, without the permission to install packages.

| MobSF finding | MobSF's level | Verdict | Reason |
| --- | --- | --- | --- |
| No signing certificate | High | False positive | The local build is unsigned on purpose. Published APKs are signed in GitHub Actions; 0.10.0 was checked with `apksigner` |
| Trusts system certificates | Warning | False positive | That is the restriction: the system's authorities and no others, not even ones the person adds |
| Can be installed on Android 8.0 | Warning | Confirmed | True, and [accepted](#accepted-gaps) |
| Application data can be backed up | Warning | Confirmed | True on purpose, for the settings. What else was included is F5, now fixed |
| Exported service: WorkManager `SystemJobService` | Warning | False positive | Needs `BIND_JOB_SERVICE`, which only Android itself holds |
| Exported receiver: WorkManager `DiagnosticsReceiver` | Warning | False positive | Needs `DUMP`, which only the system and `adb` hold |
| Exported service: Google sign-in `RevocationBoundService` | Warning | False positive | Needs a permission that Google Play services holds under its own signature |
| Exported receiver: Firebase `FirebaseInstanceIdReceiver` | Warning | False positive | Needs the `SEND` permission of Google's messaging service. A push carries an id only |
| Exported receiver: `ProfileInstallReceiver` | Warning | False positive | Needs `DUMP`, which only the system and `adb` hold |
| SHA-1 is a weak hash | Warning | False positive | In Firebase and Google libraries, as an identifier. The app's own source uses SHA-256 only |
| Files may contain hardcoded sensitive information | Warning | False positive | Names of fields and settings, such as `refresh_token`, not their values |
| Raw SQL queries | Warning | False positive | Code generated by Room and WorkManager, with bound values |
| Insecure random number generator | Warning | False positive | Library code (backoff, hashing, animation). The app's own source uses `SecureRandom` only |
| Creates a temporary file | Warning | False positive | Library code; the app's own source creates none |
| May contain hardcoded secrets | Warning | False positive | Screen labels such as "Password", database schema hashes (Room, WorkManager), OkHttp's list of blocked certificates, the WebSocket constant, compiler build ids, and the Firebase app id, which is public |
| The app logs information | Info | False positive | Libraries' own messages. The app logs only an update that was not installed, and no HTTP in a release |
| Clear text traffic is not allowed | Secure | Confirmed | A strength |
| Uses certificate pinning | Secure | False positive | OkHttp contains the feature; the app does not use it (NETWORK-2) |
| No trackers | Secure | Confirmed | A strength |
| Dangerous permissions | Hotspot | Confirmed | Camera for the ISBN scanner, notifications, and installing its own updates in the GitHub build. Each is asked for when it is used |

### Before and after

Generated from MobSF's reports of the two versions, built and scanned the same way.

| | GitHub 0.10.0 | GitHub 0.11.0 | Play 0.10.0 | Play 0.11.0 |
| --- | ---: | ---: | ---: | ---: |
| High findings | 1 | 1 | 1 | 1 |
| Warning findings | 14 | 14 | 14 | 14 |
| Info findings | 1 | 1 | 1 | 1 |
| Secure findings | 3 | 3 | 3 | 3 |
| Hotspot findings | 1 | 1 | 1 | 1 |
| Security score, of 100 | 52 | 52 | 52 | 52 |
| Trackers | 0 | 0 | 0 | 0 |
| Permissions | 12 | 12 | 11 | 11 |

MobSF reads patterns in compiled code, and the same libraries and settings give the same patterns, so
nothing moves: 52 before and 52 after, with the missing signature of a local build counted against both. What changed is
behaviour, which the same steps on the emulator show:

| Step | 0.10.0 | 0.11.0 |
| --- | ---: | ---: |
| Account answers left in the HTTP cache after signing out | 8 | 0 |
| Chat photos left on disk after signing out | 1 | 0 |
| App files restored from a backup | 5 | 1 |
| An intent naming a chat with an address and name of its own choosing | Opened | Ignored |
| Two links to other https sites | Opened | Ignored |
| A release announced, then withdrawn, and the app restarted | Locked | Unlocked |
| An older build announced as the newest | Not tried | Rejected |
| Updating from 0.10.0 with the app's own updater | | Works, still signed in |

## How to repeat this

```bash
./gradlew assembleGithubRelease assemblePlayRelease
docker run -d --name mobsf --network none \
  opensecurity/mobile-security-framework-mobsf@sha256:89fdf6fee6113c090bac7407f1fc0a0d3615e25075229b130d4fcee40ee5ba80
```

Copy the APKs in with `docker cp` and use MobSF's REST API through `docker exec`. With no network the
container cannot contact the live site, which MobSF would otherwise ask for its app-link file. Build
the debug app with `-Pbookstore.debugSite` and `-Pbookstore.releaseFeed` pointing at your own
computer to test on a device.

Found something this page misses? Please report it privately, as the
[security policy](../../SECURITY.md) describes.
