# Personal customizations
Load a selected profile alongside the default instructions and relevant knowledge. Profiles are opt-in and may customize camera interpretation and evaluation priorities, but must not override evidence requirements or invent mechanics. JrakeM/profile.json is the repository owner's personal profile. No profile is automatically applied to other users. The mod must explicitly load it.

## Create your own profile
Recommended: ask an AI assistant to interview you and generate a JSON profile using the existing profile as a template. If you understand JSON and the integration, you can create or edit it yourself. Review the generated profile before use; do not include secrets or private information in this public repository.

### Setup questionnaire
- What PvP modes do you prefer, in order?
- What Minecraft edition/version and server or kit rules do you use?
- Do you use any custom mods, camera mods, resource packs, HUD overlays or shaders? Describe how they change what screenshots show, especially your own character, camera perspective, visibility, animations and HUD.
- What tactics, weapons and resource trades should the reviewer prioritize?
- What should the AI avoid misinterpreting?

Ask follow-up questions when necessary. Summarize the answers back to the user for confirmation, then generate a profile with preferred modes, camera/visual interpretation, evaluation priorities and known version/server constraints. Leave unknowns null; do not guess. Save as personal/<your-name>/profile.json and explicitly configure the mod to load it. Personal preferences never override evidence requirements.

### Copyable AI prompt
Help me create a personal Minecraft PvP rating AI profile using this repository's existing profile as a template. Ask me about my preferred PvP modes, Minecraft version, server rules, playstyle, and whether I use custom mods or visual changes that could confuse screenshot analysis. Summarize my answers for confirmation before generating valid JSON. Do not invent missing details.
