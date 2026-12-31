# Niyami for Android

Getting around the Maldives, as a native Android app: Maldivian flights (maldivian.aero)
and RTL's buses and ferries (rtl.mv), from the Transport app.

The app opens on **Flights**. The bar at its top leads to **RTL** and **Taxi**, and the one at the bottom
(`Home.kt`) to **Activity**, with every trip bought on this phone, **Inbox**, with news about the app, and
**Account**, with saved passengers and clearing the airline's cookies. It is laid out like the iOS app.
What the inbox shows is `CHANGES` in `Inbox.kt`: add an entry on top when something noticeable ships.

RTL has buses and ferries on one page, which covers a live map until it is pulled down. Trips go between
islands (`TravelPlaces.kt`), starting from the one the visitor is on. A search shows the routes on the map,
with a card for each. Buses are drawn in 3D by `BusPicture.kt`, once for each way they face. **Taxi**
orders Malé Taxis on the same map (`TaxiHome.kt` and `:taxi`). A ring spreads from the visitor's place on every map.

Tickets that can still be used are a stack on every home page (`ActiveTickets.kt` in `:design`), of all
services together and with the soonest on top. The home style, with its sheets, dialogs, calendar and
pickers, is in `HomeKit.kt` and `Pickers.kt`.

Flights started as the port in commit `3e37769`.
It follows the iOS design up to commit `7b98fb2`, and shares it with RTL through `:design`.

## Flights

The airline has no public API: a booking crosses three sites and is gated by Cloudflare
Turnstile and an engine browser check. Niyami drives a **hidden WebView** through the real
flow and draws **Jetpack Compose** screens on top. The WebView is only shown when Turnstile
wants a tap. Paying never shows it.

That page takes more memory than the rest of the app, so `SaveBrowser` in `MainActivity.kt` unloads it
45 seconds after another page is opened, and in the background, but never during a search, booking or payment.

What keeps a search quick, mostly on slow phones:

- The airports of the last time are kept in `airports.json`, so the app can be used at once.
- The home page and its check are made ready while the person is still choosing, and renewed before the
  check's pass runs out. The page must count as visible for that: Android slows hidden ones too much.
- `PageWeight.kt` leaves out what is never seen: the home page's pictures, fonts and trackers, and the
  program of the results page. The check, the airline's own scripts and all payment pages are untouched.
- `Engine.greet` visits the booking site ahead, so that its own browser check is done before the first search.
- `Engine.readyNext` opens a second home page while results show, so that its check is done for the next search.
  The page of the results stays, as the booking goes on from it.
- `onlySearch.js` removes the unused "manage booking" and "check in" forms, each of which runs its own check.

`adb logcat -s NiyamiSearch` shows how long each part took, without what was searched.

## Build and run

Open the folder in Android Studio, or:

```sh
./gradlew assembleDebug                # build the app
./gradlew installDebug                 # put it on a connected phone or emulator
./gradlew testDebugUnitTest :rtl:domain:test   # both services; payments against stand-ins
./gradlew connectedDebugAndroidTest    # in the real app; RTL's data is live, but orders are faked
```

From a terminal, `JAVA_HOME` must point at a JDK 17 or newer; Android Studio's own is in its
`jbr` folder. Runs on Android 8.0 (API 26) and up.

## Layout

| Module | Contents |
|---|---|
| `:app` | Flights, and the start page |
| `:design` | Niyami's colours, type, form rows, chrome, the trip search, ticket cards, home style, and the morph between pages (`Morph.kt`), used by every screen module. Keep it in step with the colours in `MainActivity.kt` |
| `:pay` | Card payment through Bank of Maldives: the client, card form and one-time code. Both flights and RTL use it |
| `:rtl` | The bus, ferry and taxi pages, map and swipe-up sheet (`Sheet.kt`). `RtlServices` joins its layers |
| `:taxi` | Malé Taxi: its client, trip rules, screens and encrypted session. `:rtl` draws it on the map |
| `:rtl:data` | RTL client, ferry booking, cache, PDFs, location |
| `:rtl:domain` | RTL's types, timetables and booking rules, in plain Kotlin |

