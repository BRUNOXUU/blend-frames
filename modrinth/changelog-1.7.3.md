**Minecraft 1.21.5** (new) and **1.21.6 – 1.21.8** (update).

- First release for Minecraft 1.21.5, with the same features as the other versions: 2x / 1.5x frame generation, camera reprojection, even pacing (GPU timestamps), "Only when needed" mode, F8 toggle, Mod Menu screen and the Sodium Extra frame counter.
- 1.21.5 – 1.21.8: the blend shader now uses GLSL 150, like vanilla on these versions. These versions create an OpenGL 3.2 context, and stricter drivers (AMD, Intel, Mesa) could refuse the previous shader, which turned the mod off.
- 1.21.5 – 1.21.8: the shader is compiled only after the game has finished loading, and GPU timestamps work on the OpenGL 3.2 context.

Sodium 0.6 / 0.7 can't host a settings tab, so open the settings from Mod Menu (Mods > Blend Frames > gear) or use F8.

Tested on 1.21.5 and 1.21.8 with the full automated client test (pacing, 2x / 1.5x counts, reprojection, keybind, auto mode, Mod Menu).
