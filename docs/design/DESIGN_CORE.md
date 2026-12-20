# Design core

One place for every visual decision: colour, gradient, type, radius, spacing,
touch size and motion. Change a value once and every screen follows.

## Where things live

| What | Where | Notes |
|---|---|---|
| **The source of truth** | `packages/tokens/tokens.json` | Edit ONLY here |
| Generated Android constants | `android/app/src/main/kotlin/ng/transporter/ui/Tokens.kt` | `TColor`, `TGradient`, `TType`, `TRadius`, `TSpace`, `TTouch`, `FONT_FAMILY`. Never edit by hand |
| Generated web tokens | `packages/tokens/dist/tokens.css`, `dist/tokens.ts` | CSS variables + TS object for web/admin |
| Android theme & components | `android/app/src/main/kotlin/ng/transporter/ui/Theme.kt` | `TransporterTheme`, `TText.*`, `gradientBrush()`, `PrimaryButton`, `SecondaryButton`, `DestructiveButton`, `Badge`, `Card`, `SpreadRow`, `ScreenColumn`, `ErrorText` |

After editing `tokens.json`, run:

```bash
cd packages/tokens && npm run build
```

Commit `tokens.json` and the regenerated files together. Web admin picks up new
CSS variable values on rebuild automatically; Android picks up `Tokens.kt`.

**Rule:** no hex colour, font size, radius or spacing value is hard-coded in
Compose or in web CSS. If a screen needs a value that isn't a token, add it to
`tokens.json` first. (The Android map colours were moved into tokens for this
reason.)

### How to change common things

- **All colours** → `color` (and `tint.of` for badge tints) in `tokens.json`.
- **All screen headers** ("Create Your Account", "Welcome Back", "Check Your
  Email"...) → `type.heading`. In Compose use `TText.heading` (also
  `MaterialTheme.typography.headlineMedium`).
- **Font family** → `font.family`. Android currently falls back to the system
  sans until the Inter font file is added (`AppFont` in `Theme.kt`).
- **Buttons** → `touch.primaryButton` (height) and the radius used by the
  button (`TRadius.pill` for the large design buttons, `TRadius.button` for
  compact ones).
- **Spacing / margins** → `space` (`space.screen` is the 20dp side margin).
- **Brand gradient** → `gradient.brand`; icon/illustration gradient →
  `gradient.glow`.

## Tokens

### Colour (`TColor`)

| Token | Value | Name | Use |
|---|---|---|---|
| `primary` | `#1A5FE0` | Trust Blue | Buttons, links, selected state, route line, splash background |
| `onPrimary` | `#FFFFFF` | White | Text and icons on primary |
| `text` | `#0B1B33` | Navy | Headlines and body text; also the "boarding pass" card background |
| `textMuted` | `#5B6678` | Slate | Captions, helper text, placeholders |
| `background` | `#FFFFFF` | White | App background |
| `surface` | `#F3F6FA` | Cloud | Cards and sheets |
| `field` | `#FAFAFA` | Field Fill | Text input backgrounds |
| `border` | `#DDE3EC` | Line | Dividers and outlines |
| `success` | `#0B7A44` | Verified Green | Verified, approved, paid, confirmed (never for unverified) |
| `danger` | `#C62F2F` | Alert Red | Errors, cancellations, safety warnings |
| `mapPoint` | `#0B6E4F` | Map Pin Green | Pickup points on the map |
| `mapDriver` | `#1E63E9` | Map Car Blue | Live driver dot on the map |

Tints (generated: 10% of the colour over white, used as badge/pill backgrounds):
`primaryTint #E8EFFC`, `successTint #E7F2EC`, `dangerTint #F9EAEA`,
`textMutedTint #EFF0F2`.

### Gradients (`TGradient`)

| Token | Stops | Use |
|---|---|---|
| `brand` | `#1A5FE0 → #1753C7` | Home header background (top-left → bottom-right) |
| `glow` | `#2365E2 → #7BA4F2` | Check circles, filled icon badges, illustrations |

The splash (`01-splash.png`) is flat `primary`, not a gradient.

### Type (`TType`), family Inter

