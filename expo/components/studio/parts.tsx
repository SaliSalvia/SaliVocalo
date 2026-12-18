import { useRouter } from "expo-router";
import { type SFSymbol, SymbolView } from "expo-symbols";
import type { ReactNode } from "react";
import { Pressable, View } from "react-native";

import { rowRtl } from "@/lib/fa";
import { tick } from "@/lib/haptics";
import { symbolProps } from "@/lib/symbols";
import { radius, useThemeColors } from "@/lib/theme";
import { cn } from "@/lib/utils";

import { T } from "./T";

export function IconButton({ symbol, label, onPress, tint }: { symbol: SFSymbol; label: string; onPress: () => void; tint?: string }) {
  const colors = useThemeColors();
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      onPress={onPress}
      className="items-center justify-center rounded-full active:bg-secondary"
      style={{ width: 44, height: 44 }}
    >
      <SymbolView {...symbolProps(symbol)} size={24} tintColor={tint ?? colors.foreground} />
    </Pressable>
  );
}

/** Top row of a pushed screen: back on the right, where a right-to-left screen begins. */
export function ScreenTop({ title, trailing }: { title: string; trailing?: ReactNode }) {
  const router = useRouter();
  return (
    <View style={{ flexDirection: rowRtl, alignItems: "center", minHeight: 44, gap: 4 }}>
      <IconButton
        symbol="chevron.right"
        label="بازگشت"
        onPress={() => (router.canGoBack() ? router.back() : router.replace("/"))}
      />
      <T w="bold" className="flex-1 text-[22px] leading-[34px]" numberOfLines={1}>
        {title}
      </T>
      {trailing}
    </View>
  );
}

interface SegmentedProps<V extends string | number> {
  options: { label: string; value: V }[];
  value: V;
  onChange: (value: V) => void;
  tint: string;
  label: string;
}

/** A few exclusive choices on one track; the first option sits on the right. */
export function Segmented<V extends string | number>({ options, value, onChange, tint, label }: SegmentedProps<V>) {
  return (
    <View
      accessibilityRole="tablist"
      accessibilityLabel={label}
      className="bg-muted"
      style={{ flexDirection: rowRtl, borderRadius: radius.control, padding: 3, gap: 3 }}
    >
      {options.map((option) => {
        const selected = option.value === value;
        return (
          <Pressable
            key={String(option.value)}
            accessibilityRole="tab"
            accessibilityState={{ selected }}
            onPress={() => {
              if (selected) return;
              tick();
              onChange(option.value);
            }}
            className="flex-1 items-center justify-center active:opacity-80"
            style={{ minHeight: 44, borderRadius: radius.control - 3, backgroundColor: selected ? tint : "transparent" }}
          >
            <T w={selected ? "bold" : "medium"} className={cn("text-[15px] leading-[24px]", !selected && "text-muted-foreground")}>
              {option.label}
            </T>
          </Pressable>
        );
      })}
    </View>
  );
}

/** The main action of a screen: one tall pill in the section's colour. */
export function BigButton({
  label,
  symbol,
  onPress,
  tint,
  disabled,
}: {
  label: string;
  symbol?: SFSymbol;
  onPress: () => void;
  tint: string;
  disabled?: boolean;
}) {
  const colors = useThemeColors();
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: !!disabled }}
      disabled={disabled}
      onPress={onPress}
      className="items-center justify-center active:opacity-80"
      style={{
        flexDirection: rowRtl,
        gap: 8,
        minHeight: 60,
        borderRadius: 30,
        paddingHorizontal: 20,
        backgroundColor: disabled ? colors.secondary : tint,
      }}
    >
      {symbol ? <SymbolView {...symbolProps(symbol)} size={24} tintColor={disabled ? colors.mutedForeground : colors.primaryForeground} /> : null}
      <T w="bold" className={cn("text-[17px] leading-[28px]", disabled ? "text-muted-foreground" : "text-primary-foreground")}>
        {label}
      </T>
    </Pressable>
  );
}
