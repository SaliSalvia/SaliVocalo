/**
 * Optional quality packs. Each replaces a built-in stage with a neural model once installed.
 *
 * `modelUrl` is left empty on purpose: fill it with the exact file address from the project's own releases
 * after checking it there. A pack with no address, or in a build without a model runtime, shows as unavailable.
 */
export interface Pack {
  id: "denoiser" | "separator";
  title: string;
  description: string;
  source: string;
  modelUrl: string;
}

export const PACKS: Pack[] = [
  {
    id: "denoiser",
    title: "نویزگیر عصبی",
    description: "جای مرحلهٔ ۳ را می‌گیرد و نویز و طنین را با مدل DeepFilterNet کم می‌کند.",
    source: "Rikorose/DeepFilterNet · MIT",
    modelUrl: "",
  },
  {
    id: "separator",
    title: "جداساز صدای عصبی",
    description: "مرحله‌های ۲ و ۳ را با یک مدل جداسازی ووکال از خانوادهٔ MDX-Net تقویت می‌کند.",
    source: "MDX-Net / UVR · متن‌باز",
    modelUrl: "",
  },
];

/** True once this build can run neural models on the device. */
export const NEURAL_RUNTIME_AVAILABLE = false;
