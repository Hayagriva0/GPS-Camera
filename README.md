<div align="center">

# 📸📍 GPS Camera 🗺️✨

**Capture every moment with real-time GPS coordinates, street addresses, live weather, sensors & satellite maps — burned right onto your photo!**

![Android](https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)
![Zero API Keys](https://img.shields.io/badge/API%20Keys-None%20Required-00C853?style=for-the-badge)
![Privacy First](https://img.shields.io/badge/Privacy-On--Device%20Only-10B981?style=for-the-badge)

</div>

---

## 🌟 About The Project

**GPS Camera** is a fast, modern, privacy-first Android camera app built with **Kotlin** and **Jetpack Compose (Material 3)**! 🎯 Whether you're documenting field inspections, site visits, deliveries, real estate, or travel adventures, every photo gets automatically stamped with **verified location metadata** and genuine **EXIF 2.31 GPS tags** — all with **zero paid API keys** and **100% local storage**. 🔒📸

---

## 📱 App Screenshots

<div align="center">

| 📸 Live GPS Camera | 🏠 Smart Dashboard | 🔍 Photo Details |
| :---: | :---: | :---: |
| <img src="public/assets/aistudio/playstore_01_398c679c.png" alt="Capture photos with live GPS stamp" width="230" /> | <img src="public/assets/aistudio/playstore_02_aa6b06d3.png" alt="Home Dashboard" width="230" /> | <img src="public/assets/aistudio/playstore_03_8ae16e22.png" alt="Photo Details with metadata" width="230" /> |

| 🎨 Stamp Template Designer | 🌦️ Weather & Live Sensors |
| :---: | :---: |
| <img src="public/assets/aistudio/playstore_04_b8b1cdf7.png" alt="Design your own stamp template" width="230" /> | <img src="public/assets/aistudio/playstore_05_64dd5ae0.png" alt="Weather and live sensors" width="230" /> |

| 📍 Map Pin & Custom Address | ⚙️ Capture & Format Settings |
| :---: | :---: |
| <img src="public/assets/aistudio/playstore_06_498ad15e.png" alt="Edit address and pin on map" width="230" /> | <img src="public/assets/aistudio/playstore_07_16fa897e.png" alt="Fine-tune capture and format" width="230" /> |

</div>

---

## ✨ Key Features

- 📸 **Live Camera & Real-Time Stamp HUD** — Powered by CameraX with zoom presets (`1x`, `2x`, `5x`), exposure slider, grid toggle, flash modes, front/rear camera switching, and a crisp live overlay preview.
- 🗺️ **Zero-Key Hybrid & Satellite Maps** — High-resolution Web Mercator map previews and an interactive slippy-tile **Photo Map** built from public ArcGIS imagery tiles with disk + memory caching (no Google Maps billing or API key needed!).
- 📍 **Custom & Saved Addresses** — Pin exact locations on an interactive map, search any area (Android Geocoder + OpenStreetMap Nominatim), configure a geofence radius (`25 m – 1000 m`), and auto-apply or manually override the stamp address.
- 🌦️ **Live Weather & Environmental Sensors** — Real-time temperature, wind speed, humidity (via Open-Meteo), altitude, GPS accuracy, compass heading, and magnetic field (`µT`).
- 🎨 **Advance Stamp Template Studio** — Switch between **Dark** and **White** stamp styles, toggle every field (Plus Code, coordinates, date/time, project/site notes, sensors), pick built-in logo presets, or add a custom logo via the zero-permission Android Photo Picker.
- 🗂️ **Gallery, Detail Viewer & Quick Share** — Pinch-to-zoom viewer, full EXIF metadata summary, one-tap **View on Map**, and native Android sharing.
- 📶 **Offline-First With Auto Sync** — Captures seamlessly without internet and automatically resolves missing street addresses in the background via WorkManager once connectivity returns.
- 🔒 **Privacy-First Architecture** — Photos live in your device's `MediaStore` (`Pictures/GPS Camera`), records stay in local **Room**, backups of private GPS tables are disabled, and street addresses are never logged.

---

## 🛠️ Tech Stack & Tools

| Category | Tools & Libraries |
| :--- | :--- |
| **Language** | Kotlin 2.4, Coroutines & StateFlow |
| **UI & Design** | Jetpack Compose, Material 3, Navigation Compose (type-safe routes), Light/Dark/Auto themes |
| **Camera & Media** | CameraX 1.5, AndroidX ExifInterface (EXIF 2.31 GPS tags), Coil Compose |
| **Location & Sensors** | FusedLocationProviderClient, Android SensorManager (Rotation Vector / Compass / Magnetometer) |
| **Data & Offline Sync** | Room 2.7 (KSP), DataStore Preferences, WorkManager |
| **Networking & Maps** | OkHttp, `kotlinx.serialization`, ArcGIS World Imagery tiles, Open-Meteo Weather, Nominatim Geocoding |
| **Testing** | JUnit 4, Robolectric, Coroutines Test |

---

## 🏗️ Project Structure

```text
app/src/main/java/com/example/
├── di/              # Manual constructor DI container (AppContainer)
├── data/
│   ├── local/       # Room database, DAOs & entities (photos, saved addresses)
│   ├── location/    # Live GPS telemetry, compass sensors & address resolver
│   ├── maps/        # Slippy-tile fetcher, Web Mercator math & area search
│   ├── preferences/ # DataStore user preferences & stamp config
│   ├── repository/  # Photo & SavedAddress repositories
│   ├── storage/     # MediaStore JPEG & EXIF writer
│   ├── sync/        # WorkManager background offline address sync
│   └── weather/     # Open-Meteo live weather client
├── stamp/           # Bitmap stamp compositor & confined custom logo storage
├── ui/              # Compose screens (camera, dashboard, gallery, map, address, settings)
├── util/            # Coordinate (Decimal/DMS), Plus Code, date/time & unit formatters
└── viewmodel/       # MVVM ViewModels with Lifecycle-aware StateFlow
```

---

## 🚀 Getting Started

1. **Clone the repository** 📥
   ```bash
   git clone <your-repo-url>
   cd <your-repo-folder>
   ```
2. **Open in Android Studio** 💻
   - Requires **JDK 11+** and **Android SDK 36** (supports devices running **Android 7.0 / API 24+**).
   - No API keys or `.env` secrets are required to build and run! 🎉
3. **Run the app** ▶️
   - Build and launch on any Android device or emulator, grant **Camera** and **Location** permissions, and start snapping!
4. **Run unit tests** 🧪
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```

---

<div align="center">

**Built with Kotlin, Jetpack Compose & zero paid API keys** 💚📍📸

</div>