| Token | Size / weight / line | Use |
|---|---|---|
| `display` | 56 / 700 / 1.05 | Landing / marketing hero headline (web) |
| `title` | 36 / 700 / 1.15 | Hero headline (`TText.title`) |
| `heading` | 28 / 700 / 1.2 | **Every screen header** (`TText.heading`) |
| `time` | 28 / 700 / 1.1 | Trip times (departure/arrival) |
| `price` | 24 / 700 / 1.1 | Fares and totals |
| `lead` | 18 / 400 / 1.55 | Hero subtitles and intro paragraphs (web) |
| `bodyStrong` | 16 / 600 / 1.4 | Buttons, links, field labels, emphasised values |
| `body` | 16 / 400 / 1.5 | Paragraphs, descriptions |
| `caption` | 14 / 400 / 1.4 | Helper text, hints, progress ("1/3") |

### Shape, space, touch, motion

- Radius: `card 16`, `button 12` (compact), `pill 999` (large buttons, inputs,
  badges, chips).
- Space: `xs 8`, `sm 12`, `md 16`, `screen 20` (side margin), `lg 24`, `xl 32`.
- Touch: `min 44`, `primaryButton 52` (also the height of input fields).
- Motion: `fastMs 200`, `slowMs 300`.

## Component rules (measured from the onboarding exports)

Implemented in `ui/Theme.kt` (buttons, badge, card), `ui/Forms.kt`
(`AppTextField`, `OtpInput`, `StepProgress`, `BackButton`, `OrDivider`) and
`ui/OnboardingArt.kt` (logo, illustrations, icons).

- **Primary button**: full width, 52dp tall, pill shape, `primary` fill,
  `bodyStrong` in `onPrimary`. Disabled: `surface` fill with `textMuted` label
  (see "Verify your Email" on `06-check-email.png`). Loading: spinner replaces
  the label and the button is disabled.
- **Link / text button**: `bodyStrong` in `primary`, no fill ("Login",
  "Do it later", "Change it").
- **Input field**: 52dp tall, pill shape, `field` fill, no border at rest;
  label above the field in `bodyStrong`; placeholder `textMuted`; focus =
  1.5dp `primary` border; error = `danger` border + `danger` message with an
  icon (never colour alone). Helper text under a field is `caption` in
  `textMuted` unless it is actually tappable.
- **OTP cells**: 6 equal cells, 52–56dp tall, `TRadius.button` radius,
  `field` fill; active cell has a 1.5dp `primary` border; filled = digits in
  `bodyStrong` Navy (pick digits, not masked dots); error = `dangerTint` fill
  with `danger` digits and the message "Incorrect code, please check and try
  again." (`07-otp-states.png`).
- **Progress**: intro carousel uses 3 dots (active = 24×8dp `primary` pill,
  inactive = 8dp `border` dot); signup steps use 3 bars plus "1/3" in
  `caption` `textMuted`.
- **Cards**: `TRadius.card` (16), `surface` fill or white with `border`;
  the dark "boarding pass" card is `text` (Navy) with `onPrimary` text.
- **Badges**: pill, `caption`/`bodyStrong`, tint background + matching colour
  text (`Badge` in `Theme.kt`).
- **Bottom nav (future screens)**: floating white pill with shadow; active
  icon on `primaryTint` circle in `primary`; inactive icons `textMuted`;
  56dp `primary` circular FAB with a white plus.

## In Figma

Keep design and code pointing at the same names, so one change flows to both:

1. Create **Figma variables** (collections: Colour, Space, Radius, Touch) and
   **text styles** named after the tokens above — `color/primary`,
   `color/field`, `gradient/brand`, `type/heading`, `type/body-strong`,
   `space/screen`, `radius/pill`, `touch/primary-button`.
2. Apply the styles/variables to every frame (no detached hex values or ad-hoc
   text sizes), so re-exporting matches the tokens in this repo.
3. When a value changes, change it in `tokens.json` here and in the Figma
   variable — same table, same names.

## Accessibility guards

- Body text (`text` `#0B1B33` on white) ≈ 16.9:1; muted caption (`textMuted`
  `#5B6678` on white) ≈ 5.9:1; white on `primary` ≈ 5.5:1 — all pass AA.
- Touch targets ≥ 44dp (`touch.min`); primary actions 52dp.
- Errors and states always have an icon and words, never colour alone.
- Text is never smaller than 14sp (`caption`), and scales with the system font
  size setting.
