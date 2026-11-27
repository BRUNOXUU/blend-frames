Performance update, measured with a heavy shader pack (BSL) at low, medium and normal frame rates.

- Low and medium FPS (20 / 30 / 60): no measurable cost. Real FPS and 1% lows stay the same as without the mod, with twice the frames on screen.
- Fewer stutters when the GPU is maxed out (OpenGL): the held real frame no longer makes an extra submit, which used to stall the game while waiting for the GPU. 2x 1% lows went from ~50 to ~70 at ~110 FPS, and 1.5x is now on par with the mod turned off.
- New automatic GPU guard: if the GPU can't keep up with 2x, the mod uses the 1.5x rhythm for a few seconds and then tries 2x again (only with VSync off).
- Shader parameters now use per-frame transient memory, which never waits for the GPU.
