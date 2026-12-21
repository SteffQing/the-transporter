// Turns tokens.json into one file per platform. Run: npm run build
//   dist/tokens.css   CSS custom properties (web apps, landing)
//   dist/tokens.ts    typed object + resolveMotion() (web apps, React Native / Reanimated)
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

// ---------- Motion helpers ----------
// Motion entries are either the original plain numbers (fastMs, slowMs), a
// single token { value, unit?, use }, or a group of those (duration, ease...).
const isMeta = (v) => v !== null && typeof v === "object" && !Array.isArray(v) && "value" in v && "use" in v;
const motionEntries = (obj) => Object.entries(obj || {}).filter(([k]) => !k.startsWith("$"));
const cubicBezier = (points) => `cubic-bezier(${points.join(", ")})`;
const cssMotionValue = (meta) => (meta.unit === "cubic-bezier" ? cubicBezier(meta.value) : `${meta.value}${meta.unit || ""}`);
const easeCss = Object.fromEntries(motionEntries(t.motion.ease).map(([k, v]) => [k, cubicBezier(v.value)]));

// Plain groups may carry a "$comment"; it never reaches the output.
const plainEntries = (obj) => Object.entries(obj || {}).filter(([k]) => !k.startsWith("$"));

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
for (const [k, v] of Object.entries(t.size || {})) css.push(`  --size-${kebab(k)}: ${v}px;`);
for (const [k, v] of Object.entries(t.touch)) css.push(`  --touch-${kebab(k)}: ${v}px;`);
for (const [k, v] of plainEntries(t.art)) css.push(`  --art-${kebab(k)}: ${v};`);
// Legacy motion durations keep their original names and values (non-breaking).
for (const [k, v] of motionEntries(t.motion)) {
  if (typeof v === "number") css.push(`  --motion-${kebab(k.replace("Ms", ""))}: ${v}ms;`);
}
// The full motion set: --motion-<group>-<name> (or --motion-<name> for
// stagger/parallax), each with a one-line use comment. Durations are ms,
// distances/lift px, easings cubic-bezier() strings, spring/scale/parallax unitless.
for (const [group, entry] of motionEntries(t.motion)) {
  if (typeof entry === "number") continue;
  const groupTokens = isMeta(entry) ? [[group, entry]] : motionEntries(entry).map(([k, v]) => [`${group}-${k}`, v]);
  for (const [name, meta] of groupTokens) {
    if (!isMeta(meta)) continue;
    css.push(`  /* ${meta.use} */`, `  --motion-${kebab(name)}: ${cssMotionValue(meta)};`);
  }
}
css.push("}", "");
mkdirSync(resolve(here, "dist"), { recursive: true });
writeFileSync(resolve(here, "dist/tokens.css"), css.join("\n"));

// ---------- Android resources ----------
// The system draws the splash before any Kotlin runs, so its colours have to be resources.
const androidRes = resolve(here, "../../android/app/src/main/res/values");
mkdirSync(androidRes, { recursive: true });
writeFileSync(resolve(androidRes, "tokens.xml"), [
  `<?xml version="1.0" encoding="utf-8"?>`,
  `<!-- ${banner} -->`,
  "<resources>",
  ...["primary", "onPrimary", "background"].map((k) => `    <color name="token_${kebab(k).replace(/-/g, "_")}">${allColors[k]}</color>`),
  "</resources>",
  "",
].join("\n"));

// ---------- TypeScript ----------
// The motion block is written by hand so every token carries its one-line use
// comment; values are JSON literals (numbers, numeric bezier arrays, spring object).
const tsLiteral = (v) => (Array.isArray(v) ? `[${v.join(", ")}]` : JSON.stringify(v));
const motionTsLines = (obj, indent) => {
  const pad = " ".repeat(indent);
  const lines = [];
  for (const [k, v] of motionEntries(obj)) {
    if (typeof v === "number") {
      const note = k === "fastMs" ? "Legacy fast duration in ms (original token, kept unchanged)"
        : k === "slowMs" ? "Legacy slow duration in ms (original token, kept unchanged)" : "";
      if (note) lines.push(`${pad}/** ${note} */`);
      lines.push(`${pad}${JSON.stringify(k)}: ${v},`);
    } else if (isMeta(v)) {
      lines.push(`${pad}/** ${v.use} */`, `${pad}${JSON.stringify(k)}: ${tsLiteral(v.value)},`);
    } else if (v !== null && typeof v === "object") {
      lines.push(`${pad}${JSON.stringify(k)}: {`, ...motionTsLines(v, indent + 2), `${pad}},`);
    }
  }
  return lines;
};
const plainTokens = JSON.stringify(
  { color: allColors, gradient: gradients, font: t.font, type: t.type, radius: t.radius, space: t.space, size: t.size || {}, touch: t.touch, art: Object.fromEntries(plainEntries(t.art)) },
  null,
  2,
);
const motionBlock = [`  "motion": {`, ...motionTsLines(t.motion, 4), "  }"].join("\n");
// plainTokens ends with "\n}"; splice the commented motion block in before the closing brace.
const tokensLiteral = `${plainTokens.slice(0, -2)},\n${motionBlock}\n}`;
const durationKeys = motionEntries(t.motion.duration).map(([k]) => k);
const reducedDurations = durationKeys.map((k) => `${JSON.stringify(k)}: r`).join(", ");

