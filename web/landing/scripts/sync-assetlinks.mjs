// Copies deploy/assetlinks.json (the single source for Android passkey
// verification) into public/.well-known/ so the built site serves it at
// https://transporter.robin-syndicate.xyz/.well-known/assetlinks.json.
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const source = resolve(here, "../../../deploy/assetlinks.json");
const target = resolve(here, "../public/.well-known/assetlinks.json");

const raw = readFileSync(source, "utf8");
JSON.parse(raw); // fail the build if deploy/assetlinks.json is not valid JSON
mkdirSync(dirname(target), { recursive: true });
writeFileSync(target, raw);
console.log("assetlinks synced: public/.well-known/assetlinks.json");
