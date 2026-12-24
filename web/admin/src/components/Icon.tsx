// Small line icons for navigation and buttons, drawn on a 16px grid with a
// 1.5px stroke in currentColor. Icons help a word; they never replace one.
import type { SVGProps } from "react";

const paths = {
  overview: "M2.5 2.5h4.5v5.5H2.5zM9 2.5h4.5v3.5H9zM9 8h4.5v5.5H9zM2.5 10h4.5v3.5H2.5z",
  checks: "M8 1.8l5 2v4c0 3.1-2.1 5.4-5 6.4-2.9-1-5-3.3-5-6.4v-4zM5.6 8.1l1.7 1.7 3.1-3.3",
  withdrawals: "M2 4.5h12v8H2zM2 7h12M4.5 10.2h2.5",
  people: "M6 7.2a2.3 2.3 0 100-4.6 2.3 2.3 0 000 4.6zM1.8 13.5c.4-2.4 2.1-3.8 4.2-3.8s3.8 1.4 4.2 3.8M10.6 2.8a2.2 2.2 0 010 4.3M12 9.9c1.3.5 2 1.7 2.2 3.6",
  trips: "M3 12.5V9.4L4.3 5.6c.2-.6.7-.9 1.3-.9h4.8c.6 0 1.1.3 1.3.9L13 9.4v3.1M3 9.4h10M3 12.5h1.8M11.2 12.5H13M5 11h.01M11 11h.01",
  routes: "M3.5 13a1.5 1.5 0 100-3 1.5 1.5 0 000 3zM12.5 6a1.5 1.5 0 100-3 1.5 1.5 0 000 3zM3.5 10V8c0-1.1.9-2 2-2h3c1.1 0 2-.9 2-2v-.5M8.5 13h2c1.1 0 2-.9 2-2V6",
  rules: "M3 4h10M3 8h10M3 12h10M6 2.5v3M10.5 6.5v3M5 10.5v3",
  activity: "M1.8 8h2.6l1.8-4.5 3.4 9 1.8-4.5h2.8",
  admins: "M8 7.2a2.6 2.6 0 100-5.2 2.6 2.6 0 000 5.2zM3 14c.5-2.8 2.5-4.4 5-4.4s4.5 1.6 5 4.4",
  account: "M8 14.2A6.2 6.2 0 108 1.8a6.2 6.2 0 000 12.4zM8 8.6a2.2 2.2 0 100-4.4 2.2 2.2 0 000 4.4zM4 12.4c.8-1.4 2.2-2.2 4-2.2s3.2.8 4 2.2",
  search: "M7.2 12.2a5 5 0 100-10 5 5 0 000 10zM14 14l-3.3-3.3",
  menu: "M2.5 4.5h11M2.5 8h11M2.5 11.5h11",
  close: "M4 4l8 8M12 4l-8 8",
  sun: "M8 10.8a2.8 2.8 0 100-5.6 2.8 2.8 0 000 5.6zM8 1.5v1.3M8 13.2v1.3M1.5 8h1.3M13.2 8h1.3M3.4 3.4l.9.9M11.7 11.7l.9.9M3.4 12.6l.9-.9M11.7 4.3l.9-.9",
  moon: "M13.5 9.6A5.8 5.8 0 016.4 2.5a5.8 5.8 0 107.1 7.1z",
  system: "M2 3h12v8H2zM5.5 14h5M8 11v3",
  arrow: "M6 3.5L10.5 8 6 12.5",
  back: "M10 3.5L5.5 8l4.5 4.5",
  enter: "M13 3.5v4.5c0 1.1-.9 2-2 2H3.5M6 7.5L3.5 10 6 12.5",
} as const;

export type IconName = keyof typeof paths;

export function Icon({ name, size = 16, ...rest }: { name: IconName; size?: number } & SVGProps<SVGSVGElement>) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 16 16"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.5}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden
      focusable="false"
      {...rest}
    >
      <path d={paths[name]} />
    </svg>
  );
}
