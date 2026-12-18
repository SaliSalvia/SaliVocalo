import { useLocalSearchParams, useRouter } from "expo-router";
import { SymbolView } from "expo-symbols";
import { useEffect, useState } from "react";
import { ScrollView, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { BigButton, ScreenTop } from "@/components/studio/parts";
import { CLEAN_STAGES, MIX_STAGES, type StageInfo } from "@/components/studio/stages";
import { T } from "@/components/studio/T";
import { useToast } from "@/components/ui/Toast";
import { stayAwake } from "@/lib/awake";
import { fa, rowRtl } from "@/lib/fa";
import { success } from "@/lib/haptics";
import { readable } from "@/lib/layout";
import { processTake, type StageView, useProcess } from "@/lib/process";
import { deleteTake, useStore } from "@/lib/store";
import { symbolProps } from "@/lib/symbols";
import { brand, radius, useThemeColors } from "@/lib/theme";

function StageRow({ index, info, view, tint, ink }: { index: number; info: StageInfo; view: StageView; tint: string; ink: string }) {
  const colors = useThemeColors();
  const running = view.state === "running";
  const done = view.state === "done";
  const skipped = view.state === "skipped";
  const fill = done ? 1 : running ? Math.max(0.03, view.progress) : 0;
  return (
    <View style={{ paddingVertical: 12, opacity: view.state === "waiting" || skipped ? 0.55 : 1 }}>
      <View style={{ flexDirection: rowRtl, alignItems: "center", gap: 12 }}>
        <View
          style={{
            width: 28,
            height: 28,
            borderRadius: 14,
            alignItems: "center",
            justifyContent: "center",
            backgroundColor: done || running ? tint : colors.secondary,
          }}
        >
          {done ? (
            <SymbolView {...symbolProps("checkmark")} size={18} tintColor={colors.primaryForeground} />
          ) : (
            <T w="bold" className="text-[13px] leading-[20px]">
              {fa(index)}
            </T>
          )}
        </View>
        <View style={{ flex: 1 }}>
          <T w="medium" numberOfLines={1}>
            {info.name}
          </T>
          <T className="text-[13px] leading-[20px] text-muted-foreground" numberOfLines={1}>
            {skipped ? "بدون بیت لازم نیست" : info.detail}
          </T>
        </View>
        {running ? (
          <T w="medium" className="text-[15px] leading-[24px]" style={{ color: ink, fontVariant: ["tabular-nums"] }}>
            {fa(Math.round(view.progress * 100))}٪
          </T>
        ) : null}
      </View>
      <View
        accessibilityRole="progressbar"
        accessibilityValue={{ min: 0, max: 100, now: Math.round(fill * 100) }}
        style={{ height: 4, borderRadius: 2, marginTop: 8, backgroundColor: colors.muted, flexDirection: rowRtl }}
      >
        <View style={{ width: `${fill * 100}%`, borderRadius: 2, backgroundColor: done ? tint : ink }} />
      </View>
    </View>
  );
}

export default function Processing() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const insets = useSafeAreaInsets();
  const router = useRouter();
  const toast = useToast();
  const process = useProcess();
  const { takes } = useStore();
  const take = takes.find((item) => item.id === id);
  const [started, setStarted] = useState(false);
  const mine = process.takeId === id;

  useEffect(() => {
    stayAwake(true);
    processTake(id).catch(() => {});
    setStarted(true);
    return () => stayAwake(false);
  }, [id]);

  useEffect(() => {
    if (!started || !mine || !process.done) return;
    success();
    router.replace({ pathname: "/take/[id]", params: { id } });
  }, [started, mine, process.done, id, router]);

  const failed = started && mine && process.failed;
  const waiting = (): StageView => ({ state: "waiting", progress: 0 });
  const view = (info: StageInfo) => (mine ? process.stages[info.id] : waiting());

  return (
    <View className="flex-1 bg-background">
      <ScrollView
        contentContainerStyle={{
          ...readable,
          flexGrow: 1,
          paddingTop: insets.top + 8,
          paddingBottom: insets.bottom + 16,
          paddingHorizontal: 20,
        }}
      >
        <ScreenTop title={take?.title ?? "پردازش"} />
        <T className="mt-stack text-[15px] leading-[24px] text-muted-foreground">
          {failed
            ? "پردازش کامل نشد. ضبط شما سر جایش است."
            : "از چند ثانیه تا چند دقیقه، بسته به طول برداشت. می‌توانید برگردید؛ کار ادامه پیدا می‌کند."}
        </T>

        <T w="bold" className="mt-group text-[15px] leading-[24px]" style={{ color: brand.cleanInk }}>
          تصفیهٔ ووکال
        </T>
        <View className="bg-card" style={{ borderRadius: radius.card, paddingHorizontal: 16, marginTop: 8 }}>
          {CLEAN_STAGES.map((info, i) => (
            <StageRow key={info.id} index={i + 1} info={info} view={view(info)} tint={brand.clean} ink={brand.cleanInk} />
          ))}
        </View>

        <T w="bold" className="mt-group text-[15px] leading-[24px]" style={{ color: brand.mixInk }}>
          میکس و مستر
        </T>
        <View className="bg-card" style={{ borderRadius: radius.card, paddingHorizontal: 16, marginTop: 8 }}>
          {MIX_STAGES.map((info, i) => (
            <StageRow key={info.id} index={i + 4} info={info} view={view(info)} tint={brand.mix} ink={brand.mixInk} />
          ))}
        </View>

        {failed ? (
          <View style={{ marginTop: 32, gap: 12 }}>
            <BigButton label="دوباره امتحان کن" symbol="arrow.clockwise" tint={brand.clean} onPress={() => processTake(id).catch(() => {})} />
            <BigButton
              label="حذف برداشت"
              tint="transparent"
              onPress={() => {
                const undo = deleteTake(id);
                toast.show({ message: `${take?.title ?? "برداشت"} حذف شد`, action: { label: "برگردان", onPress: undo } });
                router.replace("/");
              }}
            />
          </View>
        ) : null}
      </ScrollView>
    </View>
  );
}
