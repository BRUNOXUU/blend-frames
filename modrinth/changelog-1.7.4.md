**Minecraft 1.21 – 1.21.4** (new) and an important fix for **every 1.21.x version**.

- **Fix (1.21 – 1.21.11):** with Camera Reprojection on (the default), the generated frame came out as a copy of the real frame, so motion was not actually smoother. The hand mask assumed the depth convention of 26.x; it now uses the 1.21.x one. Please update.
- First release for Minecraft 1.21, 1.21.1, 1.21.2, 1.21.3 and 1.21.4, with the same features as the other versions: 2x / 1.5x frame generation, camera reprojection, even pacing (GPU timestamps), "Only when needed" mode, F8 toggle, Mod Menu screen and the Sodium Extra frame counter. These versions use the older renderer, so the blend runs as a small OpenGL program of its own.

Sodium 0.6 / 0.7 can't host a settings tab, so on 1.21 – 1.21.10 open the settings from Mod Menu (Mods > Blend Frames > gear) or use F8.

Tested on 1.21, 1.21.1, 1.21.2, 1.21.3, 1.21.4, 1.21.5, 1.21.8, 1.21.10 and 1.21.11 with the full automated client test (pacing, 2x / 1.5x counts, reprojection, generated frames checked against the real ones, Mod Menu, video settings).
