// Turns tokens.json into one file per platform. Run: npm run build
//   dist/tokens.css   CSS custom properties (web apps, landing)
//   dist/tokens.ts    typed object (web apps that need values in JS)
//   android/.../Tokens.kt  Kotlin constants (the Android app)
// Generated files are committed so the apps build without running this.
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const t = JSON.parse(readFileSync(resolve(here, "tokens.json"), "utf8"));
const banner = "Generated from packages/tokens/tokens.json. Do not edit by hand: change tokens.json and run `npm run build` there.";

const kebab = (s) => s.replace(/[A-Z]/g, (m) => "-" + m.toLowerCase());
const colors = Object.fromEntries(Object.entries(t.color).map(([k, v]) => [k, v.value]));
const tintHex = (hex, a) => {
  // Solid colour equal to `hex` at opacity `a` over white (works everywhere, no alpha blending surprises).
  const n = parseInt(hex.slice(1), 16);
  const mix = (c) => Math.round(c * a + 255 * (1 - a));
  return "#" + [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((c) => mix(c).toString(16).padStart(2, "0")).join("").toUpperCase();
};
const tints = Object.fromEntries(t.tint.of.map((k) => [k + "Tint", tintHex(colors[k], t.tint.opacity)]));
const allColors = { ...colors, ...tints };
const gradients = Object.fromEntries(
  Object.entries(t.gradient || {}).filter(([, v]) => Array.isArray(v.stops)).map(([k, v]) => [k, v.stops]),
);

// ---------- CSS ----------
const css = [`/* ${banner} */`, ":root {"];
for (const [k, v] of Object.entries(allColors)) css.push(`  --color-${kebab(k)}: ${v};`);
for (const [k, stops] of Object.entries(gradients)) css.push(`  --gradient-${kebab(k)}: linear-gradient(135deg, ${stops.join(", ")});`);
css.push(`  --font-family: "${t.font.family}", ${t.font.fallback};`);
for (const [k, v] of Object.entries(t.type)) {
  css.push(`  --type-${kebab(k)}-size: ${v.size}px;`, `  --type-${kebab(k)}-weight: ${v.weight};`, `  --type-${kebab(k)}-line: ${v.lineHeight};`);
}
for (const [k, v] of Object.entries(t.radius)) css.push(`  --radius-${k}: ${v}px;`);
for (const [k, v] of Object.entries(t.space)) css.push(`  --space-${k}: ${v}px;`);
for (const [k, v] of Object.entries(t.touch)) css.push(`  --touch-${kebab(k)}: ${v}px;`);
for (const [k, v] of Object.entries(t.motion)) css.push(`  --motion-${kebab(k.replace("Ms", ""))}: ${v}ms;`);
css.push("}", "");
mkdirSync(resolve(here, "dist"), { recursive: true });
writeFileSync(resolve(here, "dist/tokens.css"), css.join("\n"));

// ---------- TypeScript ----------
const ts = `// ${banner}
export const tokens = ${JSON.stringify(
  { color: allColors, gradient: gradients, font: t.font, type: t.type, radius: t.radius, space: t.space, touch: t.touch, motion: t.motion },
  null,
  2,
)} as const;

export type ColorToken = keyof typeof tokens.color;
`;
writeFileSync(resolve(here, "dist/tokens.ts"), ts);

// ---------- Kotlin ----------
const kt = (hex) => "Color(0xFF" + hex.slice(1).toUpperCase() + ")";
const lines = [
  `// ${banner}`,
  "package ng.transporter.ui",
  "",
  "import androidx.compose.ui.graphics.Color",
  "import androidx.compose.ui.text.font.FontWeight",
  "import androidx.compose.ui.unit.dp",
  "",
  "object TColor {",
  ...Object.entries(allColors).map(([k, v]) => `    val ${k} = ${kt(v)}`),
  "}",
  "",
  "object TGradient {",
  ...Object.entries(gradients).map(([k, stops]) => `    val ${k} = listOf(${stops.map(kt).join(", ")})`),
  "}",
  "",
  "data class TypeToken(val size: Float, val weight: FontWeight, val lineHeight: Float)",
  "",
  "object TType {",
  ...Object.entries(t.type).map(([k, v]) => `    val ${k} = TypeToken(${v.size}f, FontWeight(${v.weight}), ${v.lineHeight}f)`),
  "}",
  "",
  "object TRadius {",
  ...Object.entries(t.radius).map(([k, v]) => `    val ${k} = ${v}.dp`),
  "}",
  "",
  "object TSpace {",
  ...Object.entries(t.space).map(([k, v]) => `    val ${k} = ${v}.dp`),
  "}",
  "",
  "object TTouch {",
  ...Object.entries(t.touch).map(([k, v]) => `    val ${k} = ${v}.dp`),
  "}",
  "",
  `const val FONT_FAMILY = "${t.font.family}"`,
  "",
];
const ktPath = resolve(here, "../../android/app/src/main/kotlin/ng/transporter/ui/Tokens.kt");
writeFileSync(ktPath, lines.join("\n"));
console.log("tokens built: dist/tokens.css, dist/tokens.ts, android Tokens.kt");
