# AOSPA Organization & ROM Live Updates (`com.anshuman.aospa.orgupdate`)

Production Material 3 Expressive Android application for tracking live GitHub organization activity, ROM updates, repository histories, and in-app commit diffs on AOSPA builds.

## Architecture

```
device/nothing/Tetris/app/orgupdates/
├── app/            # Application entry, MainActivity, AndroidManifest, resources, Gradle app module
├── core/           # AppResult, TimeFormatter, OkHttp + LRU AvatarImageLoader
├── device-config/  # Strict separation of permanent OwnerProfileConfig vs DeviceMaintainerConfig
├── domain/         # Domain models, DiffParser, SyntaxTokenizer, CommitAggregator, LinkHeaderParser + JUnit tests
├── network/        # OkHttp3 GitHub REST API v3 client (ETag 304, Link pagination, rate-limit tracking, retry)
├── data/           # Room offline cache (orgs, repos, commits, commit detail diffs, ETags) + DataStore prefs
├── repository/     # Offline-first OrgUpdatesRepository + battery-friendly WorkManager OrgSyncWorker
└── ui/             # DolbyAtmos-styled Material 3 Expressive UI (Dynamic + Light + Dark + AMOLED Black)
```

## AOSPA Device-Tree Integration

Everything is self-contained inside the device tree (`device/nothing/Tetris`):
- App source: `device/nothing/Tetris/app/orgupdates/`
- Build integration: `device/nothing/Tetris/org_updates.mk` (inherited by `device/nothing/Tetris/device.mk`)
- SELinux property label: `device/nothing/Tetris/sepolicy/private/property_contexts` (`ro.aospa.dolby. u:object_r:build_prop:s0`)
- Installed as a standard unprivileged `system_ext` system app (`OrgUpdates`, package `com.anshuman.aospa.orgupdate`), injected into **Settings → System → Org Updates** alongside Tetris Parts, with an in-app **Hide from App Drawer** toggle in Appearance & Sync.

### Build inside AOSPA (Soong)

```bash
source build/envsetup.sh
lunch aospa_<device>-user
m OrgUpdates OrgUpdatesUnitTests
```

### Build standalone (Gradle)

```bash
cd device/nothing/Tetris/app/orgupdates
./gradlew assembleRelease \
  -PDOLBY_GITHUB_ORG="AOSPA-ON-CMF-PHONE-1" \
  -PDOLBY_DEVICE_MAINTAINER="Your Name" \
  -PDOLBY_DEVICE_NAME="Your Device"
```

## Device Maintainer Configuration

Device maintainers configure device-specific identity in their device tree (`aospa_<device>.mk` before inheriting `aospa-target.mk`) without modifying app source code:

```makefile
DOLBY_DEVICE_MAINTAINER := Your Name
DOLBY_DEVICE_NAME := CMF Phone 1
```

Organization owner identity is configured independently at the ROM/organization level and is never replaced by `DOLBY_DEVICE_MAINTAINER`:

```makefile
DOLBY_GITHUB_ORG := AOSPA-ON-CMF-PHONE-1
DOLBY_OWNER_NAME := Anshuman Ahirwar
DOLBY_OWNER_GITHUB := https://github.com/AOSPA-ON-CMF-PHONE-1
```

## Testing & Debugging

- **Host unit tests (DiffParser, CommitAggregator, SyntaxTokenizer, LinkHeaderParser, Owner/Maintainer isolation)**:
  ```bash
  m OrgUpdatesUnitTests
  java -cp out/host/linux-x86/framework/OrgUpdatesUnitTests.jar org.junit.runner.JUnitCore \
    com.anshuman.aospa.orgupdate.domain.OrgUpdatesDomainTest
  ```
- **Verify device properties on a booted ROM**:
  ```bash
  adb shell getprop | grep ro.aospa.dolby
  ```
- **Inspect WorkManager sync state & logs**:
  ```bash
  adb shell dumpsys jobscheduler | grep -A 15 com.anshuman.aospa.orgupdate
  adb logcat -s OrgUpdates WM-WorkerWrapper OkHttp
  ```
- **API rate limits**: Public repositories work with zero authentication (60 requests/hour + zero-cost ETag 304 conditional requests). Users can optionally enter a personal access token inside the app's Appearance & Sync sheet (stored privately on-device, never embedded in the APK) for 5,000 requests/hour.
