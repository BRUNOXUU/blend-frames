![Blend Frames](docs/banner.gif)

# Blend Frames

![Without vs with Blend Frames](docs/comparison.gif)

**Smoother motion for Minecraft 1.21 – 1.21.11, 26.2 and 26.3 by inserting a generated frame between every two real frames.**

A client-side Fabric mod. Blend Frames shows a blended in-between image after each rendered frame, doubling (2x) or adding 50% (1.5x) to the frames that reach your screen. It mainly helps when your real FPS is below your monitor's refresh rate.

Download: [Modrinth](https://modrinth.com/mod/blend-frames)

![Reprojection vs plain blending](modrinth/gallery/1_reprojection_vs_blend.png)

## Features

- **Frame generation, 2x or 1.5x.** A blended frame is inserted after every real frame (2x) or after every other one (1.5x).
- **Camera reprojection.** When you turn the camera, the generated frame is rotated to the halfway angle, so the scenery shows up once instead of as a double image. The hand, hotbar and HUD stay sharp.
- **Even frame pacing.** Each generated and real frame stays on screen for half the time, measured with GPU timestamps, on OpenGL and Vulkan.
- **"Only when needed" mode.** Frames are generated only while your real FPS is below the monitor's refresh rate.
- **F8** toggles the mod (rebindable).
- Settings in Video Settings, a **Sodium** tab and **Mod Menu**.
- With **Sodium Extra**'s *Show FPS* on, the overlay shows `| +N generated (total)`.

Frame blending makes motion look more continuous; it does **not** add real FPS. Walking, mobs, particles and water are blended, so fast movement can show a light trail. With an Iris shader pack active, reprojection turns itself off.

## Requirements

- Minecraft 26.3 or 26.2 (Java 25), or 1.21 – 1.21.11 (Java 21); Fabric Loader, Fabric API
- Optional: Sodium, Sodium Extra, Mod Menu

## Building

```
./gradlew build
```

The jar is written to `build/libs/`. For Minecraft 26.2: `./gradlew build -Pmc=26.2` (dependency versions in `versions/`). For 1.21.11: `./gradlew -p legacy build` (the parts that differ live in `src/legacy`); for 1.21.9 / 1.21.10: `./gradlew -p legacy build -Pmc=1.21.10`; for 1.21.6 – 1.21.8: `-Pmc=1.21.8`; for 1.21.5: `-Pmc=1.21.5`; for 1.21.4: `-Pmc=1.21.4`; for 1.21.2 – 1.21.3: `-Pmc=1.21.3`; for 1.21 – 1.21.1: `-Pmc=1.21.1` (these three have no Fabric client game test API, so `runSelftest` replaces `runClientGameTest`).

## Author

Made by **BRUNU** ([BRUNOXUU](https://github.com/BRUNOXUU)).

## License

[MIT](LICENSE) © BRUNU
