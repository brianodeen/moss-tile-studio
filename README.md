# MossTile Studio (Android)

On-device **MOSS-Image** (OpenMOSS 5B DiT + Qwen3.5 9B + FLUX.2 VAE) AI image generator for Android phones, featuring a **two-stage small-first + seamless tiled diffusion upscaler**.

## How It Works

1. **Stage 1 — Fast Small Base Draft**: Generates a quick, memory-friendly base image (e.g., `512×512`, `384×384`, `512×768`) completely offline on your phone using `stable-diffusion.cpp` compiled natively for `arm64-v8a` (ARMv8.2-A NEON + FP16 + dotprod).
2. **Stage 2 — Seamless Tiled Upscaling**:
   - Pre-upscales the draft image (or any imported gallery photo) to `1.5×`, `2×`, `3×`, or `4×` using a crisp 2-pass **Lanczos-3** resampler (aligned to multiples of 16).
   - Plans a minimal overlapping tile grid (`384×384`, `512×512`, or `640×640` tiles with `32–128 px` overlap).
   - Runs **MOSS-Image `img2img`** on each tile while keeping the Qwen3.5 text prompt embeddings cached in `sd_ctx_t` (`conditioning_cache_size`) so the 9B text encoder does **not** re-run per tile.
   - Blends overlapping interior borders with 2D **raised-cosine (Hann) feather masks** while preserving crisp exterior borders, showing live tile-by-tile progress and an interactive **Before / After split slider**.

## Model Files (Downloaded In-App or Imported Locally)

Open the **Models** tab to download one of the verified Hugging Face GGUF bundles (resumable HTTP Range downloads) or import files from device storage:

- **Compact Mobile (~5.3 GB, 6–8 GB RAM phones)**:
  - `MOSS-Image-SFT-Q2_K.gguf`
  - `Qwen3.5-9B-UD-IQ2_XXS.gguf`
  - `flux2-vae_small.safetensors`
  - `tokenizer.json`
- **Balanced Mobile (~7.4 GB, 8–12 GB RAM phones, Recommended)**:
  - `MOSS-Image-SFT-Q4_0.gguf`
  - `Qwen3.5-9B-Q3_K_S.gguf`
  - `flux2-vae_small.safetensors`
  - `tokenizer.json`
- **High Quality (~8.7 GB, 12–16 GB RAM flagship phones)**:
  - `MOSS-Image-SFT-Q4_K.gguf`
  - `Qwen3.5-9B-Q4_K_M.gguf`
  - `flux2-vae.safetensors`
  - `tokenizer.json`

## Building & Installing

Clone with the `stable-diffusion.cpp` + `ggml` submodules:

```bash
git clone --recursive https://github.com/brianodeen/moss-tile-studio.git
cd moss-tile-studio
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
