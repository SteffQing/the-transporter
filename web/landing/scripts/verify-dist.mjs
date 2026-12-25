// Post-build check: the pages exist and the passkey assetlinks file made it
// into dist/ (which is what gets deployed).
import { existsSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const dist = resolve(here, "../dist");
const required = ["index.html", "privacy/index.html", "delete-account/index.html", "share/index.html", "404.html", "favicon.svg", ".well-known/assetlinks.json"];

let ok = true;
for (const file of required) {
  if (!existsSync(resolve(dist, file))) {
    console.error(`missing dist/${file}`);
    ok = false;
  }
}

if (ok) {
  const links = JSON.parse(readFileSync(resolve(dist, ".well-known/assetlinks.json"), "utf8"));
  if (!Array.isArray(links) || !links[0]?.target?.package_name || !links[0]?.target?.sha256_cert_fingerprints?.length) {
    console.error("dist/.well-known/assetlinks.json is missing the Android package or fingerprint");
    ok = false;
  }
}

if (!ok) process.exit(1);
console.log("dist verified: pages, favicon and .well-known/assetlinks.json present");
