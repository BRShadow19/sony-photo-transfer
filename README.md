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

## Unverified so far

The code builds and the unit tests pass, but it hasn't been run against a real a6400 yet. The test fixtures are hand-written from the DLNA spec, not captured from the camera.
