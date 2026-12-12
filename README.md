# Skin Wardrobe

[Modrinth](https://modrinth.com/mod/skin-wardrobe-mod) · [Changelog](CHANGELOG.md) · [Инструкция на русском](README-RU.md)

Change your Minecraft skin without reconnecting. Press **K** in the world to browse local and saved skins, rotate the 3D preview, and choose a Classic or Slim model.

![Skin Wardrobe in Minecraft 26.3](review/wardrobe.png)

## Install

Version **1.2.0** targets Minecraft **26.3**, Fabric Loader **0.19.5**, Fabric API **0.161.0+26.3** and Java **25**. Download the [release JAR](https://github.com/TwilightFoxy/SkinWardrobe/releases/tag/v1.2.0) and put it in the game’s `mods` folder. Remove older copies of the mod. In multiplayer, install the same version on the server and clients for live skin updates.

For earlier builds see [Modrinth versions](https://modrinth.com/mod/skin-wardrobe-mod/versions) or the [NeoForge 1.0.7 source](https://github.com/TwilightFoxy/SkinWardrobe/tree/d4d881467881c4109ac19ed9c984d2afef30ea4a).

## Add or restore a skin

- Click **Open folder** and add a 64×64 or 64×32 PNG up to 2 MiB to `skinwardrobe` in your game directory. The old `skinwardrobe/skins` folder still works.
- Alternatively, enter a direct PNG link, a NameMC or Ely.by skin page, or a public Yandex Disk file link. **Save and equip** saves a local PNG and a server wardrobe entry.
- Applying a new image sends it to MineSkin for signing. Clients need access to Minecraft texture servers. Recent signatures are cached for the session.
- The [confirmation dialog](review/confirm.png) identifies which copies will be deleted. Cancel with Esc. To restore a local skin, move its PNG from `skinwardrobe/.trash` back to `skinwardrobe`. Server deletions are permanent.
- **Reset** restores your original profile texture or the default skin for your UUID.

## Commands

Use quotes around URLs and names containing spaces. Each player manages their own wardrobe.

```text
/skinwardrobe seturl "<url>" [classic|slim]
/skinwardrobe saveurl "<name>" "<url>" [classic|slim]
/skinwardrobe use "<name>"
/skinwardrobe list
/skinwardrobe current
/skinwardrobe delete "<name>"
/skinwardrobe delete "<name>" confirm
/skinwardrobe reset
```

Server data is stored per UUID in `<world>/skinwardrobe/wardrobes.json`. Changing the server authentication mode can change player UUIDs.

## Build and test

Run `./gradlew build` with Java 25. The mod JAR appears in `build/libs`. On Windows run `./test-client.ps1` for Fabric Client GameTest or `./test-client.ps1 -Pair` to include two development clients on loopback. Tests use dedicated directories under `runs` and public signed texture properties from Mojang. See the [test report in Russian](review/TEST-REPORT-RU.md).
