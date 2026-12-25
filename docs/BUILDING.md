# Building Predrop

## Automated builds

The GitHub Actions workflow at `.github/workflows/build.yml` runs on pushes to `main`, pull requests, and manual dispatch.

It creates:
- A debug Android APK using JDK 17, Android SDK, and Gradle 8.7.
- A self-contained Windows x64 single-file application using .NET 8.

Open the repository's **Actions** tab, select the latest **Build Predrop** run, and download:
- `Predrop-Android-APK`
- `Predrop-Windows-x64`

The Windows artifact contains the executable and any files emitted by .NET publish.

## Local Android build

Install JDK 17, Android SDK, and Gradle 8.7, then run from the `android` directory:

```sh
gradle assembleDebug
```

APK output: `android/app/build/outputs/apk/debug/app-debug.apk`

## Local Windows build

Install the .NET 8 SDK on Windows:

```powershell
dotnet publish windows/Predrop.Desktop/Predrop.Desktop.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o artifacts/windows
```

## Current limitations

These are initial runnable UI shells. Device discovery, pairing, and actual network file transfer are not implemented yet. Do not treat these builds as a functional file-sharing release.
