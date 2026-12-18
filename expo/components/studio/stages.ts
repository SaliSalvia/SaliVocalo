import type { StageId } from "@/lib/dsp/pipeline";

export interface StageInfo {
  id: StageId;
  name: string;
  detail: string;
}

/** The signal chain, in order. The first three clean the vocal, the last four mix and master. */
export const CLEAN_STAGES: StageInfo[] = [
  { id: "align", name: "هم‌ترازی و جبران تأخیر", detail: "بیت و صدا روی یک خط زمان" },
  { id: "leak", name: "حذف نشتی بیت", detail: "بیتِ بلندگو از ضبط بیرون می‌رود" },
  { id: "denoise", name: "حذف نویز و طنین اتاق", detail: "نویز زمینه و پژواک کم می‌شود" },
];

export const MIX_STAGES: StageInfo[] = [
  { id: "chain", name: "زنجیرهٔ ووکال استودیویی", detail: "فیلتر، دی‌اسر، کمپرسور، شفافیت" },
  { id: "mix", name: "میکس با بیت", detail: "صدای تمیز روی بیت اصلی" },
  { id: "master", name: "مسترینگ", detail: "بلندی استاندارد و مهار قله‌ها" },
  { id: "export", name: "خروجی", detail: "فایل WAV بیست‌وچهار بیتی" },
];
