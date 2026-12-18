import { useRouter } from "expo-router";
import { SymbolView } from "expo-symbols";
import { useEffect, useRef, useState } from "react";
import { ActivityIndicator, Linking, Platform, Pressable, ScrollView, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Bars } from "@/components/studio/Bars";
import { BigButton, ScreenTop } from "@/components/studio/parts";
import { T } from "@/components/studio/T";
import { engine } from "@/lib/audio/engine";
import { type Decoded, SAMPLE_RATE, type TakeSession } from "@/lib/audio/engine.shared";
import { stayAwake } from "@/lib/awake";
import { encodeWav24 } from "@/lib/dsp/wav";
import { clock, rowRtl } from "@/lib/fa";
import { canPick, pickAudio, writeFile } from "@/lib/files";
import { FILES } from "@/lib/files.shared";
import { impact, tick } from "@/lib/haptics";
import { readable } from "@/lib/layout";
import { handOver } from "@/lib/process";
import { addTake, getSettings, newTakeId } from "@/lib/store";
import { symbolProps } from "@/lib/symbols";
import { brand, radius, useThemeColors } from "@/lib/theme";

type Phase = "idle" | "primer" | "starting" | "recording" | "saving" | "denied";
const METER_BARS = 48;
const MIN_SECONDS = 1;

interface Beat {
  name: string;
  bytes: Uint8Array;
  decoded: Decoded;
}

