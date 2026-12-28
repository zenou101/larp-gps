# Third-party notices

| Component | Licence | Source |
|---|---|---|
| MapLibre Native for Android | BSD 2-Clause | https://github.com/maplibre/maplibre-native |
| AndroidX, Jetpack Compose, Material 3, Room, DataStore, SplashScreen | Apache 2.0 | https://developer.android.com/jetpack |
| Kotlin, kotlinx.coroutines | Apache 2.0 | https://github.com/JetBrains/kotlin |
| Google Play services Location | Android SDK Licence | https://developers.google.com/android |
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

Full Apache 2.0 text: https://www.apache.org/licenses/LICENSE-2.0

## MapLibre Native (BSD 2-Clause)

Copyright (c) MapLibre contributors and Mapbox. Redistribution and use in source and binary forms, with or without
modification, are permitted provided that redistributions retain the above copyright notice, this list of conditions and
the following disclaimer (in source, or in documentation for binary forms). THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT
HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DAMAGES ARISING FROM THE USE OF THIS SOFTWARE.
