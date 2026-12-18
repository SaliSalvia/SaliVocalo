import { useState } from "react";
import { type ColorValue, Pressable, View } from "react-native";

import { rowLtr } from "@/lib/fa";

interface Props {
  /** Bar heights, 0 to 1. Time always runs left to right. */
  peaks: number[];
  height: number;
  color: ColorValue;
  /** Colour of the part not played yet; without it every bar takes `color`. */
  restColor?: ColorValue;
  /** Share played, 0 to 1. */
  progress?: number;
  gap?: number;
  onSeek?: (fraction: number) => void;
  accessibilityLabel?: string;
}

/** The app's meter: one rounded bar per slice of time, as on a console's level display. */
export function Bars({ peaks, height, color, restColor, progress = 1, gap = 2, onSeek, accessibilityLabel }: Props) {
  const [width, setWidth] = useState(0);
  const played = Math.round(progress * peaks.length);
  const bars = (
    <View
      style={{ height, flexDirection: rowLtr, alignItems: "center", gap }}
      onLayout={(event) => setWidth(event.nativeEvent.layout.width)}
      accessibilityLabel={onSeek ? undefined : accessibilityLabel}
    >
      {peaks.map((peak, i) => (
        <View
          key={i}
          style={{
            flex: 1,
            height: Math.max(3, Math.round(peak * height)),
            borderRadius: 2,
            backgroundColor: restColor && i >= played ? restColor : color,
          }}
        />
      ))}
    </View>
  );
  if (!onSeek) return bars;
  return (
    <Pressable
      accessibilityRole="adjustable"
      accessibilityLabel={accessibilityLabel}
      onPress={(event) => {
        if (width > 0) onSeek(Math.max(0, Math.min(1, event.nativeEvent.locationX / width)));
      }}
      style={{ minHeight: 44, justifyContent: "center" }}
    >
      {bars}
    </Pressable>
  );
}
