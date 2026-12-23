# Bow Boost Assist (Fabric, Minecraft 1.21.11)

Client-side mod. Hold any bow or crossbow and it shows where to aim so a straight-up shot lands back on you.

## Build
1. Install JDK 21 (Adoptium Temurin works).
2. In this folder run:  `./gradlew build`   (Windows: `gradlew.bat build`)
3. Take `build/libs/bowboost-1.0.0.jar` (NOT the -sources jar) and put it in your mods folder
   together with Fabric API.

## What you see
- Ring near the crosshair = where to put your crosshair. Green when you are on it.
- Dotted line from the crosshair to the ring. Off-screen targets show as a diamond at the screen edge.
- Draw bar under the crosshair. The white tick is the best moment to release.
- Read-out: speed, heading, flight time, hit chance, best draw time, and how far to turn.
- Green "Now!" when you are on target and the odds are good.

## Why the best draw time matters
Vanilla adds random spread to every bow shot. A full-power arrow flies for ~5 seconds, so that spread
makes it land on you only ~7% of the time. A quick 4-6 tick draw flies ~1 second and lands almost every time.
The mod simulates this and tells you the draw time with the best odds.
