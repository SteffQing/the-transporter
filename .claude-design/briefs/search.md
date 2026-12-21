Build the approved place search in the Android app of The Transporter (Kotlin, Jetpack Compose, Hilt), a planned-trip ride-sharing app in Nigeria. Other agents are working at the same time on first launch, booking and payment, and the Go backend.

SPEC (approved by the owner, read only): .claude-design/lab/flow2.js and flow2.css, phones `find-a` (rider) and `find-b` (driver). The `find`, `res`, `nmap`, `pickP` functions and the ACT map hold the behaviour. Lab map, places and prices are samples; use the app's real map and API.

BEHAVIOUR
- Home: tapping To (when empty) opens the map start: From and To in a floating card, a dot at the user's position, and recent places. NO vehicles on the map. NO date and NO seats anywhere in search.
- Typing: the map stays on top, each match gets a numbered pin, and the list below shows the same numbers with 3D place art picked by the API's `kind` (City, Town, Market, Junction, Bus station). Close pins must not hide each other. Loading, no match ("No place called ...", offer the map), error and offline states.
- Choose on map: move the map under a pin, name it with /v1/places/reverse, "Use this spot".
- Location off: a card with Turn on, and From asks to be filled.
- Same place for both ends is refused in plain words.
- Both ends set: the route is drawn between them, each end has Change, and the one button says "Pick date and seats" (rider) or "Set date and seats" (driver). It returns to Home with the route filled in, and Date and Seats give one small hop (none with reduced motion). The user then picks date and seats there and taps Find my ride or Publish a ride.
- Leaving search without finishing keeps the old route on Home.
- Driver and rider use the same screen. Today the driver may go from search straight to the publish route screen; make them return to Home first and publish from there.
- Seats: riders have no fixed cap any more. The old limit of 8 (MAX_BOOKING_SEATS in DashboardViewModel.kt and SeatsSheet.kt) goes. The limit is the vehicle the driver registered, so let a rider choose up to 60 (the largest vehicle type) with the plus and minus buttons staying usable at large numbers; a driver is still limited to their own vehicle's seats.

Existing code: rider/LocationSearchScreen.kt and LocationSearchViewModel.kt, RideForm.kt, SeatsSheet.kt, DashboardScreen.kt, DashboardViewModel.kt, DriverHome.kt, ui/TransporterMap.kt, ui/GoogleTransporterMap.kt, ui/LivingMap.kt, app/MainActivity.kt. Reuse them and remove code you replace. New art (station, market, junction, search and so on) is WebP in .claude-design/lab/img; follow how ui/Artwork.kt already ships art and keep it small.

RULES
- All colours, sizes and motion come from packages/tokens/tokens.json (run its npm build to regenerate; commit both). No new dependencies. Honour reduced motion, 44dp targets, TalkBack labels. Plain short English, no sample data in the app.
- Write tests in the style of the existing Robolectric Compose tests, for the view model and screens.
- There is no JDK or Android SDK on this machine: GitHub Actions is the only build and test. Read your code carefully before pushing.
- Small commits whose messages explain the reasoning. NEVER add attribution trailers (no Co-Authored-By, no "Generated with"). No PRs and no remote branches: `git fetch && git rebase origin/main && git push origin HEAD:main`. Others push too: rebase and retry, never force-push, and keep edits to shared files (MainActivity.kt, TransporterApi.kt, Models.kt, tokens.json, Artwork.kt) small.
- Stage only your own files. Do not touch DESIGN.md, backend/, the onboarding package or anything in .claude-design. Do not deploy anything.
- Watch CI with `gh` as a background command, never a foreground watch, and fix failures in your part until the android job is green. If another agent's code broke it, say so in your report instead of editing theirs.
- Finish with a short report: commits, CI result, differences from the lab and why, anything untested.