export default function Record() {
  const insets = useSafeAreaInsets();
  const colors = useThemeColors();
  const router = useRouter();
  const [phase, setPhase] = useState<Phase>("idle");
  const [beat, setBeat] = useState<Beat | null>(null);
  const [beatBusy, setBeatBusy] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  const [levels, setLevels] = useState<number[]>(() => new Array(METER_BARS).fill(0));
  const [elapsed, setElapsed] = useState(0);
  const session = useRef<TakeSession | null>(null);
  const startedAt = useRef(0);

  useEffect(
    () => () => {
      // Leaving mid-take stops the microphone; a take is kept only when it is stopped on purpose.
      session.current?.stop().catch(() => {});
      session.current = null;
      stayAwake(false);
    },
    [],
  );

  const chooseBeat = async () => {
    setNote(null);
    setBeatBusy(true);
    try {
      const picked = await pickAudio();
      if (picked) setBeat({ ...picked, decoded: await engine.decode(picked.bytes) });
    } catch {
      setNote("این فایل باز نشد. یک فایل mp3، wav، m4a یا ogg دیگر انتخاب کنید.");
    } finally {
      setBeatBusy(false);
    }
  };

  const begin = async () => {
    setNote(null);
    setPhase("starting");
    try {
      stayAwake(true);
      setLevels(new Array(METER_BARS).fill(0));
      setElapsed(0);
      session.current = await engine.startTake({
        beat: beat?.decoded,
        monitorGain: getSettings().monitorGain,
        onLevel: (level) => {
          setLevels((old) => [...old.slice(1), level]);
          setElapsed((Date.now() - startedAt.current) / 1000);
        },
      });
      startedAt.current = Date.now();
      impact();
      setPhase("recording");
    } catch {
      stayAwake(false);
      setPhase("idle");
      setNote("ضبط شروع نشد. دوباره امتحان کنید.");
    }
  };

  const onRecord = async () => {
    const permission = await engine.micPermission();
    if (permission === "granted") return begin();
    if (permission === "denied" && Platform.OS !== "web") return setPhase("denied");
    setPhase("primer");
  };

  const onContinue = async () => {
    if (await engine.requestMic()) begin();
    else setPhase("denied");
  };

  const onStop = async () => {
    const active = session.current;
    if (!active) return;
    session.current = null;
    tick();
    setPhase("saving");
    try {
      const result = await active.stop();
      stayAwake(false);
      if (result.vocal.length < SAMPLE_RATE * MIN_SECONDS) {
        setPhase("idle");
        setNote("برداشت خیلی کوتاه بود. دوباره ضبط کنید.");
        return;
      }
      const id = newTakeId();
      await writeFile(id, FILES.raw, encodeWav24([result.vocal], SAMPLE_RATE));
      if (beat) await writeFile(id, FILES.beat, beat.bytes);
      addTake({
        id,
        createdAt: Date.now(),
        status: "recorded",
        durationSec: result.vocal.length / SAMPLE_RATE,
        beatName: beat?.name,
        expectedLag: result.beatStart,
      });
      handOver(id, result.vocal, beat?.decoded);
      router.replace({ pathname: "/processing", params: { id } });
    } catch {
      stayAwake(false);
      setPhase("idle");
      setNote("برداشت ذخیره نشد. دوباره ضبط کنید.");
    }
  };

  const recording = phase === "recording";
  const busy = phase === "starting" || phase === "saving";
  const locked = recording || busy;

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
        <ScreenTop title="برداشت تازه" />

        <View
          className="bg-card"
          style={{ marginTop: 32, borderRadius: radius.card, padding: 16, opacity: locked ? 0.6 : 1 }}
        >
          <View style={{ flexDirection: rowRtl, alignItems: "center", gap: 12 }}>
            <SymbolView {...symbolProps("music.note")} size={24} tintColor={brand.mixInk} />
            <View style={{ flex: 1 }}>
              <T w="medium" numberOfLines={1}>
                {beat ? beat.name : "بدون بیت"}
              </T>
              <T className="text-[13px] leading-[20px] text-muted-foreground">
                {beat ? `${clock(beat.decoded.channels[0].length / beat.decoded.sampleRate)} · آمادهٔ پخش` : "فقط صدای شما ضبط و تمیز می‌شود"}
              </T>
            </View>
            {beatBusy ? <ActivityIndicator color={colors.foreground} /> : null}
          </View>
          <View style={{ flexDirection: rowRtl, gap: 8, marginTop: 12 }}>
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ disabled: locked || beatBusy || !canPick }}
              disabled={locked || beatBusy || !canPick}
              onPress={chooseBeat}
              className="flex-1 items-center justify-center bg-secondary active:opacity-80"
              style={{ minHeight: 44, borderRadius: radius.control }}
            >
              <T w="medium" className="text-[15px] leading-[24px]">
                {beat ? "بیت دیگر" : "انتخاب بیت"}
              </T>
            </Pressable>
            {beat ? (
              <Pressable
                accessibilityRole="button"
                disabled={locked}
                onPress={() => setBeat(null)}
                className="items-center justify-center bg-secondary active:opacity-80"
                style={{ minHeight: 44, borderRadius: radius.control, paddingHorizontal: 16 }}
              >
                <T w="medium" className="text-[15px] leading-[24px] text-muted-foreground">
                  برداشتن
                </T>
              </Pressable>
            ) : null}
          </View>
          <T className="mt-item text-[13px] leading-[20px] text-muted-foreground">
            {canPick
              ? "بیت با صدای کم از بلندگوی گوشی پخش می‌شود. هدفون لازم نیست؛ نشتی آن بعداً حذف می‌شود."
              : "انتخاب فایل در این نسخهٔ نصب‌شده نیست. برنامه را به‌روز کنید."}
          </T>
        </View>

        <View style={{ flex: 1, justifyContent: "center", paddingVertical: 32 }}>
          <T
            w="bold"
            className="text-center text-[56px] leading-[72px]"
            style={{ fontVariant: ["tabular-nums"], color: recording ? colors.foreground : colors.mutedForeground }}
          >
            {clock(elapsed)}
          </T>
          <View style={{ marginTop: 16 }}>
            <Bars
              peaks={levels}
              height={96}
              gap={3}
              color={recording ? brand.cleanInk : colors.secondary}
              accessibilityLabel="سطح صدای ورودی"
            />
          </View>
          <T className="mt-item text-center text-[15px] leading-[24px] text-muted-foreground">
            {recording
              ? "در حال ضبط"
              : phase === "saving"
                ? "در حال ذخیرهٔ برداشت"
                : phase === "starting"
                  ? "در حال آماده‌سازی میکروفون"
                  : "اول یکی‌دو ثانیه ساکت بمانید تا نویز اتاق شناخته شود."}
          </T>
        </View>

        {note ? (
          <T className="mb-item text-center text-[15px] leading-[24px]" style={{ color: colors.destructive }}>
            {note}
          </T>
        ) : null}

        {!engine.available ? (
          <View className="bg-card" style={{ borderRadius: radius.card, padding: 16 }}>
            <T w="medium">ضبط در این نسخهٔ نصب‌شده نیست</T>
            <T className="text-[15px] leading-[24px] text-muted-foreground">
              موتور صدا به برنامه اضافه شده است. برنامه را به‌روز کنید تا ضبط فعال شود.
            </T>
          </View>
        ) : phase === "primer" ? (
          <View className="bg-card" style={{ borderRadius: radius.card, padding: 16, gap: 12 }}>
            <View style={{ flexDirection: rowRtl, alignItems: "center", gap: 12 }}>
              <SymbolView {...symbolProps("mic.fill")} size={24} tintColor={brand.cleanInk} />
              <T w="medium" className="flex-1">
                دسترسی به میکروفون
              </T>
            </View>
            <T className="text-[15px] leading-[24px] text-muted-foreground">
              برای ضبط برداشت به میکروفون نیاز است. صدا فقط روی همین گوشی می‌ماند.
            </T>
            <BigButton label="ادامه" tint={brand.clean} onPress={onContinue} />
          </View>
        ) : phase === "denied" ? (
          <View className="bg-card" style={{ borderRadius: radius.card, padding: 16, gap: 12 }}>
            <T w="medium">میکروفون بسته است</T>
            <T className="text-[15px] leading-[24px] text-muted-foreground">
              بدون میکروفون نمی‌شود ضبط کرد. آن را از تنظیمات گوشی برای SalviaVocalo باز کنید.
            </T>
            <BigButton label="باز کردن تنظیمات" tint={brand.clean} onPress={() => Linking.openSettings().catch(() => {})} />
          </View>
        ) : recording ? (
          <BigButton label="پایان و پردازش" symbol="stop.fill" tint={brand.mix} onPress={onStop} />
        ) : (
          <BigButton label="شروع ضبط" symbol="mic.fill" tint={brand.clean} disabled={busy || beatBusy} onPress={onRecord} />
        )}
      </ScrollView>
    </View>
  );
}
