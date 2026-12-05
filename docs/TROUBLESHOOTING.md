# Troubleshooting

## Model Fails to Load or Out of Memory
- Use a smaller quantization (`Q4_K_M`) or smaller model (`Gemma 3 1B` or `Gemma 2 2B`).
- Reduce **Context Length** in **Models -> Parameters** from `4096` to `2048` or `1024`.
- Close background apps to free RAM.

## Offline Voice Input Reports Unavailable
- Offline Chat disables network speech fallback by default.
- Download an offline speech language pack in Android System Settings (Languages & Input -> On-device speech recognition), or toggle strict offline speech verification in **Settings -> Voice**.

## File Tools Say "No Authorized Folders"
- Go to **Sidebar -> Agent Tools -> Folders & Integrations -> Authorize Folder** and grant a folder via the Android system picker.
