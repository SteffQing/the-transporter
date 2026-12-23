// The commission and refund rules, and the maths behind them. The sums are the
// server's (backend/internal/pricing): whole kobo, rounded down, so the example
// on the Rules page shows what will really happen.

export type Step = { within_minutes: number; refund_pct: number };

export type Rule = {
  id: number;
  commission_pct: number;
  no_show_refund_pct: number;
  late_cancel: Step[]; // shortest notice first
  created_by: string | null; // null for the first one, made from the server's settings
  created_by_name: string;
  created_at: string;
};

export type RulesPage = { current: Rule | null; history: Rule[] };

/** What a new version is made of. */
export type Terms = Pick<Rule, "commission_pct" | "no_show_refund_pct" | "late_cancel">;

/** Limits the server enforces too. */
export const MAX_COMMISSION = 50;
export const MAX_STEPS = 10;
export const MAX_DAYS = 30;

/** An example seat: N10,000. */
export const EXAMPLE_KOBO = 1_000_000;

/** (driver gets, we keep) for an amount, as pricing.Rates.Split. */
export function split(kobo: number, commissionPct: number): [driver: number, us: number] {
  const us = Math.floor((kobo * commissionPct) / 100);
  return [kobo - us, us];
}

/** (given back, kept) when a part of the fare is given back, as NoShowSplit and CancelSplit. */
export function refundSplit(kobo: number, refundPct: number): [back: number, kept: number] {
  const back = Math.floor((kobo * refundPct) / 100);
  return [back, kobo - back];
}

/** "24 hours", "90 minutes": how the server says a time before pickup. */
export function within(minutes: number) {
  if (minutes % 60 === 0) return minutes === 60 ? "1 hour" : `${minutes / 60} hours`;
  return `${minutes} minutes`;
}

export type Draft = { commission: string; noShow: string; steps: { hours: string; pct: string }[] };

export const draftOf = (r: Terms | null | undefined): Draft => ({
  commission: String(r?.commission_pct ?? 5),
  noShow: String(r?.no_show_refund_pct ?? 50),
  steps: (r?.late_cancel ?? []).map((s) => ({ hours: String(s.within_minutes / 60), pct: String(s.refund_pct) })),
});

const whole = (s: string) => (/^\d+$/.test(s.trim()) ? Number(s) : NaN);

/** The terms a draft says, or what is wrong with it, in words for the person typing. */
export function termsOf(d: Draft): { terms: Terms } | { problem: string } {
  const commission = whole(d.commission);
  if (!(commission >= 0 && commission <= MAX_COMMISSION)) return { problem: `Commission must be a whole number from 0 to ${MAX_COMMISSION}.` };
  const noShow = whole(d.noShow);
  if (!(noShow >= 0 && noShow <= 100)) return { problem: "The no-show refund must be a whole number from 0 to 100." };
  if (d.steps.length > MAX_STEPS) return { problem: `Use at most ${MAX_STEPS} late-cancel rules.` };
  const steps: Step[] = [];
  for (const s of d.steps) {
    const hours = Number(s.hours.trim().replace(",", "."));
    const minutes = Math.round(hours * 60);
    if (!s.hours.trim() || !(minutes >= 1 && minutes <= MAX_DAYS * 24 * 60)) return { problem: `Each time before pickup must be from 1 minute to ${MAX_DAYS} days.` };
    const pct = whole(s.pct);
    if (!(pct >= 0 && pct <= 100)) return { problem: "Each late-cancel refund must be a whole number from 0 to 100." };
    steps.push({ within_minutes: minutes, refund_pct: pct });
  }
  steps.sort((a, b) => a.within_minutes - b.within_minutes);
  for (let i = 1; i < steps.length; i++) {
    if (steps[i].within_minutes === steps[i - 1].within_minutes) return { problem: "Two late-cancel rules can't have the same time." };
    if (steps[i].refund_pct < steps[i - 1].refund_pct) return { problem: "Cancelling earlier can't give back less than cancelling later." };
  }
  return { terms: { commission_pct: commission, no_show_refund_pct: noShow, late_cancel: steps } };
}

export const same = (a: Terms, b: Terms) =>
  a.commission_pct === b.commission_pct &&
  a.no_show_refund_pct === b.no_show_refund_pct &&
  a.late_cancel.length === b.late_cancel.length &&
  a.late_cancel.every((s, i) => s.within_minutes === b.late_cancel[i].within_minutes && s.refund_pct === b.late_cancel[i].refund_pct);
