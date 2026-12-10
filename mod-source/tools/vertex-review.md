# Vertex fight review

The Fabric 1.21.11 mod records nearby player fights automatically after joining. Use `/vertex record` for status, `/vertex record off` to stop, and `/vertex record on` to resume. The recorder saves completed fights locally to `vertex-replays`. Use `/vertex review` to revisit the most recent recording. Sword-and-armor fights with empty offhands are supported by the pretrained review model.

The recorder and analysis core are adapted from Vertex 1.0.0-beta.1 by Diffract under the bundled MIT license. This port includes fight capture, replay files, and chat review. It does not include Vertex's separate 3D replay viewer.

The older `/chessreview` command can still read a previously exported sword insight file.
