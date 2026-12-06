# AI PvP Ratings

A client-side Fabric mod for Minecraft 1.21.11 that watches the rendered game locally and creates custom rating cards.

## Visual reviews

The mod samples the Minecraft framebuffer at up to 5 frames per second while the local model is idle. It reviews pairs of consecutive frames to give the model limited before/after context. The prompt defines the first-person camera player as "you" and other visible players as opponents; ratings should describe only the camera player's actions. Explanations are kept short. Very short or unusable reviews are rejected, and identical rating cards are not repeatedly stacked. Frames are not captured while inference is running, so reviews can lag behind gameplay by tens of seconds or longer on CPU. Win/loss cards are shown only when the model also names visible result wording in its explanation. Cards contain only the icon, label, and explanation—no player name or hit-count statistics.

Screenshots are processed in memory and are never uploaded. To explicitly save the latest completed frame pair with your correction, use `/aichessfeedback <rating|none> <reason>`, for example `/aichessfeedback Mistake I chased too far and lost the combo`. Accepted ratings are Blunder, Miss, Mistake, Inaccuracy, Book, Good, Excellent, Best, Great, Brilliant, or none. Each command creates one ZIP under `config\ai-chess-ratings\feedback`, containing two JPEG frames and a `feedback.json` label. No examples are saved during normal play, and saving examples does not train the model automatically. The local llama.cpp server binds to `127.0.0.1`. Frames are analyzed asynchronously, and new captures are skipped while the model is busy. This is local, approximate visual review—not frame-accurate or guaranteed real-time analysis.

The model is SmolVLM2-2.2B-Instruct, a general vision-language model rather than one fine-tuned for Minecraft PvP. It may misread combat or win screens; victory detection requires a clear visible result. The chess-style labels and icons are original adaptations, not official chess or Minecraft ratings/assets.

## Automatic local setup

On first client launch, the mod downloads the Windows x64 CPU runtime and model files (about 1.7 GB total), verifies their SHA-256 hashes, and stores them in Fabric's `config\ai-chess-ratings` folder. It uses at most three CPU threads for inference. An internet connection is needed once for setup; afterward, inference runs offline. No API key or paid AI service is used.

This version's bundled vision runtime currently supports Windows x64. Minecraft 1.21.11, Java 21, and Fabric Loader are still required. Fabric API is bundled in the mod jar.

## Build

```text
gradlew.bat build
```

The mod jar is created in `build\libs`.

Model: [SmolVLM2-2.2B-Instruct-GGUF](https://huggingface.co/ggml-org/SmolVLM2-2.2B-Instruct-GGUF) (Apache-2.0). Runtime: [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT).
