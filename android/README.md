# PhotoLayout for Android

Android port of PhotoLayout (`ca.teamdman.photolayout`). Combines JPEG and PNG photos in pairs into printable 1200 × 1800 JPEGs (quality 75). Portrait inputs rotate 90° clockwise, and each photo scales and center-crops to fill its 1200 × 900 half.

## Behavior

- **Add files**: Select JPEG or PNG images in pairing order (or share photos to PhotoLayout from Gallery/Photos). Duplicate URIs are skipped with a summary dialog.
- **Reorder and preview**: Move photos up or down, remove individual items, or tap any photo to preview it (including a live toggle for the stitched 1200 × 1800 pair).
- **Output folder**: Defaults to `Pictures/PhotoLayout` (MediaStore, zero runtime storage permissions required on Android 10+). Tap **Choose folder** to select any custom folder via Android's folder picker; both input and output picker locations are remembered between launches.
- **Numbered runs and filenames**: Each run creates a new numbered folder (`1`, `2`, `3`, …) and writes `<first><separator><second>.jpg` (default `+`), adding `_1`, `_2`, … when pairs share a name.
- **Validation and progress**: Alerts before writing if the list has an odd number of photos. Shows byte-weighted progress, throughput, and ETA during stitching, then lets you open or share the resulting JPEGs.

## Build and test

Requires JDK 17+ and Android SDK platform 35 (or 36) with build-tools containing `d8.jar` (no Gradle download required).

```powershell
# Run host JVM unit and end-to-end image stitching tests
pwsh -NoProfile -File check-tests.ps1

# Build, align, sign, and verify build/photolayout.apk
pwsh -NoProfile -File build-apk.ps1 -SdkRoot <path-to-android-sdk>
```

If `ANDROID_SDK_ROOT` or `ANDROID_HOME` is set (or the SDK is at `%LOCALAPPDATA%\Android\Sdk`), `-SdkRoot` can be omitted.

## Install on phone

Connect the phone with USB debugging enabled and run:

```powershell
adb install -r build\photolayout.apk
```

Or transfer `build\photolayout.apk` to the phone and open it to sideload.
