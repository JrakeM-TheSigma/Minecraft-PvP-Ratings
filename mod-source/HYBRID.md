# Hybrid review (experimental)
Run a CUDA-enabled llama.cpp server separately on Windows, with a small instruction GGUF (for example Qwen2.5-0.5B-Instruct Q4_K_M). Use the CUDA build matching your driver and its required DLLs. Example PowerShell command from the runtime directory:

```powershell
.\llama-server.exe -m "C:\models\model.gguf" --host 127.0.0.1 --port 8089 -ngl 99 -c 2048 -np 1
```

Check server output for actual GPU offload. The mod does not install this runtime or model automatically. It uses a loopback-only endpoint, fetches the public compact GitHub knowledge prompt at startup and caches it locally. If inference is unavailable, invalid or late, the conservative fallback runs. No screenshot or full session archive. A 1.5 second client deadline is not a guarantee of model speed or server-side cancellation. Only correlated attack/hurt events currently trigger candidates. Build with gradlew.bat build.

Version 1.0.10: distinct consumed candidates display even when their rating and explanation match. Ambiguous or partially charged attack/hurt correlations display Unrated rather than disappearing. Each displayed review is logged. No new hit detection or GPU installation is included.

## 1.0.12 experimental automatic setup
Windows setup now runs in a background worker, downloads Qwen 0.5B and a llama.cpp release runtime, attempts CUDA then CPU, and starts a managed loopback server. No manual server is required by design. Setup errors appear in the HUD and launcher log. Runtime log: config/ai-chess-ratings/managed-ai/server.log. AI and fallback reviews are labeled. Existing compact GitHub cache and 60-second timers remain. Full database/profile loading and offline runtime startup are not implemented. Release asset names and Windows startup need live verification; model download is not hash-pinned.

## 1.0.16 final
The supplied rating pack is bundled and copied into the instance resourcepacks directory on first successful setup. Existing selections are retained. Later launches respect manual changes. The HUD uses pack textures with symbol fallback. The GitHub manifest and knowledge JSON files are cached locally; matching fact/concept/evaluation entries are selected by keyword within a 600-character budget. This is not full semantic retrieval or a validated tactical engine. The model and Vulkan setup are unchanged.

## 1.0.18
AI-only review; no rule-based rating fallback. Tick sampling includes local swing, damage, recovery, absorption, food and item-use/effect changes. Event-driven review windows are spaced at least 1.5 seconds apart except death, with four queued windows and a 15-second expiry. Item use is not confirmed consumption. Retrieval has separate positive, negative and general keyword budgets. No replay recording. Full build and gameplay validation pending.
