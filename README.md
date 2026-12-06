# Minecraft PvP Ratings

A work-in-progress Minecraft PvP review project inspired by chess game review. The goal is to use a local AI to evaluate player decisions, explain tactical advantages and identify opportunities for improvement.

## Features of the knowledge base

- Chess-style ratings from Brilliant to Blunder, plus Unrated when evidence is insufficient.
- Local-player perspective and opponent reaction analysis.
- Resource pressure, including forced totem pops, defensive potions and retreats.
- Combat-mode-specific guidance and optional personal profiles for custom camera mods.

## Explore the repository

| Section | Description |
| --- | --- |
| [Knowledge](knowledge/) | Combat mechanics, modes, rating criteria, examples and visual interpretation |
| [Default instructions](default-instructions.md) | Core AI reviewer behavior |
| [Personal profiles](personal/) | Optional player-specific preferences and visual modifications |
| [Resource packs](resourcepacks/) | Rating icon resource packs |
| [Integration](INTEGRATION.md) | Technical reference for mod developers |
| [Manifest](manifest.json) | Knowledge base index and version |

## Minecraft fundamentals

The [Minecraft knowledge modules](knowledge/minecraft/) cover game fundamentals, player state, items, combat and effects. Factual regression cases document expected interpretations. These are draft reference facts, not trained weights or executed tests.

## PvP tactical knowledge

The [PvP modules](knowledge/pvp/) cover combos, critical timing, attribute swapping, weapon-specific techniques, health and saturation management, aggression versus retreat, and contextual rating scenarios. Ratings depend on evidence and server rules rather than fixed action labels.

## Project status

The repository currently provides a starter knowledge base, not trained model weights or a complete downloadable mod. Ratings are experimental and mechanics require version-specific validation. Screenshot-only analysis has limitations; game telemetry can improve reliability.
