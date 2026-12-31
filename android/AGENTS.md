# Niyami Android — agent notes

Kotlin and Jetpack Compose. Flights and RTL share `:design`. See
`README.md` for building and layout. `docs/` is the spec for the engine's pages and fields.

## Rules

- **Never run the flow past the passenger form against the live site** without the user's
  say-so. "Continue to review" sends real passenger details, and "Continue to payment" holds
  real seats. Searching and the fare check are read-only.
- Don't set a custom User-Agent on the WebView or add Turnstile stealth flags; a mismatched
  UA trips error 600010. Turnstile and payment keep a human in the loop.
- Never log or persist card details.
- `BookTripPlan` can be sent once per booking. Don't add retries to booking or payment
  requests; OkHttp's own are turned off for this reason.

- RTL's "Continue to payment" places a **real order** with RTL and holds real seats. Test it only
  through `SafeRunner`, which answers orders itself and keeps the real bank out of reach.

- **"Order" on the Taxi page sends a real driver.** Test it only through `SafeRunner`, where `SafeTaxi` answers for Malé Taxi.

## Conventions

- Keep changes to the flights files small, so that newer versions can be merged in.
- An RTL payment runs in `Checkout`'s own scope: it must not be cancelled by navigation.
- `Engine` drives a WebView, so it is main-thread only. Its JavaScript is in `src/main/assets`.
- RTL's look comes from `:design`, which mirrors the colours in the app's `MainActivity.kt`.
- RTL's screens only know `:rtl:domain`; `LayersTest` keeps `:rtl:data` out of them.
