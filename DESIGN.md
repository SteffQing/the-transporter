# Transporter — Design & Flow Specification

> Root design contract for the Transporter platform.
> Applies to: **landing site**, **web app** and **mobile app**.
> Read this before generating any screen, transition, or flow.
> Token values live in `@transporter/tokens` — this file never redeclares colors, spacing, or type.

---

## 0. How to use this file

- **Humans**: treat sections 1–3 as non-negotiable. Sections 4–5 are flow blueprints.
- **AI agents**: sections 3 (Motion) and 8 (Rules for AI Agents) are hard constraints. If a
  requested change conflicts with this file, follow the file and flag the conflict.
- When a flow is not described here, **compose it from the existing patterns** in §3 and §6.
  Do not invent a new transition style.

---

## 1. Design principles

1. **Route-first, not person-first.** Transporter is about a route a driver is already taking.
   Every screen should foreground *the route* (origin → destination, time, seats).
2. **Two roles, one identity.** A user is a rider and a driver in the same account. Role
   switching is a first-class, one-tap action — never a hidden setting, never a second app.
3. **Continuity over novelty.** Elements persist across screens (shared header, persistent
   role pill, route card). Navigation should feel like the camera moving, not pages flipping.
4. **Calm screens, playful details.** Moving between screens stays calm: motion explains *where
   you came from* and *what changed*. Small things may play: an illustration can loop gently and
   a tap can spring. With reduced motion there is always a still version.
5. **Trust is visible.** Verification badges, ratings, and driver documents are surfaced on
   every route card and profile. Trust surfaces do not animate in — they are always present.

---

## 2. Tokens

- All color, spacing, radius, elevation, typography, and **motion** values come from
  `@transporter/tokens`.
- Brand changes happen in the tokens package only. Do not introduce local color overrides.

---

## 3. Motion system

This section exists because onboarding currently **flips** between pages with no continuity.
That is a bug, not a style choice. Follow this section exactly.

### 3.1 Duration scale

| Token | Value | Use |
|---|---|---|
| `motion.duration.instant` | 80ms | Press feedback, checkbox/switch toggle |
| `motion.duration.fast` | 160ms | Hover, focus ring, chip select, tooltip |
| `motion.duration.base` | 240ms | Component enter/exit, dropdown, toast |
| `motion.duration.slow` | 360ms | Route/screen transitions, bottom sheet |
| `motion.duration.deliberate` | 520ms | Onboarding step reveals, celebratory confirmations |

Rule of thumb: **larger distance or larger surface = longer duration**, capped at
`deliberate`. Nothing in the product exceeds 520ms except continuous/scroll-linked motion.

### 3.2 Easing curves

| Token | Value | Use |
|---|---|---|
| `motion.ease.standard` | `cubic-bezier(0.2, 0, 0, 1)` | Default for enter + move |
| `motion.ease.exit` | `cubic-bezier(0.4, 0, 1, 1)` | Elements leaving the screen |
| `motion.ease.emphasized` | `cubic-bezier(0.05, 0.7, 0.1, 1)` | Hero moments, onboarding reveals |
| `motion.ease.spring` | spring(stiffness 320, damping 32) | Drag-to-dismiss, sheet snap, gesture release |

- **Never** use linear easing for UI transitions (only for continuous progress bars and
  scroll-linked transforms).
- **Never** use `ease-in-out` — it feels sluggish on mobile.
- Springs are for gestures, physics-driven surfaces and small taps (switch thumb, swap arrow,
  a seat popping in, the active nav icon). Taps use the playful pair
  (`motion.spring.playfulStiffness` / `playfulDamping`). Do not spring page routes.

### 3.3 Choreography rules

- **Stagger, don't dump.** When a screen reveals multiple elements, stagger children by
  **40ms**, total reveal ≤ 520ms. Order: header → primary content → secondary → CTA.
- **Enter with the standard curve, exit with the exit curve.** Exits are faster than enters
  (exit duration = 0.7 × enter duration).
- **One thing moves at a time** unless it's a coordinated group (e.g., a route card and its
  shadow moving together).
- **Transform + opacity only.** Never animate `width`, `height`, `top`, `left`, or `margin`.
  Use `transform` and `opacity` (and `clip-path` for reveals) so it stays on the compositor.
- **Respect the direction of navigation.** Forward = content enters from the leading edge
  (right in LTR). Back = reverse. See §3.5.

### 3.4 Route / screen transitions

| Navigation type | Motion |
|---|---|
| **Push (forward)** in a stack | New screen enters from right (`translateX(100%) → 0`), `slow`, `standard`. Outgoing screen shifts left by 30% and dims to 0.96 opacity. Both run together. |
| **Pop (back)** | Reverse of push. Duration = 0.7 × push. |
| **Tab switch** (mobile bottom nav) | Crossfade content only, `base`; the tab bar itself does not move. No slide. |
| **Modal present** (web) | Backdrop fades in `fast`; dialog scales from 0.96 → 1 with `base`, `emphasized`. |
| **Bottom sheet** | Slides up from bottom, `slow`, `standard`. Drag-to-dismiss uses `motion.ease.spring`. |
| **Role switch (rider ↔ driver)** | **Crossfade + 8px vertical shift** of the main content area, `base`. The role pill itself morphs width with a spring. This is a mode change, not a navigation — do not push a route. |

