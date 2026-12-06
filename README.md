# Minecraft PvP Ratings

An experimental Minecraft Java PvP decision reviewer inspired by chess game review. The companion Fabric mod uses local gameplay telemetry and a locally running Qwen2.5-0.5B-Instruct model rather than screenshots.

## Review approach

- Evaluate only the local player's decisions using observed combat and player-state events.
- Consider preparation, attack timing, combos, positioning, recovery, resource management and survival, not just damage trades.
- Keep unknown opponent health and damage unknown. Do not expose exact opponent health.
- Use ten ratings: Brilliant, Great, Best, Excellent, Good, Book, Inaccuracy, Mistake, Blunder and Miss. Abstain when evidence is insufficient.
- Distinguish minor, significant and severe avoidable errors. Blunders can precede death or be survived.
- Provide short English explanations. No rule-based rating fallback is intended.

## Repository guide

| Section | Purpose |
| --- | --- |
| [Knowledge](knowledge/) | Minecraft mechanics, PvP tactics, examples and severity criteria |
| [Default instructions](default-instructions.md) | Reviewer behavior |
| [Optional profiles](personal/) | Mode preferences, custom rules and review preferences |
| [Resource packs](resourcepacks/) | Rating icons |
| [Integration](INTEGRATION.md) | Telemetry and knowledge integration guidance |
| [Manifest](manifest.json) | Knowledge index and version |

## Status

This repository supplies reference knowledge, not trained weights or a complete mod distribution. The companion mod targets Fabric 1.21.11. The rubric describes intended behavior; detection, retrieval and output validation remain experimental. Examples are illustrative, not replay-validated ground truth. Profiles are optional and current clients may not load them.
