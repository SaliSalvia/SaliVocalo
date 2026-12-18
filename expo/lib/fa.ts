import { I18nManager } from "react-native";

const DIGITS = "۰۱۲۳۴۵۶۷۸۹";

/** Persian digits, with the Persian decimal mark. */
export function fa(value: number | string): string {
  const text = String(value)
    .replace(/\d/g, (d) => DIGITS[Number(d)])
    .replace(/\./g, "٫")
    .replace(/-/g, "−");
  // A negative number keeps its sign in front inside right-to-left text.
  return text.includes("−") ? `\u2066${text}\u2069` : text;
}

export function clock(seconds: number): string {
  const s = Math.max(0, Math.floor(seconds));
  return fa(`${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`);
}

export function when(timestamp: number, now = Date.now()): string {
  const date = new Date(timestamp);
  const days = Math.round((new Date(now).setHours(0, 0, 0, 0) - new Date(timestamp).setHours(0, 0, 0, 0)) / 86400000);
  const time = fa(`${String(date.getHours()).padStart(2, "0")}:${String(date.getMinutes()).padStart(2, "0")}`);
  if (days <= 0) return `امروز ${time}`;
  if (days === 1) return `دیروز ${time}`;
  return `${fa(days)} روز پیش`;
}

/**
 * Row direction for a right-to-left screen. A phone set to Persian mirrors rows on its own,
 * so the row is reversed only where the system has not already done it.
 */
export const rowRtl = I18nManager.isRTL ? ("row" as const) : ("row-reverse" as const);
/** A row that must read left to right whatever the phone's language: a number with its Latin unit. */
export const rowLtr = I18nManager.isRTL ? ("row-reverse" as const) : ("row" as const);
