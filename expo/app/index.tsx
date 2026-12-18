import { LinearGradient } from "expo-linear-gradient";
import { useRouter } from "expo-router";
import { SymbolView } from "expo-symbols";
import { FlatList, I18nManager, Pressable, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Bars } from "@/components/studio/Bars";
import { BigButton, IconButton } from "@/components/studio/parts";
import { T } from "@/components/studio/T";
import { useToast } from "@/components/ui/Toast";
import { clock, fa, rowRtl, when } from "@/lib/fa";
import { readable } from "@/lib/layout";
import { deleteTake, type Take, useStore } from "@/lib/store";
import { symbolProps } from "@/lib/symbols";
import { brand, hairline, useThemeColors } from "@/lib/theme";

// Resting levels of the seven channels, drawn as the strip of a console.
const STRIP = [0.62, 0.86, 0.48, 0.74, 0.95, 0.58, 0.8];
const BUTTON_AREA = 60 + 16;

function ChannelStrip() {
  const colors = useThemeColors();
  return (
    <View accessibilityLabel="هفت مرحلهٔ پردازش: سه مرحله تصفیهٔ ووکال و چهار مرحله میکس و مستر">
      <View style={{ flexDirection: rowRtl, alignItems: "flex-end", gap: 8, height: 112 }}>
        {STRIP.map((level, i) => {
          const tint = i < 3 ? brand.clean : brand.mix;
          return (
            <View key={i} style={{ flex: 1, height: "100%", justifyContent: "flex-end", gap: 3 }}>
              {Array.from({ length: 12 }, (_, row) => {
                const lit = 12 - row <= Math.round(level * 12);
                return <View key={row} style={{ flex: 1, borderRadius: 2, backgroundColor: lit ? tint : colors.muted }} />;
              })}
            </View>
          );
        })}
      </View>
      <View style={{ flexDirection: rowRtl, gap: 8, marginTop: 8 }}>
        {STRIP.map((_, i) => (
          <T key={i} w="medium" className="flex-1 text-center text-[13px] leading-[20px] text-muted-foreground">
            {fa(i + 1)}
          </T>
        ))}
      </View>
      <View style={{ flexDirection: rowRtl, gap: 8, marginTop: 4 }}>
        <T w="medium" style={{ flex: 3, color: brand.cleanInk }} className="text-center text-[13px] leading-[20px]">
          تصفیهٔ ووکال
        </T>
        <T w="medium" style={{ flex: 4, color: brand.mixInk }} className="text-center text-[13px] leading-[20px]">
          میکس و مستر
        </T>
      </View>
    </View>
  );
}

function TakeRow({ take, onOpen, onDelete }: { take: Take; onOpen: () => void; onDelete: () => void }) {
  const colors = useThemeColors();
  const done = take.status === "done";
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${take.title}، ${done ? "آماده" : "پردازش‌نشده"}`}
      accessibilityHint="برای حذف، نگه دارید"
      onPress={onOpen}
      onLongPress={onDelete}
      className="active:bg-card"
      style={{ flexDirection: rowRtl, alignItems: "center", gap: 16, minHeight: 72, paddingHorizontal: 20, paddingVertical: 12 }}
    >
      <View style={{ flex: 1 }}>
        <T w="medium" numberOfLines={1}>
          {take.title}
        </T>
        <T className="text-[13px] leading-[20px] text-muted-foreground" numberOfLines={1}>
          {when(take.createdAt)} · {clock(take.durationSec)}
        </T>
      </View>
      {done && take.peaks ? (
        <View style={{ width: 104 }}>
          <Bars peaks={take.peaks.filter((_, i) => i % 2 === 0)} height={32} color={brand.mixInk} />
        </View>
      ) : (
        <View style={{ flexDirection: rowRtl, alignItems: "center", gap: 4 }}>
          <T w="medium" style={{ color: brand.cleanInk }} className="text-[13px] leading-[20px]">
            ادامهٔ پردازش
          </T>
          <SymbolView {...symbolProps("chevron.left")} size={18} tintColor={colors.mutedForeground} />
        </View>
      )}
    </Pressable>
  );
}

export default function Studio() {
  const { ready, takes } = useStore();
  const insets = useSafeAreaInsets();
  const colors = useThemeColors();
  const router = useRouter();
  const toast = useToast();

  const header = (
    <View style={{ paddingHorizontal: 20 }}>
      <View style={{ flexDirection: rowRtl, alignItems: "center", minHeight: 44 }}>
        <View style={{ flex: 1, alignItems: I18nManager.isRTL ? "flex-start" : "flex-end" }}>
          <T w="bold" style={{ letterSpacing: 0.4 }} className="text-[15px] leading-[24px] text-muted-foreground">
            SalviaVocalo
          </T>
        </View>
        <IconButton symbol="gearshape" label="تنظیمات" onPress={() => router.push("/settings")} />
      </View>
      <T w="bold" className="mt-stack text-[34px] leading-[50px]">
        استودیوی جیبی
      </T>
      <T className="text-[15px] leading-[24px] text-muted-foreground">
        ضبط کن، بقیه با هفت مرحله روی همین گوشی انجام می‌شود.
      </T>
      <View style={{ marginTop: 32 }}>
        <ChannelStrip />
      </View>
      <View style={{ flexDirection: rowRtl, alignItems: "center", gap: 8, marginTop: 32 }}>
        <SymbolView {...symbolProps("lock.fill")} size={18} tintColor={brand.cleanInk} />
        <T className="flex-1 text-[13px] leading-[20px] text-muted-foreground">
          صدای شما از این گوشی بیرون نمی‌رود؛ ضبط، پردازش و ذخیره همین‌جاست.
        </T>
      </View>
      <T w="bold" className="mb-stack mt-pause text-[22px] leading-[34px]">
        برداشت‌ها
      </T>
    </View>
  );

  return (
    <View className="flex-1 bg-background">
      <FlatList
        data={takes}
        keyExtractor={(take) => take.id}
        ListHeaderComponent={header}
        ListEmptyComponent={
          ready ? (
            <T className="px-margin text-[15px] leading-[24px] text-muted-foreground">
              هنوز برداشتی ندارید. اولین ضبط شما اینجا می‌نشیند.
            </T>
          ) : undefined
        }
        ItemSeparatorComponent={() => <View style={{ height: hairline, marginHorizontal: 20, backgroundColor: colors.border }} />}
        renderItem={({ item }) => (
          <TakeRow
            take={item}
            onOpen={() =>
              item.status === "done"
                ? router.push({ pathname: "/take/[id]", params: { id: item.id } })
                : router.push({ pathname: "/processing", params: { id: item.id } })
            }
            onDelete={() => {
              const undo = deleteTake(item.id);
              toast.show({ message: `${item.title} حذف شد`, action: { label: "برگردان", onPress: undo } });
            }}
          />
        )}
        contentContainerStyle={{ ...readable, paddingTop: insets.top + 8, paddingBottom: insets.bottom + BUTTON_AREA + 48 }}
      />
      <View pointerEvents="box-none" style={{ position: "absolute", left: 0, right: 0, bottom: 0 }}>
        <LinearGradient pointerEvents="none" colors={[`${colors.background}00`, colors.background]} style={{ height: 40 }} />
        <View style={{ ...readable, backgroundColor: colors.background, paddingHorizontal: 20, paddingBottom: insets.bottom + 16 }}>
          <BigButton label="برداشت تازه" symbol="mic.fill" tint={brand.clean} onPress={() => router.push("/record")} />
        </View>
      </View>
    </View>
  );
}
