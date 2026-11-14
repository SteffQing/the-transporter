const naira = new Intl.NumberFormat("en-NG", { style: "currency", currency: "NGN", maximumFractionDigits: 0 });

/** 85000 kobo -> "₦850" */
export const money = (kobo: number) => naira.format(Math.round(kobo / 100));

/** Signed, for ledger rows: "+₦2,000" / "-₦850" */
export const signedMoney = (kobo: number) => (kobo > 0 ? "+" : kobo < 0 ? "-" : "") + money(Math.abs(kobo));

const dayFmt = new Intl.DateTimeFormat("en-NG", { day: "numeric", month: "short", timeZone: "Africa/Lagos" });
const timeFmt = new Intl.DateTimeFormat("en-NG", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Africa/Lagos" });

export const day = (iso: string) => dayFmt.format(new Date(iso));

/** "Today, 2:14 pm" or "12 Nov". */
export function when(iso: string) {
  const d = new Date(iso);
  return dayFmt.format(d) === dayFmt.format(new Date()) ? `Today, ${timeFmt.format(d)}` : dayFmt.format(d);
}

export const plural = (n: number, one: string, many = one + "s") => `${n.toLocaleString("en-NG")} ${n === 1 ? one : many}`;
