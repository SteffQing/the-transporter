Rebuild splash, onboarding and sign-in in the Android app of The Transporter (Kotlin, Jetpack Compose, Hilt), a planned-trip ride-sharing app in Nigeria. Other agents are working at the same time on place search, booking and payment, and the Go backend.

SPEC (approved by the owner, read only): .claude-design/lab/flow2.js, flow2.css and flow.css, phone `go-b` "Straight to Home" ONLY. Ignore go-a and go-c. The `step` function has the copy; `go`, `home`, `papers` and the ACT map have the behaviour. Art is in .claude-design/lab/img: trip.webp (one still panorama three screens wide), trip_car.webp, passkey.webp, mail.webp, idcard.webp and so on.

BEHAVIOUR
- Splash: the system splash on brand blue with the vector logo mark, then the logo opens like a round window onto the road. Never hold the user longer than session loading needs. If the androidx core-splashscreen library is not already there, use the platform splash attributes on API 31+ and a themed window background below.
- Three pages on one long road: swiping or Continue slides the panorama and the car drives along. Skip, dots, back, "I already have an account". Page 3 picks ride or drive.
- One form: full name, email, Nigerian phone, inline errors. Then the 6-digit email code with resend timer, wrong-code state and Change email. Then the passkey offer with the new art and "Create a passkey". Drivers continue to the ID check (opens the browser) and Your car.
- Welcome back: passkey first ("Sign in with a passkey"), or a code by email.
- NO done screens. Delete "Done, Rider!" and "Done, Driver!". After the last step the car drives off, and Home rises up with "Welcome, <first name>" and "Where to first?" the first time. Returning users go to Home with the normal greeting.
- New drivers see "Before your first trip" on the driver Home until everything is done: Email, Your ID, Your car, Driver's licence, Vehicle papers, with real status from GET /v1/verification and GET /v1/driver/me (done, being checked, needs fixing with the reviewer's note, or Add). ID and car open the existing screens. For licence and vehicle papers call a navigation route per item (define DRIVER_LICENCE and DRIVER_VEHICLE_PAPERS in Routes.kt with a simple placeholder screen); another agent will build those screens next, so say in your report how to plug in.
- Your car: add a vehicle type choice using the server contract: `vehicle_type` on POST /v1/driver/apply is "car" (max 4 passenger seats), "suv" (max 7, label "SUV or minivan"), "minibus" (max 18), "bus" (max 60). The seat stepper stops at the type's limit. GET /v1/driver/me returns `vehicle_type`; treat it as optional because the live server may be older.
- Keep the privacy consent, session and error rules in docs/design/ONBOARDING_FLOW.md working as they do now. Do not promise live trip sharing. No people in yellow outfits in any onboarding art: do not use group.webp or wait.webp.

Update docs/design/ONBOARDING_FLOW.md to the new flow and copy. Remove art and code you replace (ui/OnboardingArt.kt, DoneScreens.kt and so on) when nothing else uses it.

RULES
- All colours, sizes and motion come from packages/tokens/tokens.json (run its npm build to regenerate; commit both). No new dependencies. Honour reduced motion, 44dp targets, TalkBack labels, small phones and large text. Follow how ui/Artwork.kt already ships art and keep it small. No sample data in the app.
- Write tests in the style of the existing Robolectric Compose tests, for the view models and screens, and update the ones you break.
- There is no JDK or Android SDK on this machine: GitHub Actions is the only build and test. Read your code carefully before pushing.
- Small commits whose messages explain the reasoning. NEVER add attribution trailers (no Co-Authored-By, no "Generated with"). No PRs and no remote branches: `git fetch && git rebase origin/main && git push origin HEAD:main`. Others push too: rebase and retry, never force-push, and keep edits to shared files (MainActivity.kt, TransporterApi.kt, Models.kt, tokens.json, Artwork.kt, DriverHome.kt) small.
- Stage only your own files. Do not touch DESIGN.md, backend/, location search, search results or anything in .claude-design. Do not deploy anything.
- Watch CI with `gh` as a background command, never a foreground watch, and fix failures in your part until the android job is green. If another agent's code broke it, say so in your report instead of editing theirs.
- Finish with a short report: commits, CI result, differences from the lab and why, how to plug in the two document screens, anything untested.