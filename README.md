# sony-photo-transfer

A simple Android app to wirelessly transfer photos from a Sony a6400 to your phone.

Pick a few photos on the phone, tap **Save to Gallery**, and they land in `DCIM/Sony a6400`. No background auto-transfer, by design.

## How it works

The a6400's **Send to Smartphone** mode turns the camera into a Wi-Fi access point with a DLNA media server on port `64321`. The app:

1. Joins the camera's Wi-Fi with `WifiNetworkSpecifier` (Android shows a one-tap "connect to device" dialog), or uses the camera network if you already joined it in Wi-Fi settings.
2. Calls `bindProcessToNetwork()` so the app's traffic goes to the camera even though that network has no internet. Other apps keep using mobile data.
3. Browses the UPnP `ContentDirectory` (`PushRoot`, falling back to `PhotoRoot`), shows thumbnails in a grid, and downloads the original JPEGs you select.
4. Saves them with `MediaStore` (no storage permission needed on Android 10+).
5. On disconnect, sends Sony's `X_TransferEnd` so the camera leaves Send to Smartphone mode.

Protocol details come from [ImagingEdge4Linux](https://github.com/schorschii/ImagingEdge4Linux), which lists the ILCE-6400 as tested.

### Known limits

- **No RAW.** The camera's Send-to-Smartphone server never serves `.ARW`. For RAW-only shots you get the large JPEG preview, marked "JPEG preview" in the grid. Shoot RAW+JPEG if you want full-size JPEGs.
- **Stills only** for now; videos are hidden.
- Camera address defaults to `192.168.122.1`; the app prefers the DHCP server address Android reports.

## Using it

On the camera: **MENU › Network › Send to Smartphone › Select on Smartphone**. Enter the Wi-Fi password the camera shows (the SSID is optional; leave it blank to pick any `DIRECT-…` network). The app remembers both.

## Building

Requires JDK 17+ and the Android SDK (compileSdk 37.2).

```bash
./gradlew testDebugUnitTest   # protocol parser + client tests (MockWebServer)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the folder in Android Studio.

## Releases (GitHub Actions)

`.github/workflows/build.yml` runs the tests and builds a signed, minified release APK on every push to `main` (kept as a workflow artifact for 14 days). Pushing a `v*` tag also publishes the APK as a GitHub Release:

```bash
git tag v0.2.0 && git push origin v0.2.0
```

Every release has to be signed with the same key, or Android refuses to install it over the last one. Create the keystore once, on your own machine:

```bash
keytool -genkeypair -keystore sony-photo-transfer.p12 -storetype PKCS12 \
  -alias release -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=sony-photo-transfer"
base64 -w0 sony-photo-transfer.p12 > keystore.b64
```

Add these repository secrets (Settings › Secrets and variables › Actions):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `keystore.b64` |
| `SIGNING_KEYSTORE_PASSWORD` | the keystore password |
| `SIGNING_KEY_ALIAS` | `release` |
| `SIGNING_KEY_PASSWORD` | same as the keystore password (PKCS12 uses one password) |

Back up the `.p12` and its password somewhere safe, then delete `keystore.b64`. If you lose the key, you'll have to uninstall the app (and lose its saved settings) to install a build signed with a new one.

To sign a local release build, export `SIGNING_KEYSTORE_PATH` plus the three password/alias variables above and run `./gradlew assembleRelease`.

## Unverified so far

The code builds and the unit tests pass, but it hasn't been run against a real a6400 yet. The test fixtures are hand-written from the DLNA spec, not captured from the camera.
