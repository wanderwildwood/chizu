<img src="screenshots/icon-512.png" width="96" alt="">

# Atlas

A map of the world with search and directions by car, on foot or by bike, which works offline in the regions you download. For the [Mudita Kompakt](https://mudita.com/products/kompakt/) and other E Ink devices with Android 11 or later.

| | | | |
|---|---|---|---|
| ![The map](screenshots/1-map.png) | ![The guidance card](screenshots/2-card.png) | ![Two routes](screenshots/3-routes.png) | ![Search](screenshots/4-recent.png) |

## Features

- **Offline maps:** download a region once, then search it and find routes with no connection.
- **Guidance:** a large card with the next turns, speed limit and your speed.
- **Spoken directions:** natural voices that run on the phone, in 23 languages.
- **Search:** everyday words, addresses, a directory of places nearby, and online lookup.
- **Without the download:** routes and map pieces come from online servers.
- **Transit:** bus and train connections, if you agree to ask online.
- **Your places:** favorites, recorded tracks, trails to follow, and KML, KMZ and GPX files.

Everything it does, in detail: [the guide](docs/GUIDE.md).

## Good to know

- Only downloaded regions work with no connection.
- Spoken directions need one voice download first.
- A US address may be only an estimate from the Census Bureau, and Atlas says so.

## Install

Download [chizu.apk](https://github.com/wanderwildwood/chizu/releases/latest/download/chizu.apk) and open it on the phone. For updates, use [InkWell](https://github.com/kongeskog/inkwell) or [Obtainium](https://github.com/ImranR98/Obtainium).

## Privacy

No account, no ads and no analytics. Favorites and tracks stay on the phone. For what is not on the phone, Atlas asks servers run by others for maps, routes and addresses; these are on from the start, and each has a switch in Settings. The full list is in the [privacy policy](PRIVACY.md).

## Building

The Android app is in `android/`. Run `android/fetch-voice-libs.sh` once, then build `assembleFdroidDebug` (with `-PdisableHWAsan`) or `assembleFdroidRelease`, as in [the install guide](docs/INSTALL.md). Without a signing key of your own in `signing/`, the APK comes out unsigned.

## Credits and license

Atlas is [CoMaps](https://codeberg.org/comaps/comaps) with a new look: the work of the CoMaps contributors, and before them Organic Maps and MAPS.ME. It has no connection to them. Maps from [OpenStreetMap](https://www.openstreetmap.org/copyright). Also used: [FOSSGIS](https://www.fossgis.de/) routing (Valhalla), [OpenFreeMap](https://openfreemap.org/), the [National Address Database](https://www.transportation.gov/gis/national-address-database), the [US Census Bureau](https://geocoding.geo.census.gov/), [Photon](https://photon.komoot.io/) by Komoot, [HERE](https://www.here.com/) with your own key, the [name-suggestion-index](https://github.com/osmlab/name-suggestion-index), [Transitous](https://transitous.org/) ([sources](https://transitous.org/sources/)), Piper voices (each with its license) and sherpa-onnx.

[GPL-3.0-only](LICENSE). CoMaps code stays under [Apache 2.0](LICENSE-APACHE); see [NOTICE](NOTICE) and [the full credits](data/copyright.html). Questions and ideas: [Discord](https://discord.gg/UMW8yJg7dQ).
