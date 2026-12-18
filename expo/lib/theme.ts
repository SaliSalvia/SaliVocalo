import { DarkTheme, DefaultTheme, type Theme } from "expo-router";
import { colorScheme, useColorScheme } from "nativewind";
import { type ColorValue, DynamicColorIOS, Platform, StyleSheet } from "react-native";

export { innerRadius, radius } from "./radius";

// Spacing steps in pt; the same names as the Tailwind spacing tokens.
export const space = { inline: 4, stack: 8, item: 12, inset: 16, margin: 20, group: 32, pause: 48, hero: 96 } as const;

// One device pixel: the width of every separator line (`border-hairline`, `h-hairline` in classes).
export const hairline = StyleSheet.hairlineWidth;

// Hex mirror of the RGB channels in global.css — change a token in both places.
export const palette = {
  light: {
    background: "#0a0a0a",
    foreground: "#f4f4f5",
    card: "#171717",
    cardForeground: "#f4f4f5",
    primary: "#0f766e",
    primaryForeground: "#ffffff",
    secondary: "#262626",
    secondaryForeground: "#f4f4f5",
    muted: "#202020",
    mutedForeground: "#a8a8a8",
    destructive: "#f87171",
    destructiveForeground: "#0a0a0a",
    border: "#2c2c2c",
    input: "#262626",
  },
  dark: {
    background: "#0a0a0a",
    foreground: "#f4f4f5",
    card: "#171717",
    cardForeground: "#f4f4f5",
    primary: "#0f766e",
    primaryForeground: "#ffffff",
    secondary: "#262626",
    secondaryForeground: "#f4f4f5",
    muted: "#202020",
    mutedForeground: "#a8a8a8",
    destructive: "#f87171",
    destructiveForeground: "#0a0a0a",
    border: "#2c2c2c",
    input: "#262626",
  },
} as const;

/** The two sections of the signal chain: vocal cleanup is teal, mix and master is indigo. `Ink` is the tint for text and marks. */
export const brand = {
  clean: "#0f766e",
  cleanInk: "#5eead4",
  mix: "#4338ca",
  mixInk: "#a5b4fc",
} as const;

export type ColorScheme = keyof typeof palette;
export type ThemeColors = (typeof palette)[ColorScheme];

// NativeWind's store is what `dark:` utilities read, so hook colors and utilities cannot disagree.
export function useAppColorScheme(): ColorScheme {
  return useColorScheme().colorScheme === "dark" ? "dark" : "light";
}

export function useThemeColors(): ThemeColors {
  return palette[useAppColorScheme()];
}

/**
 * A color with a light and a dark value, for style props on every platform (`DynamicColorIOS` throws on Android).
 *
 * iOS swaps it natively when the appearance changes. Android and web return the value for the scheme at the time
 * of the call, so call it while rendering a component that re-renders on a scheme change (one using `useThemeColors`).
 */
export function dynamicColor(light: string, dark: string): ColorValue {
  if (Platform.OS === "ios") return DynamicColorIOS({ light, dark });
  return colorScheme.get() === "dark" ? dark : light;
}

function navigationTheme(scheme: ColorScheme, base: Theme): Theme {
  const colors = palette[scheme];
  return {
    ...base,
    colors: {
      primary: colors.primary,
      background: colors.background,
      card: colors.card,
      text: colors.foreground,
      border: colors.border,
      notification: colors.destructive,
    },
  };
}

export const navigationThemes: Record<ColorScheme, Theme> = {
  light: navigationTheme("light", DefaultTheme),
  dark: navigationTheme("dark", DarkTheme),
};