Use the **View Transitions API** on web where supported; fall back to the transform/opacity
patterns above. On mobile (React Native / Expo), use the native stack with matching
durations; do not implement route transitions in JS if the native stack can do it.

### 3.5 Micro-interactions

- **Press**: scale to 0.98 + opacity 0.9, `instant`. Release springs back.
- **Focus ring**: fades in `fast`, never animates on page load.
- **Toast**: enters from bottom with `base` + `standard`, auto-dismisses after 4s, exits with
  `exit` curve.
- **Skeleton → content**: crossfade `base`. Skeletons shimmer with a 1.6s linear loop
  (this is the one allowed linear animation).
- **Illustrations** may loop gently: a pin bobbing `motion.distance.float` every
  `motion.duration.float`, the vehicle driving the route on the living map
  (`motion.duration.journey`). One loop per view, never on text or on anything the user must
  read or press. The home scene is still.
- **Success confirmation** (booking confirmed, ride published): checkmark draws over
  `deliberate` with `emphasized`; haptic on mobile.

### 3.6 Gesture rules

- Drag surfaces (bottom sheets, swipe-to-dismiss) **follow the finger 1:1**, then hand off to
  a spring on release.
- Snap points animate with `motion.ease.spring`.
- Never gate a primary action behind a gesture alone — always provide a visible button.

### 3.7 Reduced motion (mandatory)

When `prefers-reduced-motion: reduce` (web) or the OS reduce-motion setting is on (mobile):

- All transforms become opacity-only fades, `fast`.
- Parallax, stagger, springs, scroll-linked motion, and illustration loops are disabled. A looping
  illustration rests in a complete, still pose.
- Onboarding pager snaps instantly.
- Progress indicators still update, without transitions.
- **This is not optional.** Every animated component must have a reduced-motion path.

### 3.8 Scroll-linked motion (scrubbed)

Two motion modes exist: **discrete** (§3.5) and **scrubbed** (this section).
Never mix them on the same element.

- Scrubbed motion is **only** for landing/marketing narrative. Max one per page.
- Pattern: pinned stage + runway.
  stage: `position: sticky; top: var(--header-height)`
  runway: `::after { height: 100svh }` (150–200svh for longer stories)
- Compute a single progress scalar p ∈ [0,1] from the stage's bounding rect.
  Every child property is a pure function of p. No timers.
- Reversible by construction: scrolling up plays it backward.
- Transform + opacity only. `will-change: transform` only while in view.
- Pause rAF when `document.hidden` or the section is offscreen.
- The copy must state the gesture, and offer a non-scroll path.
  e.g. "Scroll to bring the pieces together, or select a document to explore the gaps."
- The story must be operable without scrolling: real buttons, `aria-pressed`,
  and an `aria-live="polite"` region for the changing narrative text.

### 3.9 Pointer-driven motion

- Pointer effects are enhancement only; never required to complete a task.
- Tracked glow: update CSS custom properties on pointermove, throttled to rAF.
- Custom cursor only on `(hover: hover) and (pointer: fine)`; hidden under
  reduced motion; never replaces the caret in text inputs.
- Hover lift ≤ 5px, scale ≤ 1.03; press scale 0.98.
- Focus-visible is a non-animated outline (`transition: none`); hover styles
  must never suppress it.

---

## 4. Information architecture

### 4.1 Landing (marketing web)

- **Purpose**: explain the route-sharing model and convert to app download / sign-up.
- **Flow**: Hero (route visual + value prop) → How it works (3 steps: *Find a route →
  Book a seat → Ride together*) → Trust (verification, ratings) → Rider/Driver dual CTA →
  FAQ → Footer.
- **Motion**: scroll-linked section reveals (translateY 24px + opacity, `base`), no parallax
  on text. Hero illustration may parallax at 0.15×.
- **Role clarity**: the hero must show that *the same person can ride and drive* — use a
  single visual that toggles between the two roles, not two separate columns.

### 4.2 Web app

- **Shell**: persistent left sidebar (routes, bookings, messages, profile) + top bar with
  **role pill** (Rider / Driver) and account menu.
- **Role pill** is the primary mode switch — always visible, one tap, uses the crossfade
  transition in §3.5.
- **Primary routes**: `/search` (find a route), `/routes/:id` (route detail + booking),
  `/trips` (my bookings / my published routes — segmented by role), `/messages`,
  `/profile`.
- **Route detail** is a modal-style page on desktop (scale-in), a pushed screen on mobile.

### 4.3 Mobile app

- **Bottom tab bar**: Home · Search · Trips · Messages · Profile. The **role pill** lives in
  the Home header, not the tab bar — tabs are shared between roles.
- **Home** adapts to the active role:
  - *Rider mode*: search bar (origin → destination), upcoming bookings, suggested routes.
  - *Driver mode*: "Publish a route" CTA, active published routes, incoming requests.
