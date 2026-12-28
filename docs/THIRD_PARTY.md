# Third-party notices

This project's own licences: [LICENSING.md](LICENSING.md). The first table is about the Android app.

| Component | Licence | Source |
|---|---|---|
| MapLibre Native for Android 13.8.1 | BSD 2-Clause, and the licences of the components in it | https://github.com/maplibre/maplibre-native |
| MapLibre Gestures | BSD 2-Clause | https://github.com/maplibre/maplibre-gestures-android |
| AndroidX, Jetpack Compose, Material 3, Room, DataStore, SplashScreen | Apache 2.0 | https://developer.android.com/jetpack |
| Protocol Buffers (inside DataStore) | BSD 3-Clause | https://github.com/protocolbuffers/protobuf |
| Kotlin, kotlinx.coroutines, AtomicFU, JetBrains Annotations | Apache 2.0 | https://github.com/JetBrains/kotlin |
| OkHttp, Okio | Apache 2.0 | https://github.com/square/okhttp |
| Gson, Guava ListenableFuture | Apache 2.0 | https://github.com/google/gson, https://github.com/google/guava |
| Timber | Apache 2.0 | https://github.com/JakeWharton/timber |
| JSpecify | Apache 2.0 | https://github.com/jspecify/jspecify |
| Google Play services Location, Base, Basement, Tasks | Android Software Development Kit License. Not open source | https://developers.google.com/android |
| JUnit 4 (tests only) | EPL 1.0 | https://junit.org/junit4 |
| Robolectric (tests only) | MIT | https://robolectric.org |

## Online services and map data

- OpenFreeMap tiles and styles: "OpenFreeMap © OpenMapTiles Data from OpenStreetMap". Standard mode uses the Liberty style; Dark mode is this project's own style over the same tiles.
- OpenStreetMap data: © OpenStreetMap contributors, ODbL. https://www.openstreetmap.org/copyright
- Photon search (komoot): fair use, heavy use is throttled. https://photon.komoot.io
- FOSSGIS OSRM routing: at most one request per second, no heavy use. https://routing.openstreetmap.de/about.html
- Sentinel-2 cloudless (2016 layer) by EOX IT Services GmbH, CC BY 4.0, contains modified Copernicus Sentinel data 2016 & 2017. https://s2maps.eu. Zoomed in close, this project's light style over OpenFreeMap tiles takes over.
- iPhone app: maps, search and place names by Apple Maps (MapKit), road routes by FOSSGIS OSRM. It contains no third-party code.
- Larp GPS Bridge (`bridge/`) is a separate program under GPL-3.0-or-later, because it contains pymobiledevice3. It also uses pywebview (BSD), segno (BSD), defusedxml (PSF), cryptography (Apache 2.0 or BSD) and MapLibre GL JS (BSD). Its download lists every component and licence.

## Full texts

The Android app contains the complete, unchanged texts and shows them under Settings › About › Software licences:

- [MapLibre Native and its components](../app/src/main/assets/licenses/maplibre-native.txt)
- [MapLibre Gestures](../app/src/main/assets/licenses/maplibre-gestures.txt)
- [Protocol Buffers](../app/src/main/assets/licenses/protobuf.txt)
- [Apache License 2.0](../app/src/main/assets/licenses/apache-2.0.txt)
- Android Software Development Kit License: https://developer.android.com/studio/terms

Bridge's download contains `THIRD_PARTY_LICENSES.txt`, which `bridge/build.py` collects from the packages it was built with.