```
app/src/main/assets/       Scripts run in the airline's pages
app/src/main/java/me/yazak/niyami/
  MainActivity.kt          App root, shared UI, and the change between flights and the other pages
  Flights.kt               Search and fare tickets
  FlightTickets.kt         Booked flights, encrypted on the phone
  Booking.kt               Flow state and passenger submissions
  Engine.kt                WebView and airline HTTP client
  Passenger*.kt            Details, encrypted saved profiles and review
  Bank.kt                  Flights' use of `:pay`
  CardPayment.kt           Card entry for flights
app/src/sharedTest/        Simulated bank replies used by both test suites
docs/                      The reverse-engineered booking and payment flow (the spec)
```

## Flow

`search → fare check (ALPI) → passenger details → review → hold seats (PURC) → bank → CONF`

Seats are held only after "Continue to payment" is confirmed on the review screen, and
nothing is charged until a card is entered and the button with the amount ("Pay MVR …") is tapped.

## Taxis

- **Planning** needs no account: places come from the bus stops, the phone's own search and the map. "See fares" asks for a
  mobile number and a code by SMS, as Malé Taxi only gives fares and taxis to customers.
- **Ordering** first asks again whether the type of taxi can still be had for the same fare. Only an order tells whether a driver
  is free, so while all are busy it is sent again every 10 seconds, up to 6 times, with the same key. That can't order a second one.
- **An open trip** is followed over a socket and asked about every 5 seconds, while the RTL or taxi page is open. There are no notifications.
- **Paying** is from the wallet, by card, or by QR. For a card, `PaymentPage.kt` reads the refund terms and the payment from Malé
  Taxi's page, which is never shown. Once the visitor agrees to the terms, `TaxiCheckout.kt` makes the payment at the bank and uses
  the card form of `:pay`. Only the bank's own page can open, when the bank won't take a card from the app or the visitor asks for it.
- **Where the visitor is** goes to Malé Taxi every 2 seconds from ordering until the ride starts, as its own app does.
- `adb logcat -s NiyamiTaxi` shows the statuses of trips in debug builds, without personal details.
- Its server has no public documentation. The requests are in `TaxiClient.kt`, as Malé Taxi's own app sends them.

## What has been checked

| Step | State |
|---|---|
| Airports, search, results, fare check | Run against the live site |
| Flight hand-off, card payment and 3-D Secure | Run against stand-ins only. `adb logcat -s NiyamiPay` shows the steps a real one reached, without personal details |
| Passenger pages, seat hold, real payment | **Never run for real**: they hold seats and charge a card |
| RTL routes, live buses, timetables, sailings and free seats | Run against RTL's live data |
| RTL orders and seat holds | Run with faked replies only |
| RTL card payment | A real ticket was bought once, with the bank's code asked for natively. After a failure, `adb logcat -s NiyamiPay` shows the steps it reached, without card details |
| RTL tickets | The wallet fetched and showed that real bus ticket. Ferry tickets have never been seen; if one is laid out differently, RTL's own document is shown instead |
| Taxi sign-in, fares, orders and refund terms | Run against the live server. No driver has taken a trip yet |
| Taxi rides, chat and card payment | Run with faked replies only. The terms have only been read for the wallet, not for a trip |

Known gap: iOS can add a ticket that was bought elsewhere, and this app can't yet. The same as on iOS: return trips can be searched but not booked; infants are sent
as ordinary travellers, not with the `INFANT_` fields in `docs/02-booking.md`.

Before publishing: get RTL's agreement to use its data and sell its tickets, and MTCC's to order Malé Taxis, check CARTO's terms
for the map, and write a privacy policy, as location and passenger details are used.

The typeface is Plus Jakarta Sans, used under the SIL Open Font License 1.1.