- **Role switch**: tap the pill → content crossfades to the other role's Home. Never navigate
  to a new screen.
- **Publish a route** is the driver's primary flow: pick route → set time → set seats →
  price suggestion → review → publish. Each step is a pushed screen with the §3.5 push
  transition, not a flip.

---

## 5. Flow specs

### 5.1 Onboarding (mobile + web) — **fix this first**

```
Step 1  Welcome        → "Share the route you're already taking"
Step 2  How it works   → origin → destination → seat, animated route line
Step 3  Trust          → verification + ratings explainer
Step 4  Role choice    → "I want to ride" / "I want to drive" / "Both"  (multi-select allowed)
Step 5  Sign up        → phone/email, then auth
```

- Steps 1–3 use the pager motion in §3.4.
- Step 4 is a **selection screen**, not a pager step — it stays on the pager but replaces the
  illustration with two selectable role cards (both can be selected).
- Role choice is **not binding** — it only sets the default role on Home. The user can switch
  any time via the role pill.
- After auth, land on **Home in the chosen role** with a one-time coach mark pointing at the
  role pill ("You can switch roles anytime").

### 5.2 Auth

- Single screen, phone/email + OTP or magic link. No multi-page auth funnel.
- Success → crossfade to Home (`base`), not a push.

### 5.3 Search → book

- Search screen → route results (list, stagger-reveal 40ms) → route detail (push) → seat
  selection (inline, no navigation) → confirm (bottom sheet) → success (checkmark, haptic).
- The route card is a **shared element** between results and detail (shared-element
  transition on mobile; View Transitions on web). This is the key continuity moment.

### 5.4 Driver: publish a route

- Multi-step but **not a pager** — each step is a pushed screen so back works naturally.
- Progress shown as a slim bar under the header, animated with `base`.
- Review step shows the route card exactly as riders will see it.

### 5.5 Role switching

- Pill tap → crossfade content, morph pill, `base`. No route change, no history entry.
- If the user has no driver profile yet, switching to Driver opens a **bottom sheet**
  ("Set up your driver profile") rather than navigating away.

---

## 6. Component conventions

- **Route card**: the atomic unit. Always shows origin → destination, time, seats left,
  driver rating, verification badge. Reused on landing, search, trips, and publish-review.
- **Role pill**: segmented control, two segments (Rider / Driver), active segment has a
  spring-eased thumb. Never a dropdown.
- **Buttons**: one primary per screen. Press state per §3.6. Loading state replaces label with
  a spinner in place — never changes button width.
- **Empty states**: illustration + one-line explanation + one primary action. No dead ends.
- **Skeletons**: match final layout exactly to avoid layout shift.

---

## 7. Accessibility

- All motion respects §3.8 reduced motion.
- Focus order follows visual order; focus ring always visible on keyboard nav.
- Contrast: use token `color.text.*` pairs only; never place text on a non-token background.
- Touch targets ≥ 44×44pt (mobile) / 44×44px (web).
- Every icon-only button has an `aria-label` / `accessibilityLabel`.
- Onboarding pager is keyboard-navigable (arrow keys advance steps) and announces
  "Step X of Y".

---

## 8. Rules for AI agents

**Do**
- Read §3 before writing any transition. Use the token names, not raw values.
- Default to the push/pop pattern for navigation and the scroll-snap pager for onboarding.
- Stagger reveals at 40ms; cap total reveal at 520ms.
- Implement the reduced-motion path for every animation you add.
- Reuse `RouteCard`, `RolePill`, and existing layout primitives before creating new ones.
- Keep role switching as a content crossfade — never a route push.
- When a section is scroll-linked, derive every value from one progress scalar and make it reversible.
- Add `aria-live="polite"` to any text that changes from scroll or selection.
- Keep the reveal distance between 24px and 48px.
- Use one easing family; reuse outExpo for anything positional.

**Never**
- Never use flip, rotateY, card-deck, or full-page crossfade for onboarding or route changes.
- Never animate `width`/`height`/`top`/`left`/`margin`.
- Never use linear or `ease-in-out` easing for UI transitions.
- Never exceed 520ms for a discrete transition.
- Never hardcode a color, spacing, or duration that exists in `@transporter/tokens`.
- Never ship an animation without a `prefers-reduced-motion` branch.
- Never gate a primary action behind a gesture with no button equivalent.
- Never introduce a second app or a separate "driver mode" entry point — one app, one role pill.
- Never put a scrubbed scroll story inside the app (onboarding, booking, publish). Landing only.
- Never ship more than one pinned scroll story on a page.
- Never make an essential action hover-only.
- Never use bounce or spring on a page-level reveal; reserve springs for gestures and small taps.
- Never loop an illustration without a still version for reduced motion.

---

## 9. Change log

- **v2** — playful details (§1.4, §3.2, §3.5, §3.7): illustrations may loop gently and taps may
  spring; screen changes stay calm and reduced motion always gives a still version.
- **v1** — initial spec. Establishes motion system (§3), fixes onboarding flip, defines
  landing / web / mobile flow contracts and the dual-role model.
