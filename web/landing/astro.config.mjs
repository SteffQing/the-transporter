import { defineConfig } from "astro/config";

// Static landing page for https://transporter.robin-syndicate.xyz.
// The build also carries /.well-known/assetlinks.json (copied from
// deploy/assetlinks.json by scripts/sync-assetlinks.mjs) so Android passkeys
// for the app are tied to this domain.
export default defineConfig({
  site: "https://transporter.robin-syndicate.xyz",
  output: "static",
});
