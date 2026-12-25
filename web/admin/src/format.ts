const naira = new Intl.NumberFormat("en-NG", { style: "currency", currency: "NGN", maximumFractionDigits: 0 });

/** 85000 kobo -> "₦850" */
export const money = (kobo: number) => naira.format(Math.round(kobo / 100));

/** Signed, for ledger rows: "+₦2,000" / "-₦850" */
export const signedMoney = (kobo: number) => (kobo > 0 ? "+" : kobo < 0 ? "-" : "") + money(Math.abs(kobo));

const dayFmt = new Intl.DateTimeFormat("en-NG", { day: "numeric", month: "short", timeZone: "Africa/Lagos" });
const timeFmt = new Intl.DateTimeFormat("en-NG", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Africa/Lagos" });

export const day = (iso: string) => dayFmt.format(new Date(iso));

const yearFmt = new Intl.DateTimeFormat("en-NG", { day: "numeric", month: "short", year: "numeric", timeZone: "Africa/Lagos" });
const isoFmt = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Lagos" }); // 2026-12-21

/** The day in Lagos, as a date input wants it: "2026-12-21". */
export const isoDay = (d: Date) => isoFmt.format(d);

/** "12 Nov", or "12 Nov 2025" in another year. */
export function date(iso: string) {
  const d = new Date(iso);
  return (isoDay(d).slice(0, 4) === isoDay(new Date()).slice(0, 4) ? dayFmt : yearFmt).format(d);
}

/** "Today, 2:14 pm", "12 Nov", or "12 Nov 2025" in another year. */
export function when(iso: string) {
  const d = new Date(iso);
  return isoDay(d) === isoDay(new Date()) ? `Today, ${timeFmt.format(d)}` : date(iso);
}

/** 164 -> "2 h 44 min" */
export function duration(minutes: number) {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  if (minutes < 1) return "under a minute";
  return [h && `${h} h`, m && `${m} min`].filter(Boolean).join(" ");
}

export const plural = (n: number, one: string, many = one + "s") => `${n.toLocaleString("en-NG")} ${n === 1 ? one : many}`;
