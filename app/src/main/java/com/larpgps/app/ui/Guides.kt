package com.larpgps.app.ui

/** In-app help text. docs/ mirrors the privacy policy. */
object Guides {
    fun developerOptions(samsung: Boolean) = if (samsung)
        "Open Settings › About phone › Software information and tap Build number seven times. Enter your PIN if asked. Developer options then appears at the bottom of Settings."
    else
        "Open Settings › About phone and tap Build number seven times. Developer options is usually under Settings › System."

    const val MOCK_APP = "In Developer options, find Select mock location app (in the Debugging section) and choose Larp GPS."

    fun battery(samsung: Boolean) = if (samsung)
        "For long sessions:\n\n1. Settings › Battery (or Device care › Battery) › Background usage limits. Remove Larp GPS from Sleeping apps and Deep sleeping apps, and add it to Never sleeping apps (One UI 7 and later: Never auto sleeping apps).\n\n2. Settings › Apps › Larp GPS › Battery › Unrestricted.\n\nMenu names differ between One UI versions; searching Settings for \"sleeping apps\" finds the list. Power saving mode can still slow updates."
    else
        "For long sessions, open Larp GPS in Settings › Apps and set Battery to Unrestricted (or turn off battery optimisation). Manufacturers name this differently."

    const val TILE = "Swipe down twice to open Quick Settings, tap the + or edit button (on newer One UI: the pencil, then Edit), and drag the Larp GPS tile into your panel.\n\nThe tile starts your last selected location, or stops a running session. If setup is incomplete it opens the app instead."

    const val TROUBLESHOOTING = "Simulation stops by itself: apply the battery guide, and do not swipe Larp GPS away with a task killer.\n\n\"Not the selected mock location app\": re-select it in Developer options; updates and reinstalls can clear it.\n\nAnother app ignores the location: Android labels it as mock, and some apps reject mock locations. Larp GPS does not hide that label.\n\nLocation looks stuck after stopping: toggle Location off and on, or wait for a fresh GPS fix outdoors.\n\nAfter a reboot nothing restarts on its own. Open the app and start again."

    const val PRIVACY = "Larp GPS has no accounts, analytics, advertising or tracking, and no server of its own.\n\nStored only on this phone: saved locations, folders, routes, schedules, history of simulated locations, recent searches and your settings. Real device location history is never recorded. Android cloud backup is disabled for the app.\n\nYou can turn history off, delete entries, or clear all local data in Settings. A short list of recent errors, without coordinates, is kept for the diagnostics page and is never sent anywhere.\n\nUninstalling removes everything except files you exported."

    const val NETWORK = "Requests go directly from your phone over HTTPS, and each provider sees your IP address.\n\n• Maps: tiles.openfreemap.org receives the map areas you view.\n• Satellite: tiles.maps.eox.at (or your own provider) receives the areas you view.\n• Search and place names: photon.komoot.io receives your search text and the coordinates of points you select.\n• Road routes: routing.openstreetmap.de receives your route points (including your real position if you choose My location as one), only for road modes (walking, running, cycling, driving, highway, or Custom with Follow roads).\n• Update check: api.github.com is asked for the newest Larp GPS release, at most once a day unless you press Check. No device details or location are included. Turn it off in Settings › Updates.\n• Google Play services receives simulated locations on this device so that apps using its location API see them.\n\nOffline, you can still enter coordinates and play straight-line or previously saved road routes. Map tiles appear only where already cached; there is no full offline map."

    const val ATTRIBUTION = "Dark and Standard maps: OpenFreeMap (openfreemap.org), © OpenMapTiles (openmaptiles.org), data © OpenStreetMap contributors (openstreetmap.org/copyright).\n\nSatellite: Sentinel-2 cloudless (s2maps.eu) by EOX IT Services GmbH, contains modified Copernicus Sentinel data 2016 & 2017, CC BY 4.0. Resolution is about 10 m per pixel, so the street map (OpenFreeMap) takes over when you zoom in close.\n\nSearch: Photon by komoot. Road routes: OSRM on FOSSGIS servers. Data © OpenStreetMap contributors. Fix the map: openstreetmap.org/fixthemap"

    const val LICENSES = "• MapLibre Native for Android: BSD 2-Clause\n• AndroidX, Jetpack Compose, Material 3, Room, DataStore, Core SplashScreen: Apache 2.0\n• Kotlin and kotlinx.coroutines: Apache 2.0\n• Google Play services Location: Android Software Development Kit License\n• OSRM: BSD 2-Clause; Photon: Apache 2.0 (used as online services)\n• Typeface: your device's system sans-serif\n\nMapLibre Native copyright © MapLibre contributors and Mapbox. Licence notices are in docs/THIRD_PARTY.md in the project."

    const val DEVELOPER = "Larp GPS is a free, local-only utility built with Kotlin and Jetpack Compose."
}
