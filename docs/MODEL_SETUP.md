# Model Setup (Local Gemma GGUF)

Offline Chat does not bundle model weights inside the APK. All LLM reasoning runs locally on your phone via `llama.cpp` (`Llamatik`), even when optional online web tools are enabled.

## Recommended Gemma Models

| Model | Quantization | Approx. File Size | Recommended Device RAM |
|---|---|---|---|
| Gemma 3 1B-it | Q4_K_M | ~0.8 GB | 4 GB+ RAM |
| Gemma 2 2B-it | Q4_K_M | ~1.7 GB | 6 GB+ RAM |
| Gemma 4 E2B-it | Q4_K_M | ~1.9 GB | 6–8 GB+ RAM |
| Gemma 3 4B-it | Q4_K_M | ~2.6 GB | 8 GB+ RAM |

## How to Import

1. Download an authorized Gemma `.gguf` file on a computer or browser and save it to your phone's `Downloads` folder.
2. Open **Offline Chat** -> Sidebar -> **Models** -> **Import GGUF Model**.
3. Pick the `.gguf` file via Android's system file picker.
4. `GgufInspector` inspects the binary GGUF v1–v4 header for architecture (`gemma`, `gemma2`, `gemma3`, `gemma4`, or compatible GGUF models), quantization, max context length, vision metadata, and available device RAM.
5. Tap **Load Model** to initialize `llama.cpp` locally.

## Note on Images

Text-only Gemma GGUF models cannot inspect raw image pixels. `GgufInspector` checks GGUF metadata for vision capabilities (`clip.vision.*`) and warns when an image is attached to a text-only model.
