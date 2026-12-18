import { useLocalSearchParams, useRouter } from "expo-router";
import { SymbolView } from "expo-symbols";
import { useEffect, useRef, useState } from "react";
import { I18nManager, Pressable, ScrollView, View } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { Bars } from "@/components/studio/Bars";
import { IconButton, ScreenTop, Segmented } from "@/components/studio/parts";
import { T } from "@/components/studio/T";
import { useToast } from "@/components/ui/Toast";
import { engine } from "@/lib/audio/engine";
import type { Decoded, Player } from "@/lib/audio/engine.shared";
import { encodeMp3 } from "@/lib/dsp/mp3";
import { WAVE_BARS } from "@/lib/dsp/pipeline";
import { computePeaks, decodeWav } from "@/lib/dsp/wav";
import { clock, fa, rowLtr, rowRtl } from "@/lib/fa";
import { canShare, readFile, shareFile, writeFile } from "@/lib/files";
import { FILES } from "@/lib/files.shared";
import { tick } from "@/lib/haptics";
import { readable } from "@/lib/layout";
import { deleteTake, updateTake, useStore } from "@/lib/store";
import { symbolProps } from "@/lib/symbols";
import { brand, hairline, radius, useThemeColors } from "@/lib/theme";

type Track = "after" | "before";
const EMPTY = new Array<number>(WAVE_BARS).fill(0.08);

function Reading({ label, value, unit }: { label: string; value: string; unit?: string }) {
  return (
    <View style={{ flex: 1, alignItems: "center" }}>
      <View style={{ flexDirection: rowLtr, alignItems: "baseline", gap: 4 }}>
        <T w="bold" className="text-[22px] leading-[34px]" style={{ fontVariant: ["tabular-nums"] }}>
          {value}
        </T>
        {unit ? <T className="text-[13px] leading-[20px] text-muted-foreground">{unit}</T> : null}
      </View>
      <T className="text-[13px] leading-[20px] text-muted-foreground">{label}</T>
    </View>
  );
}