const ts = `// ${banner}
export const tokens = ${tokensLiteral} as const;

export type ColorToken = keyof typeof tokens.color;
export type MotionDurationToken = keyof typeof tokens.motion.duration;
export type MotionEaseToken = keyof typeof tokens.motion.ease;

/** Easing curves as CSS cubic-bezier() strings (tokens.motion.ease holds the numeric control points). */
export const motionEaseCss = ${JSON.stringify(easeCss, null, 2)} as const;

export interface ResolvedMotion {
  /** True when this is the reduced-motion variant. */
  reduced: boolean;
  /** True when only opacity should animate; transforms are dropped. */
  opacityOnly: boolean;
  /** Durations in milliseconds; every value equals tokens.motion.duration.reduced when reduced. */
  duration: Record<MotionDurationToken, number>;
  /** Control points [x1, y1, x2, y2] for Reanimated Easing.bezier(...). */
  ease: typeof tokens.motion.ease;
  /** Spring config for gesture-driven motion (not a cubic-bezier). */
  spring: typeof tokens.motion.spring;
  /** Reveal distances in px; 0 when reduced. */
  distance: { reveal: number; revealMin: number };
  /** Hover lift in px; 0 when reduced. */
  lift: { hover: number };
  /** Scale factors; 1 when reduced. */
  scale: { hover: number; press: number };
  /** Stagger interval in ms; equals the reduced duration when reduced. */
  stagger: number;
  /** Parallax multiplier of scroll delta; 0 when reduced. */
  parallax: number;
  /** Reveal timing in ms; maxTotal collapses to the reduced duration when reduced. */
  reveal: { maxTotal: number };
}

/**
 * Returns the motion tokens to animate with. Pass \`true\` for reduced motion
 * (prefers-reduced-motion on web or the OS reduce-motion setting on mobile):
 * durations collapse to tokens.motion.duration.reduced, transforms are dropped
 * (distance, lift and parallax become 0, scale becomes 1) and only opacity
 * should animate.
 */
export function resolveMotion(reduced: boolean): ResolvedMotion {
  const m = tokens.motion;
  if (!reduced) {
    return {
      reduced: false,
      opacityOnly: false,
      duration: m.duration,
      ease: m.ease,
      spring: m.spring,
      distance: m.distance,
      lift: m.lift,
      scale: m.scale,
      stagger: m.stagger,
      parallax: m.parallax,
      reveal: m.reveal,
    };
  }
  const r = m.duration.reduced;
  return {
    reduced: true,
    opacityOnly: true,
    duration: { ${reducedDurations} },
    ease: m.ease,
    spring: m.spring,
    distance: { reveal: 0, revealMin: 0 },
    lift: { hover: 0 },
    scale: { hover: 1, press: 1 },
    stagger: r,
    parallax: 0,
    reveal: { maxTotal: r },
  };
}
`;
writeFileSync(resolve(here, "dist/tokens.ts"), ts);

// ---------- Kotlin ----------
// Motion is emitted as TMotion with the same groups as tokens.motion so Compose
// code can build tweens/easings from tokens (never hard-coded durations).
function motionKotlinLines() {
  const kFloat = (n) => `${n}f`;
  const lines = ["object TMotion {"];
  const group = (name, body) => lines.push(`    object ${name} {`, ...body, "    }", "");
  const withComments = (entries, format) => entries.flatMap(([k, v]) => [`        /** ${v.use} */`, `        ${format(k, v)}`]);

  group("Duration", withComments(motionEntries(t.motion.duration), (k, v) => `const val ${k} = ${v.value}`));
  group("Ease", withComments(motionEntries(t.motion.ease), (k, v) => `val ${k} = listOf(${v.value.map(kFloat).join(", ")})`));
  group("Spring", withComments(motionEntries(t.motion.spring), (k, v) => `const val ${k} = ${kFloat(v.value)}`));
  group("Distance", withComments(motionEntries(t.motion.distance), (k, v) => `val ${k} = ${v.value}.dp`));
  group("Lift", withComments(motionEntries(t.motion.lift), (k, v) => `val ${k} = ${v.value}.dp`));
  group("Scale", withComments(motionEntries(t.motion.scale), (k, v) => `const val ${k} = ${kFloat(v.value)}`));
  group("Reveal", withComments(motionEntries(t.motion.reveal), (k, v) => `const val ${k} = ${v.value}`));
  for (const key of ["stagger", "parallax"]) {
    const meta = t.motion[key];
    if (isMeta(meta)) {
      lines.push(`    /** ${meta.use} */`, `    const val ${key} = ${key === "parallax" ? kFloat(meta.value) : meta.value}`, "");
    }
  }
  if (lines[lines.length - 1] === "") lines.pop();
  lines.push("}", "");
  return lines;
}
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
  "object TSize {",
  ...Object.entries(t.size || {}).map(([k, v]) => `    val ${k} = ${v}.dp`),
  "}",
  "",
  "object TTouch {",
  ...Object.entries(t.touch).map(([k, v]) => `    val ${k} = ${v}.dp`),
  "}",
  "",
  "object TArt {",
  ...plainEntries(t.art).map(([k, v]) => `    const val ${k} = ${v}f`),
  "}",
  "",
  ...motionKotlinLines(),
  `const val FONT_FAMILY = "${t.font.family}"`,
  "",
];
const ktPath = resolve(here, "../../android/app/src/main/kotlin/ng/transporter/ui/Tokens.kt");
writeFileSync(ktPath, lines.join("\n"));
console.log("tokens built: dist/tokens.css, dist/tokens.ts, android Tokens.kt");
