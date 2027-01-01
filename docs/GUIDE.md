# 地図 chizu — Atlas

地図 *chizu* — a map: the ground drawn on paper, to be read rather than watched.

| | |
|---|---|
| ![The map, with Home, search and favorites in the bar](../screenshots/1-map.png) | ![The guidance card: the next turn, the two after it, speed limit and speed](../screenshots/2-card.png) |
| ![Planning a drive: the fastest route and one that keeps off the highways](../screenshots/3-routes.png) | ![The search screen, headed by the places last driven to](../screenshots/4-recent.png) |
| ![The Directory: kinds of place, one tap from the start](../screenshots/5-directory.png) | ![Places to eat nearby, nearest first](../screenshots/6-directory-results.png) |

A map of the world for an E Ink phone. Search it, find a route and follow it by car, on foot
or by bike. Download a region once and all of that works with no connection. Black on white,
and nothing on the screen that moves unless you moved it.

Built for the [Mudita Kompakt](https://mudita.com/products/kompakt/), whose 4.3" panel has
sixteen grays and a slow redraw. It needs Android 11 or later.

## Where it comes from

Atlas is [CoMaps](https://codeberg.org/comaps/comaps) in house dress. The map engine, the
search, the routing and the Android app around them are the work of the CoMaps
contributors, and before them of Organic Maps and MAPS.ME. The maps are made from
[OpenStreetMap](https://www.openstreetmap.org/copyright). Atlas is a separate project and
has no connection to any of them.

What Atlas changes:

- **The look.** One ink on white, in the app's own screens: white bars with a rule under
  them, the phone's own font from 16 sp, dialogs with a rim instead of a shadow, no ripples and no dimming.
- **The motion.** A map on E Ink should land, not glide. Zooming and jumping to a place
  happen in one step, there is no coasting after a drag, and the map opens flat, without 3D
  buildings or a tilted view.
- **The drive.** While a route is followed, a card covers the map: the next turn in large
  type with its distance and road, the two turns after it, the speed limit and your speed
  in steps of five. The map is one tap away and, while it shows, moves once every five
  seconds. A search button on the card finds fuel, food or anything else on the way: pick
  a place, Add stop, and Resume carries on with the stop in the route. A round button in
  the foot stops the drive on its second tap.
- **A voice.** The directions can be spoken by a natural voice that runs on the phone.
  Switching voice instructions on offers one for the phone's language; 59 voices in 23
  languages can each be heard for a few seconds before the one download, and then speak with
  no network (more below).
- **Follow a trail.** An imported track's page starts a walk along it. A line on the map says
  how far it is to the trail's end and when you are off the trail; a press on it turns the walk
  around or stops it. Close Atlas and open it again and the walk carries on.
- **Getting going.** A Home button on the map plans the way home in one tap; the places
  you last drove to head the search screen. While planning, the fastest route and one
  that keeps off the highways are side by side.
- **A directory.** Search's Directory tab (Categories in CoMaps) lists the places near you
  by kind: where to eat, groceries, gas, a pharmacy. A place opens on its own page, with its
  phone number, address, the week's hours and website from the downloaded map, and Show on
  map and Directions at the foot. Tapping the number opens the dialer; nothing is called.
  Settings › Interface › Start on: Directory opens Atlas there instead of on the map. What a
  place shows is what OpenStreetMap holds for it.
- **Hold the map.** Hold a finger on a shop, a building or a saved place and its page opens;
  hold a bare point and a black ring marks exactly that spot. Either way: Route to plans the way, Save
  keeps it among your favorites, and while a route is up, Add stop puts it on the way.
  (CoMaps hides its buttons on a held tap; Atlas has no such mode, and no switch for it.)
- **A route without the map.** For a place whose region is not on the phone, Atlas
  gets the route from a route server and guides by the card all the same. The server is the
  routing server of [FOSSGIS](https://www.fossgis.de/) (Valhalla, from OpenStreetMap data)
  unless Settings names one of your own. A switch in Settings turns this off.
- **A map without the download.** Where no region is on the phone, Atlas draws the
  map from a map server as you look at it, in the same black and white, with your
  position and the route on it. To save data, one switch keeps it to Wi-Fi and another
  turns it off. The server is [OpenFreeMap](https://openfreemap.org/) unless Settings names one
  of your own; the lettering for the names comes from OpenFreeMap either way. A downloaded region is always drawn from the phone.
- **Addresses as you type them.** In the United States, a house number and the first letters of
  the street bring up the houses nearby, with their ZIP codes. They come from the
  [National Address Database](https://www.transportation.gov/gis/national-address-database)
  of the US Department of Transportation, which does not have every county yet, and, once a town
  is typed, from the geocoder of the [US Census Bureau](https://geocoding.geo.census.gov/). The
  Census only estimates where on its street a house stands, and Atlas says so when it has only
  the estimate. The database is asked for a square around roughly where you are.
- **What the map does not know.** For an address anywhere, or a place by its name, a press on
  "Look up … online" in Search asks [Photon](https://photon.komoot.io/) (Komoot, from
  OpenStreetMap data), or a Photon server of your own named in Settings, with roughly where you
  are so that what is near comes first. Settings has a switch for the online search and one for
  each part of it. With an API key from your own [HERE](https://www.here.com/) account, HERE is
  asked first. HERE then sees your lookups, and may charge you past its free amount.
- **Search in everyday words.** Names run together (`cookout`), nicknames of chains, "gas
  near me", and a chain with a street or town after it are understood on the phone. The
  names come from the [name-suggestion-index](https://github.com/osmlab/name-suggestion-index).
- **Google Maps links.** Share a Google Maps link to Atlas and it shows the place, or
  searches for it when the link holds only a name. A long link is read on the phone. For a
  short one (`maps.app.goo.gl`) Atlas asks first, then asks Google's link server where it
  leads; no Google page is opened. An address shared as text is searched for.
  Links you press in other apps can open in Atlas too: Settings, Navigation, Open Google
  Maps links.
- **Bus and train connections.** The subway button of the route planner can list
  connections by bus, tram and train instead: when to leave, when you arrive, how many
  changes, and each part of the way in a line of words, for now or for a time you choose.
  Press the time to leave at another one, or to be there by one. A bus or train known to run
  late says so, with its planned time beside the expected one, and a walk in the connection
  opens its walking directions on the map; back goes to the list again.
  It asks before the first time. The timetables come from
  [Transitous](https://transitous.org/) ([whose they are](https://transitous.org/sources/))
  unless Settings names a MOTIS server of your own. Said no, or switched off, the button
  works out subway routes on the phone as CoMaps does.
- **Names from your contacts.** Search asks for your contacts once, after the first two letters
  of a search are typed; if you allow it, people who have a postal address are offered as
  their name is typed. Search works the same if you say no.
- **Dark mode.** A switch in Settings; Atlas also follows the phone's own dark setting.
- **Waiting for a position.** When the phone is slow to find where it is, a line on the
  map says so, with how many satellites it sees; a press explains what helps.
- **What is left out.** No map editing and no OpenStreetMap sign-in, so no account of any
  kind. No donation prompts. One build, with no store variants.
- **About and Licenses.** The same two pages as in the other wander wildwood apps. The
  Licenses list is made by the build; the rows for the map engine's own libraries, data,
  fonts and icons are taken from CoMaps' notice page (`data/copyright.html`) by
  `android/config/gen-credits.py`.

Everything else is CoMaps as it is: the offline search, car, walking and cycling routes,
favorites and recorded tracks, and import and export of KML, KMZ and GPX files.

Directions can be spoken. The Kompakt has no speech engine, so Atlas brings voices of its
own: Piper voices, run on the phone by sherpa-onnx. None is inside the app. Switching voice
instructions on (Settings, Navigation) offers the voice for the phone's language (Kristin for
US English) and a list of 59 voices in 23 languages; each can be listened to for a few
seconds first, and is downloaded once, 26 to 131 MB, after which it speaks with no network.
Only voices whose recordings anyone may pass on are listed (public domain, CC0, CC BY,
CC BY-SA, Apache-2.0), each with its license; `android/voice-catalog/make-catalog.py` makes
the list. To build, run `android/fetch-voice-libs.sh` once: it fetches the
speech library, which is not kept in the repository.

## What it sends, and what it does not

Favorites and tracks stay on the phone, and in a downloaded region so do the map, the search in
it and the routes. For the rest Atlas asks servers run by others, without a question first; each
of these has a switch in Settings. For a route whose map is not on the phone, the start and the
destination go to the FOSSGIS routing server, or to a route server of your own. Where no map is
on the phone, the pieces of map under the screen come from the OpenFreeMap map server, or from a
map server of your own, so that server sees which area you look at (the lettering for the names
still comes from OpenFreeMap). An address in the United States is sent while you type it to the
National Address Database, with roughly where you are, and to the US Census Bureau. Anything
else typed is sent only when you press "Look up … online" in Search. Maps you download come
from the CoMaps map servers.
A short Google Maps link you share to Atlas, or open in it, is sent to Google's link server, after a
question of its own. The start, the destination and the time of a trip go to the Transitous timetable server only
when you press the subway button of the route planner, after the same one-time question.
Nothing goes to the developer. The whole of
it is in [PRIVACY.md](../PRIVACY.md).

## Building

Atlas builds the way CoMaps does: see [docs/INSTALL.md](INSTALL.md), which is CoMaps'
own guide. Of the build variants it lists, Atlas has only Fdroid, and no build needs a key
from anyone else. The Android app is in `android/`; the build is `assembleFdroidDebug` or
`assembleFdroidRelease`. A debug build needs `-PdisableHWAsan`.

A release build is signed with a key in a `signing/` folder that is not in this
repository. Without it, the release comes out unsigned.

## Getting it, and keeping it

Download <https://github.com/wanderwildwood/chizu/releases/latest/download/chizu.apk>
and sideload it. That address always points at the newest release, and every release
publishes a `.sha256` beside the APK if you would rather check than trust.

For updates without doing this by hand, add this repository to
[Obtainium](https://github.com/ImranR98/Obtainium):

    https://github.com/wanderwildwood/chizu

## License

Atlas is licensed under the GNU General Public License, version 3 only: see
[LICENSE](../LICENSE). It is built from CoMaps, whose code stays under the Apache License
2.0: see [LICENSE-APACHE](../LICENSE-APACHE), [NOTICE](../NOTICE) and
[data/copyright.html](../data/copyright.html).

Contact: email@wanderthe.dev
