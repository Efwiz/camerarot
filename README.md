# Create Cam Rotate

Client-side camera yaw compensation for standing players on rotating Create contraptions.

## Target
- Minecraft 1.21.1
- NeoForge 21.1.268
- Java 21
- Create 6.0.10+
- Mod version 1.0.0

## Features
- Tracks Create's own surface collision records, not just the block beneath the player.
- Applies interpolated horizontal yaw changes before rendering.
- Supports Create bearings (Y-axis yaw only), train carriages, and oriented minecart contraptions.
- Detaches on dismount, death, world/player change, jump, teleport, and removed contraptions.
- Client-only config and optional toggle key (unbound by default).
- Create is an optional dependency; when absent the bridge stays inactive and does not resolve Create classes.
- No Mixin, custom network protocol, or server installation.

## Build
Use Java 21 and Gradle 9.2.1:
```bash
gradle --no-daemon build
```
The output JAR is `build/libs/createcamrotate-1.0.0.jar`. GitHub Actions runs this build and uploads the JAR as an artifact on each push.

## Install
Put the JAR into the client `mods` folder. Install Minecraft 1.21.1, NeoForge 21.1.268 and Create 6.0.10+ as usual. The mod is not required on the server.

## Configuration
NeoForge creates `config/createcamrotate-client.toml`:
```toml
[camera]
enabled = true
rotationMultiplier = 1.0
graceTicks = 2
maxDeltaYawPerFrame = 45.0
rotateOnBearings = true
rotateOnTrains = true
rotateOnMinecarts = true
debugLogging = false
```
The toggle action is in Controls → Miscellaneous and is unbound by default.

## Important behavior note
Only horizontal yaw is applied. A bearing rotating around world Y contributes yaw. X/Z-axis motion is tilt/roll rather than horizontal yaw, and is intentionally not converted into artificial yaw.

## Verification status
The source was previously checked against temporary API stubs and JSON/shell syntax checks. A full NeoForge Gradle build and in-game test still need to pass in GitHub Actions; do not treat the source-only checks as a successful mod build.