export default function TakeScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const insets = useSafeAreaInsets();
  const colors = useThemeColors();
  const router = useRouter();
  const toast = useToast();
  const { takes, ready } = useStore();
  const take = takes.find((item) => item.id === id);

  const [state, setState] = useState<"loading" | "ready" | "missing">("loading");
  const [track, setTrack] = useState<Track>("after");
  const [playing, setPlaying] = useState(false);
  const [position, setPosition] = useState(0);
  const [beforePeaks, setBeforePeaks] = useState<number[]>(EMPTY);
  const [mp3Progress, setMp3Progress] = useState<number | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const player = useRef<Player | null>(null);
  const master = useRef<Decoded | null>(null);
  const lag = take?.lag ?? 0;

  useEffect(() => {
    let alive = true;
    (async () => {
      const [masterBytes, rawBytes] = await Promise.all([readFile(id, FILES.master), readFile(id, FILES.raw)]);
      if (!alive) return;
      if (!masterBytes || !rawBytes) return setState("missing");
      const after = decodeWav(masterBytes);
      const raw = decodeWav(rawBytes).channels[0];
      // "Before" starts where the beat starts, so both versions share one timeline.
      const before: Decoded = { sampleRate: after.sampleRate, channels: [raw.subarray(Math.max(0, lag))] };
      master.current = after;
      setBeforePeaks(computePeaks(before.channels, WAVE_BARS));
      if (engine.available) {
        player.current = engine.createPlayer([after, before], () => {
          setPlaying(false);
          setPosition(0);
        });
      }
      setState("ready");
    })().catch(() => alive && setState("missing"));
    return () => {
      alive = false;
      player.current?.dispose();
      player.current = null;
    };
  }, [id, lag]);

  useEffect(() => {
    if (!playing) return;
    const timer = setInterval(() => setPosition(player.current?.position() ?? 0), 100);
    return () => clearInterval(timer);
  }, [playing]);

  if (!take) {
    return (
      <View className="flex-1 bg-background" style={{ paddingTop: insets.top + 8, paddingHorizontal: 20 }}>
        <ScreenTop title="برداشت" />
        {ready ? <T className="mt-group text-muted-foreground">این برداشت دیگر وجود ندارد.</T> : null}
      </View>
    );
  }

  const duration = take.durationSec;
  const isAfter = track === "after";
  const tint = isAfter ? brand.mix : brand.clean;
  const ink = isAfter ? brand.mixInk : brand.cleanInk;
  const peaks = isAfter ? (take.peaks ?? EMPTY) : beforePeaks;
  const index = (which: Track) => (which === "after" ? 0 : 1);

  const toggle = () => {
    const p = player.current;
    if (!p) return;
    tick();
    if (playing) {
      setPosition(p.pause());
      setPlaying(false);
    } else {
      p.play(index(track), position >= duration - 0.1 ? 0 : position);
      setPlaying(true);
    }
  };

  const switchTo = (next: Track) => {
    setTrack(next);
    const p = player.current;
    if (p && playing) p.play(index(next), p.position());
  };

  const seek = (fraction: number) => {
    const at = fraction * duration;
    setPosition(at);
    if (playing) player.current?.play(index(track), at);
  };

  const share = async (kind: "wav" | "mp3") => {
    setNote(null);
    try {
      if (kind === "mp3" && !take.hasMp3) {
        if (!master.current) return;
        setMp3Progress(0);
        const bytes = await encodeMp3(master.current.channels, master.current.sampleRate, 320, setMp3Progress);
        await writeFile(id, FILES.mp3, bytes);
        updateTake(id, { hasMp3: true });
        setMp3Progress(null);
      }
      if (kind === "wav") await shareFile(id, FILES.master, `${take.title}.wav`, "audio/wav");
      else await shareFile(id, FILES.mp3, `${take.title}.mp3`, "audio/mpeg");
    } catch {
      setMp3Progress(null);
      setNote("فایل آماده نشد. دوباره امتحان کنید.");
    }
  };

  const remove = () => {
    player.current?.pause();
    const undo = deleteTake(id);
    toast.show({ message: `${take.title} حذف شد`, action: { label: "برگردان", onPress: undo } });
    router.replace("/");
  };

  const exporting = mp3Progress !== null;
  const exportDisabled = state !== "ready" || exporting || !canShare;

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
        <ScreenTop title={take.title} trailing={<IconButton symbol="trash" label="حذف برداشت" onPress={remove} tint={colors.mutedForeground} />} />

        <View style={{ marginTop: 32 }}>
          <Segmented
            label="نسخه"
            tint={tint}
            value={track}
            onChange={switchTo}
            options={[
              { label: "بعد", value: "after" },
              { label: "قبل", value: "before" },
            ]}
          />
        </View>

        <View style={{ marginTop: 32 }}>
          <Bars
            peaks={state === "loading" && !isAfter ? EMPTY : peaks}
            height={132}
            gap={2}
            color={ink}
            restColor={colors.secondary}
            progress={duration > 0 ? position / duration : 0}
            onSeek={state === "ready" ? seek : undefined}
            accessibilityLabel="موج صدا؛ برای رفتن به یک لحظه لمس کنید"
          />
          <View style={{ flexDirection: rowLtr, justifyContent: "space-between", marginTop: 8 }}>
            <T className="text-[13px] leading-[20px] text-muted-foreground" style={{ fontVariant: ["tabular-nums"] }}>
              {clock(position)}
            </T>
            <T className="text-[13px] leading-[20px] text-muted-foreground" style={{ fontVariant: ["tabular-nums"] }}>
              {clock(duration)}
            </T>
          </View>
        </View>

        <View style={{ alignItems: "center", marginTop: 12 }}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={playing ? "توقف" : "پخش"}
            accessibilityState={{ disabled: state !== "ready" || !engine.available }}
            disabled={state !== "ready" || !engine.available}
            onPress={toggle}
            className="items-center justify-center active:opacity-80"
            style={{ width: 84, height: 84, borderRadius: 42, backgroundColor: state === "ready" ? tint : colors.secondary }}
          >
            <SymbolView {...symbolProps(playing ? "pause.fill" : "play.fill")} size={40} tintColor={colors.primaryForeground} />
          </Pressable>
          <T className="mt-item text-center text-[15px] leading-[24px] text-muted-foreground">
            {state === "missing"
              ? "فایل‌های این برداشت پیدا نشد."
              : !engine.available
                ? "پخش در این نسخهٔ نصب‌شده نیست. برنامه را به‌روز کنید."
                : isAfter
                  ? take.beatName
                    ? "صدای تمیز، میکس‌شده با بیت اصلی و مسترشده"
                    : "صدای تمیز و مسترشده"
                  : "همان چیزی که میکروفون ضبط کرد"}
          </T>
        </View>

        <View
          className="bg-card"
          style={{ flexDirection: rowRtl, borderRadius: radius.card, paddingVertical: 16, marginTop: 32 }}
        >
          <Reading label="بلندی" value={take.lufs != null && Number.isFinite(take.lufs) ? fa(take.lufs.toFixed(1)) : "—"} unit="LUFS" />
          <View style={{ width: hairline, backgroundColor: colors.border }} />
          <Reading
            label="قلهٔ واقعی"
            value={take.truePeakDb != null && Number.isFinite(take.truePeakDb) ? fa(take.truePeakDb.toFixed(1)) : "—"}
            unit="dBTP"
          />
        </View>

        <T w="bold" className="mb-item mt-group text-[22px] leading-[34px]">
          خروجی
        </T>
        <View style={{ flexDirection: rowRtl, gap: 12 }}>
          {(
            [
              { kind: "wav", title: "WAV", detail: "۲۴ بیت · بدون افت" },
              { kind: "mp3", title: "MP3", detail: exporting ? `در حال ساخت ${fa(Math.round((mp3Progress ?? 0) * 100))}٪` : "۳۲۰ کیلوبیت · سبک" },
            ] as const
          ).map((item) => (
            <Pressable
              key={item.kind}
              accessibilityRole="button"
              accessibilityLabel={`اشتراک‌گذاری ${item.title}`}
              accessibilityState={{ disabled: exportDisabled }}
              disabled={exportDisabled}
              onPress={() => share(item.kind)}
              className="flex-1 bg-card active:opacity-80"
              style={{ borderRadius: radius.card, padding: 16, minHeight: 96, opacity: exportDisabled ? 0.6 : 1 }}
            >
              <View style={{ flexDirection: rowRtl, alignItems: "center", justifyContent: "space-between" }}>
                <View style={{ alignItems: I18nManager.isRTL ? "flex-start" : "flex-end" }}>
                  <T w="bold" className="text-[22px] leading-[34px]">
                    {item.title}
                  </T>
                </View>
                <SymbolView {...symbolProps("square.and.arrow.up")} size={24} tintColor={brand.mixInk} />
              </View>
              <T className="text-[13px] leading-[20px] text-muted-foreground">{item.detail}</T>
            </Pressable>
          ))}
        </View>
        {!canShare ? (
          <T className="mt-item text-[13px] leading-[20px] text-muted-foreground">
            اشتراک‌گذاری در این نسخهٔ نصب‌شده نیست. برنامه را به‌روز کنید.
          </T>
        ) : null}
        {note ? (
          <T className="mt-item text-[15px] leading-[24px]" style={{ color: colors.destructive }}>
            {note}
          </T>
        ) : null}

        <Pressable
          accessibilityRole="button"
          onPress={() => {
            player.current?.pause();
            router.replace({ pathname: "/processing", params: { id } });
          }}
          className="mt-group items-center justify-center active:opacity-80"
          style={{ minHeight: 44 }}
        >
          <T w="medium" className="text-[15px] leading-[24px]" style={{ color: brand.cleanInk }}>
            پردازش دوباره با تنظیمات فعلی
          </T>
        </Pressable>
      </ScrollView>
    </View>
  );
}
