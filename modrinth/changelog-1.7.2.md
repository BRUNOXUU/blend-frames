Performance and stability update.

**Fixed**
- Crash on Vulkan with Vitrail, Voxy or VIRIS ("Close the existing render pass before presenting"). When another mod still has a render pass open, the generated frame now waits for the next safe point instead of presenting, so no frame is dropped.

**Faster** (measured with a heavy BSL shader pack at low, medium and normal frame rates)
- Low and medium FPS (20 / 30 / 60): no measurable cost. Real FPS and 1% lows stay the same as without the mod, with twice the frames on screen.
- Fewer stutters when the GPU is maxed out (OpenGL): 2x 1% lows went from about 50 to about 70 at ~110 FPS, and 1.5x is now on par with the mod turned off.
- New automatic GPU guard: if the GPU can't keep up with 2x, the mod uses the 1.5x rhythm for a few seconds and then tries 2x again (only with VSync off).
- Shader parameters now use per-frame transient memory, which never waits for the GPU.
