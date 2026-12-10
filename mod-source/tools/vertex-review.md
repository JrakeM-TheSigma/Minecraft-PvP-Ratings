# Vertex sword replay review

Use Java 25 with the original Vertex beta and Gson JARs to export one completed sword-and-armor replay. In PowerShell, pass the paths to your own files.

```powershell
java --class-path 'vertex.jar;gson.jar' tools/ExportVertexSword.java fight.vpr 'config/ai-chess-ratings/vertex-sword-insights.json'
```

The output belongs under the Minecraft instance's config folder. Run `/chessreview` in game to rank up to three distinct corrections. The existing Qwen reviewer no longer runs. The Vertex model prioritizes detected corrections from the replay and supplies no chess-style severity. The model and license are from Vertex 1.0.0-beta.1 by Diffract.
