# <img src="docs/icon.svg" alt="NoGogi" width="42" align="absmiddle"> NoGogi

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.nogogi.app%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fimartayan%2Fnogogi%22%2C%22author%22%3A%22imartayan%22%2C%22name%22%3A%22NoGogi%22%7D"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54"></a>

NoGogi is an offline Android app for checking ingredient lists and restaurant menus for vegetarian and vegan diets. Point your camera at a label or menu (or share an image from another app) to highlight meat, fish, broth, gelatin, dairy, and egg ingredients directly on the photo.

It supports **Korean** and **Japanese** (with optional offline translation to English), and automatically recognizes **English, French, German, and Spanish**.

> **Experimental:** This app is still early and its ingredient dictionaries are not exhaustive. Words may be missing or misclassified, and OCR can misread small or curved text. Always double-check labels yourself if you have strict dietary needs or allergies. If you spot a missing ingredient or an inaccurate match, please [open an issue](https://github.com/imartayan/nogogi/issues).

## Download

1. Tap the **Get it on Obtainium** badge above for automatic updates, or download the latest `NoGogi-*-arm64.apk` manually from [GitHub Releases](https://github.com/imartayan/nogogi/releases/latest) (requires Android 8.0+ on an `arm64-v8a` phone).
2. Open the APK on your phone and allow installing from your browser/Files app when prompted.
3. Open NoGogi while on Wi-Fi and tap the download icon next to `KR→EN` (and `JP→EN` if needed) to grab the offline translation packs (~30 MB each). Once downloaded, the icon disappears and scanning works fully offline.

## What it does

* **Color-coded highlights** on the photo and in the summary header:
  * 🔴 **Meat:** pork, beef, chicken, ham, sausage, and meat dishes (`불고기`, `돈까스`, `とんかつ`, ...).
  * 🔵 **Fish / Seafood:** fish, anchovy, shrimp, squid, shellfish, fish cake (`어묵`, `かまぼこ`), and seafood dishes.
  * 🟡 **Caution:** broths, dashi, stocks, fish sauce, gelatin, lard, ambiguous dishes (`김치찌개`, `떡볶이`, `ラーメン`, `味噌汁`), and translation fallback hits.
  * 🟣 **Dairy / Eggs / Honey:** milk, butter, cheese, whey, eggs, honey. When nothing else is flagged, the banner still shows green for vegetarians.
* **Trace filtering and whitelists:** ignores shared-facility / "may contain traces" disclaimers and common plant-based false positives (`콩고기`, `다시마`, `두유`, `大豆ミート`, `昆布だし`, `oyster mushroom`, `cocoa butter`, `pâte`, `Austernpilze`).
* **Custom dictionary:** add, edit, sort, and import/export your own words (including `Safe` whitelists) as JSON from Settings.
* **Crop, zoom, history, export, and share:** crop tightly around small ingredient tables, tap scanned photos to pinch-zoom, tap any detected ingredient to jump to its translation line, toggle category visibility per scan or as a global default, revisit or delete past scans, export annotated photos to Gallery or Share, and share images directly from other apps into NoGogi.
* **Online barcode lookup:** live EAN/UPC scanner using [Open Food Facts](https://world.openfoodfacts.org/) and optionally [Food Safety Korea](https://www.foodsafetykorea.go.kr/) (with a free API key in Settings).

## Models and dependencies

Scanning runs locally on-device:

* **OCR:** [Google ML Kit Text Recognition v2](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) (Korean and Japanese models bundled offline; both also read Latin scripts).
* **Offline translation:** [Google ML Kit On-Device Translation](https://developers.google.com/ml-kit/language/translation/android) (~30 MB per language pack, downloaded once on Wi-Fi).
* **Barcode scanning:** [Google ML Kit Barcode Scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android) (bundled offline).
* **Dictionaries:** per-language JSON files under `app/src/main/assets/dictionaries/` (`ko.json`, `ja.json` etc). Adding a new Latin language only requires dropping a new `<lang>.json` file in that folder.
* **App stack:** Kotlin, [Jetpack Compose](https://developer.android.com/compose), and [CameraX](https://developer.android.com/media/camera/camerax) (`minSdk 26`).

## Building from source

Requires **JDK 21** and the **Android SDK**.

```bash
# Run unit tests and build the debug APK
./gradlew testDebugUnitTest assembleDebug

# Install or update on a connected phone
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
