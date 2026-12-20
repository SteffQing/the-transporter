# Landing site

Astro static site for **https://transporter.robin-syndicate.xyz** — the public
page for the app, plus the files Android needs to verify passkeys on that
domain.

```
src/
  pages/index.astro      the landing page (hero, how it works, trust, drivers, FAQ, download)
  pages/privacy.astro    renders backend/internal/consent/privacy-notice.md at build time
  components/            Header, Footer, Logo (the app's mark), Icon set
  layouts/BaseLayout     <head> meta, Inter font, design tokens
  styles/global.css      base styles + buttons/header/footer/prose (token vars only)
scripts/
  sync-assetlinks.mjs    copies deploy/assetlinks.json -> public/.well-known/assetlinks.json
  verify-dist.mjs        fails the build if pages or .well-known/assetlinks.json are missing
```

Design values come from `@transporter/tokens`
(`packages/tokens/tokens.json` → `tokens.css`), built automatically before
`dev` and `build`. Don't hard-code colours, font sizes, spacing or radii here.

## Develop

```bash
npm install
npm run dev       # http://localhost:4321
```

## Build

```bash
npm run build     # tokens -> assetlinks -> astro check -> astro build -> verify dist
```

The output in `dist/` is completely static and includes
`dist/.well-known/assetlinks.json`.

## Deploy

Upload `dist/` to any static host for `transporter.robin-syndicate.xyz`
(Cloudflare Pages / Workers static assets, Caddy, etc.). Keep the hidden
`.well-known` folder: Android fetches
`https://transporter.robin-syndicate.xyz/.well-known/assetlinks.json` when it
creates or uses passkeys for package `ng.transporter.app`.

To change which Android signing certificates are trusted, edit
`deploy/assetlinks.json` (not the generated copy) and rebuild. Add Play App
Signing's SHA-256 certificate fingerprint there when Play signs releases.

Backend passkey settings for this domain:

```
PASSKEY_RP_ID=transporter.robin-syndicate.xyz
PASSKEY_ORIGINS=https://transporter.robin-syndicate.xyz,android:apk-key-hash:KAxt-Q-EtAeGC0qgNIOcj-ayaOLc1Nx96xSJZJJN9o8
```

## Download link

The "Download for Android" buttons point at
`https://github.com/SteffQing/the-transporter/releases/latest` — the rolling
`android-latest` release published by `.github/workflows/android-release.yml`.
