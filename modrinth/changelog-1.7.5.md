**Fix for Minecraft 1.21 – 1.21.10.**

- **Crash at startup with the Sodium 0.8 backport for 1.21.1** (`ClassNotFoundException: dev.blendframes.compat.SodiumConfigPage`): these builds declared a Sodium settings tab whose page wasn't included. The regular Sodium 0.6 / 0.7 ignored it, but Sodium versions with the config API tried to load it.
- On **1.21 / 1.21.1** the Blend Frames tab is now included and shows up in Sodium 0.8's settings; with Sodium 0.6 it is simply not loaded.
- On **1.21.2 – 1.21.10** the tab entry is removed (no Sodium with a config API exists for them); settings stay in Mod Menu and on F8.

Tested on 1.21.1 with Sodium 0.8.13 + Sodium Extra 0.9.3 and with Sodium 0.6.13 + Sodium Extra 0.6.0, plus 1.21.3 and 1.21.10 (full automated client test).
