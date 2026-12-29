package com.mosstile.studio.data

enum class ModelSlot(val label: String, val required: Boolean, val description: String) {
    DIFFUSION(
        label = "MOSS-Image DiT (5B)",
        required = true,
        description = "Core 5B diffusion transformer weights (.gguf or .safetensors)"
    ),
    TEXT_ENCODER(
        label = "Qwen3.5-9B Text Encoder",
        required = true,
        description = "Prompt encoder GGUF matching MOSS-Image"
    ),
    VAE(
        label = "FLUX.2 VAE",
        required = true,
        description = "Encodes/decodes image latents (.safetensors)"
    ),
    TOKENIZER(
        label = "Qwen3.5 Tokenizer",
        required = true,
        description = "Required tokenizer.json vocabulary file"
    ),
    LORA(
        label = "Optional LoRA",
        required = false,
        description = "Optional speed/style/edit LoRA (.safetensors)"
    )
}

data class ModelArtifact(
    val id: String,
    val slot: ModelSlot,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeBytes: Long,
    val notes: String
)

data class ModelBundlePreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val minRamGb: Int,
    val recommended: Boolean,
    val artifacts: List<ModelArtifact>
) {
    val totalBytes: Long get() = artifacts.sumOf { it.approxSizeBytes }
}

object ModelCatalog {
    val tokenizer = ModelArtifact(
        id = "moss_tokenizer",
        slot = ModelSlot.TOKENIZER,
        displayName = "Qwen3.5 tokenizer.json",
        fileName = "tokenizer_qwen3.5.json",
        downloadUrl = "https://huggingface.co/OpenMOSS-Team/MOSS-Image-Base/resolve/main/tokenizer/tokenizer.json",
        approxSizeBytes = 19_989_325L,
        notes = "Required vocabulary for Qwen3.5 9B"
    )

    val vaeSmall = ModelArtifact(
        id = "flux2_vae_small",
        slot = ModelSlot.VAE,
        displayName = "FLUX.2 VAE (Mobile Small)",
        fileName = "flux2-vae_small.safetensors",
        downloadUrl = "https://huggingface.co/Comfy-Org/MOSS-Image/resolve/main/vae/flux2-vae_small.safetensors",
        approxSizeBytes = 249_521_340L,
        notes = "Smaller, faster VAE decoder ideal for phones"
    )

    val vaeFull = ModelArtifact(
        id = "flux2_vae_full",
        slot = ModelSlot.VAE,
        displayName = "FLUX.2 VAE (Full)",
        fileName = "flux2-vae.safetensors",
        downloadUrl = "https://huggingface.co/Comfy-Org/MOSS-Image/resolve/main/vae/flux2-vae.safetensors",
        approxSizeBytes = 336_211_292L,
        notes = "Full-precision FLUX.2 autoencoder"
    )

    val ditQ2K = ModelArtifact(
        id = "moss_sft_q2_k",
        slot = ModelSlot.DIFFUSION,
        displayName = "MOSS-Image SFT Q2_K",
        fileName = "MOSS-Image-SFT-Q2_K.gguf",
        downloadUrl = "https://huggingface.co/leejet/MOSS-Image-SFT-GGUF/resolve/main/MOSS-Image-SFT-Q2_K.gguf",
        approxSizeBytes = 2_212_633_440L,
        notes = "Smallest footprint (~2.1 GB)"
    )

    val ditQ4_0 = ModelArtifact(
        id = "moss_sft_q4_0",
        slot = ModelSlot.DIFFUSION,
        displayName = "MOSS-Image SFT Q4_0",
        fileName = "MOSS-Image-SFT-Q4_0.gguf",
        downloadUrl = "https://huggingface.co/leejet/MOSS-Image-SFT-GGUF/resolve/main/MOSS-Image-SFT-Q4_0.gguf",
        approxSizeBytes = 3_327_400_800L,
        notes = "ARM dotprod-accelerated 4-bit (~3.1 GB)"
    )

    val ditQ4K = ModelArtifact(
        id = "moss_sft_q4_k",
        slot = ModelSlot.DIFFUSION,
        displayName = "MOSS-Image SFT Q4_K",
        fileName = "MOSS-Image-SFT-Q4_K.gguf",
        downloadUrl = "https://huggingface.co/leejet/MOSS-Image-SFT-GGUF/resolve/main/MOSS-Image-SFT-Q4_K.gguf",
        approxSizeBytes = 3_327_400_800L,
        notes = "Higher quality K-quant 4-bit (~3.1 GB)"
    )

    val qwenIQ2XXS = ModelArtifact(
        id = "qwen35_iq2_xxs",
        slot = ModelSlot.TEXT_ENCODER,
        displayName = "Qwen3.5-9B UD-IQ2_XXS",
        fileName = "Qwen3.5-9B-UD-IQ2_XXS.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/Qwen3.5-9B-UD-IQ2_XXS.gguf",
        approxSizeBytes = 3_190_613_216L,
        notes = "Ultra-compact 9B text encoder (~3.0 GB)"
    )

    val qwenQ3KS = ModelArtifact(
        id = "qwen35_q3_k_s",
        slot = ModelSlot.TEXT_ENCODER,
        displayName = "Qwen3.5-9B Q3_K_S",
        fileName = "Qwen3.5-9B-Q3_K_S.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/Qwen3.5-9B-Q3_K_S.gguf",
        approxSizeBytes = 4_316_865_760L,
        notes = "Balanced prompt fidelity (~4.0 GB)"
    )

    val qwenQ4KM = ModelArtifact(
        id = "qwen35_q4_k_m",
        slot = ModelSlot.TEXT_ENCODER,
        displayName = "Qwen3.5-9B Q4_K_M",
        fileName = "Qwen3.5-9B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/main/Qwen3.5-9B-Q4_K_M.gguf",
        approxSizeBytes = 5_680_522_464L,
        notes = "Best prompt understanding & text rendering (~5.3 GB)"
    )

    val bundles: List<ModelBundlePreset> = listOf(
        ModelBundlePreset(
            id = "compact",
            title = "Compact Mobile",
            subtitle = "Best for 6–8 GB RAM phones · ~5.3 GB storage",
            minRamGb = 6,
            recommended = false,
            artifacts = listOf(ditQ2K, qwenIQ2XXS, vaeSmall, tokenizer)
        ),
        ModelBundlePreset(
            id = "balanced",
            title = "Balanced Mobile",
            subtitle = "Fast ARM Q4_0 DiT + Q3_K_S encoder · ~7.4 GB storage",
            minRamGb = 8,
            recommended = true,
            artifacts = listOf(ditQ4_0, qwenQ3KS, vaeSmall, tokenizer)
        ),
        ModelBundlePreset(
            id = "high_quality",
            title = "High Quality",
            subtitle = "Best for 12–16 GB RAM flagship phones · ~8.7 GB storage",
            minRamGb = 12,
            recommended = false,
            artifacts = listOf(ditQ4K, qwenQ4KM, vaeFull, tokenizer)
        )
    )

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format("%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format("%.2f GB", gb)
    }
}
