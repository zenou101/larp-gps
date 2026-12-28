# Larp GPS privacy policy

Larp GPS has no accounts, analytics, advertising or tracking, and no server of its own.

Stored only on this phone: saved locations, folders, routes, schedules, history of simulated locations, recent searches and your settings. Real device location history is never recorded. Android cloud backup is disabled for the app.

A short list of recent errors, without coordinates, is kept for the diagnostics page and is never sent anywhere.

Copy and Share send coordinates only when you tap them. You can turn history off, delete entries, or clear all local data in Settings. Uninstalling removes everything except files you exported.

## Network providers

Requests go directly from your phone over HTTPS, and each provider sees your IP address.

• Maps: tiles.openfreemap.org receives the map areas you view.
• Satellite: tiles.maps.eox.at (or your own provider) receives the areas you view.
• Search and place names: photon.komoot.io receives your search text and the coordinates of points you select.
• Road routes: routing.openstreetmap.de receives your route points (including your real position if you choose My location as one), only for road modes (walking, running, cycling, driving, highway, or Custom with Follow roads).
• Update check: api.github.com is asked for the newest Larp GPS release, at most once a day unless you press Check. No device details or location are included. Turn it off in Settings › Updates.
• Google Play services receives simulated locations on this device so that apps using its location API see them.

Offline, you can still enter coordinates and play straight-line or previously saved road routes. Map tiles appear only where already cached; there is no full offline map.

## iPhone app

The iPhone app follows the same rules: no accounts, analytics, advertising, tracking or server. Saved places, folders, routes, schedules, simulated history, recent searches and settings stay on the iPhone and are left out of backups. A saved route that uses My location as a point contains that position. It asks api.github.com for the newest release under the same rules as the Android app, and this can be turned off.

• Apple Maps receives the map areas you view, your searches, and the coordinates of points you tap, to name them.
• routing.openstreetmap.de receives your route points for road modes, as above.

• Larp GPS Bridge, only if you pair your PC: it receives the places and routes you simulate, directly over your local network, encrypted. The pairing key stays in the iPhone's Keychain.

Location permission is asked for only when you tap My location or Recentre. The app has no update check.

## Larp GPS Bridge (Windows)

No account, analytics, advertising, tracking or server. It stores the theme, the names of paired iPhones with a hash of their keys, and its own encrypted key. Places, routes and history are not stored. Map areas go to tiles.openfreemap.org, searches to photon.komoot.io, and the stops of road routes to routing.openstreetmap.de. The first connection to an iPhone downloads Apple's developer files from GitHub and asks Apple to sign them for that iPhone, which sends Apple the iPhone's chip identifiers. The keys that let a PC talk to an iPhone are kept by Apple's driver and, for Wi-Fi, in the `.pymobiledevice3` folder of your Windows account. Bridge never shows, sends or logs them.
