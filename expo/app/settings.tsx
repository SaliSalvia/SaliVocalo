import { SymbolView } from "expo-symbols";
import { ScrollView, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { ScreenTop, Segmented } from "@/components/studio/parts";
import { T } from "@/components/studio/T";
import { fa, rowRtl } from "@/lib/fa";
import { readable } from "@/lib/layout";
import { NEURAL_RUNTIME_AVAILABLE, PACKS } from "@/lib/packs";
import { MONITOR_GAINS, setSettings, TARGETS, useStore } from "@/lib/store";
import { symbolProps } from "@/lib/symbols";
import { brand, hairline, radius, useThemeColors } from "@/lib/theme";

const TARGET_NOTES: Record<number, string> = {
  [-16]: "آرام‌تر؛ مناسب پادکست و صدای گفتار.",
  [-14]: "استاندارد پخش آنلاین؛ پیشنهاد ما.",
  [-12]: "کمی بلندتر؛ برای شبکه‌های اجتماعی.",
  [-9]: "بلند و فشرده؛ قله‌ها همچنان زیر ‎−۱ dBTP می‌مانند.",
};
const GAIN_LABELS = ["کم", "متوسط", "بیشتر"];

export default function Settings() {
  const insets = useSafeAreaInsets();
  const colors = useThemeColors();
  const { settings } = useStore();

  return (
    <View className="flex-1 bg-background">
      <ScrollView
        contentContainerStyle={{
          ...readable,
          paddingTop: insets.top + 8,
          paddingBottom: insets.bottom + 32,
          paddingHorizontal: 20,
        }}
      >
        <ScreenTop title="تنظیمات" />

        <T w="bold" className="mb-item mt-group">
          بلندی خروجی (LUFS)
        </T>
        <Segmented
          label="بلندی خروجی"
          tint={brand.mix}
          value={settings.targetLufs}
          onChange={(targetLufs) => setSettings({ targetLufs })}
          options={TARGETS.map((value) => ({ label: fa(value), value }))}
        />
        <T className="mt-stack text-[13px] leading-[20px] text-muted-foreground">{TARGET_NOTES[settings.targetLufs]}</T>

        <T w="bold" className="mb-item mt-group">
          صدای بیت هنگام ضبط
        </T>
        <Segmented
          label="صدای بیت هنگام ضبط"
          tint={brand.clean}
          value={settings.monitorGain}
          onChange={(monitorGain) => setSettings({ monitorGain })}
          options={MONITOR_GAINS.map((value, i) => ({ label: GAIN_LABELS[i], value }))}
        />
        <T className="mt-stack text-[13px] leading-[20px] text-muted-foreground">
          بیت همیشه آرام پخش می‌شود تا کمتر وارد میکروفون شود. در میکس نهایی، فایل اصلی و کامل بیت به کار می‌رود.
        </T>

        <T w="bold" className="mb-item mt-group">
          بسته‌های تقویت کیفیت
        </T>
        <View className="bg-card" style={{ borderRadius: radius.card, paddingHorizontal: 16 }}>
          {PACKS.map((pack, i) => (
            <View key={pack.id}>
              {i > 0 ? <View style={{ height: hairline, backgroundColor: colors.border }} /> : null}
              <View style={{ paddingVertical: 16, opacity: 0.7 }}>
                <T w="medium">{pack.title}</T>
                <T className="text-[15px] leading-[24px] text-muted-foreground">{pack.description}</T>
                <T className="mt-stack text-[13px] leading-[20px]" style={{ color: brand.mixInk }}>
                  {NEURAL_RUNTIME_AVAILABLE && pack.modelUrl ? "آمادهٔ دانلود" : "در این نسخه در دسترس نیست"}
                </T>
              </View>
            </View>
          ))}
        </View>
        <T className="mt-stack text-[13px] leading-[20px] text-muted-foreground">
          این بسته‌ها اختیاری‌اند. پردازش هفت‌مرحله‌ای داخل برنامه بدون آن‌ها و بدون اینترنت کامل کار می‌کند.
        </T>

        <View style={{ flexDirection: rowRtl, alignItems: "flex-start", gap: 12, marginTop: 48 }}>
          <SymbolView {...symbolProps("lock.fill")} size={24} tintColor={brand.cleanInk} />
          <View style={{ flex: 1 }}>
            <T w="medium">حریم خصوصی</T>
            <T className="text-[15px] leading-[24px] text-muted-foreground">
              ضبط، پردازش و ذخیره فقط روی همین گوشی انجام می‌شود. هیچ صدایی به هیچ سروری فرستاده نمی‌شود و برنامه بدون
              اینترنت کار می‌کند. فایل‌ها فقط وقتی از گوشی بیرون می‌روند که خودتان آن‌ها را به اشتراک بگذارید.
            </T>
          </View>
        </View>
      </ScrollView>
    </View>
  );
}
