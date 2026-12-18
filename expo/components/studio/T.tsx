import { Text, type TextProps } from "react-native";

import { cn } from "@/lib/utils";

const families = {
  regular: "Vazirmatn_400Regular",
  medium: "Vazirmatn_500Medium",
  bold: "Vazirmatn_700Bold",
} as const;

interface Props extends TextProps {
  w?: keyof typeof families;
}

/** The app's text: Vazirmatn, body size unless the caller sets another. Persian text aligns right on its own. */
export function T({ w = "regular", className, style, ...props }: Props) {
  return (
    <Text
      className={cn("text-[17px] leading-[28px] text-foreground", className)}
      style={[{ fontFamily: families[w] }, style]}
      {...props}
    />
  );
}
