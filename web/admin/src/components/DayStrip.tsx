// 14 days of completed-trip fares as columns. One series, so no legend: the
// heading says what it is. Hover or tap a column for that day's numbers.
import { useState } from "react";
import { day, money, plural } from "../format";

type Day = { day: string; gross_kobo: number; trips: number };

const H = 120; // plot height in px
const BAR = 14; // column width (<= 24px)

export function DayStrip({ days }: { days: Day[] }) {
  const [active, setActive] = useState<number | null>(null);
  const max = Math.max(...days.map((d) => d.gross_kobo), 1);
  const top = niceCeil(max);
  const shown = active ?? days.length - 1; // default readout: today

  return (
    <figure className="daystrip">
      <figcaption className="daystrip-readout" aria-live="polite">
        <strong>{money(days[shown]?.gross_kobo ?? 0)}</strong>
        <span>
          {active === null ? "today" : day(days[shown].day)}, {plural(days[shown]?.trips ?? 0, "trip")}
        </span>
      </figcaption>

      <div className="daystrip-plot" onMouseLeave={() => setActive(null)}>
        <span className="daystrip-tick" style={{ bottom: H }}>{money(top)}</span>
        <span className="daystrip-tick" style={{ bottom: 0 }}>₦0</span>
        <div className="daystrip-cols" style={{ height: H }}>
          {days.map((d, i) => {
            const h = d.gross_kobo === 0 ? 0 : Math.max(3, (d.gross_kobo / top) * H);
            return (
              <button
                key={d.day}
                className="daystrip-col"
                aria-label={`${day(d.day)}: ${money(d.gross_kobo)}, ${plural(d.trips, "trip")}`}
                aria-pressed={active === i}
                onMouseEnter={() => setActive(i)}
                onFocus={() => setActive(i)}
                onClick={() => setActive(active === i ? null : i)}
              >
                <span className="daystrip-bar" style={{ height: h, width: BAR }} data-on={shown === i || undefined} />
              </button>
            );
          })}
        </div>
      </div>
      <div className="daystrip-axis" aria-hidden>
        <span>{days[0] && day(days[0].day)}</span>
        <span>Today</span>
      </div>

      {/* Same numbers as a table, for screen readers. */}
      <table className="visually-hidden">
        <caption>Fares from completed trips, last 14 days</caption>
        <thead>
          <tr><th>Day</th><th>Fares</th><th>Trips</th></tr>
        </thead>
        <tbody>
          {days.map((d) => (
            <tr key={d.day}><td>{day(d.day)}</td><td>{money(d.gross_kobo)}</td><td>{d.trips}</td></tr>
          ))}
        </tbody>
      </table>
    </figure>
  );
}

/** Round the axis top up to a clean naira value (in kobo). */
function niceCeil(kobo: number) {
  const n = kobo / 100;
  const step = 10 ** Math.floor(Math.log10(n));
  const nice = [1, 2, 5, 10].map((m) => m * step).find((v) => v >= n) ?? 10 * step;
  return nice * 100;
}
