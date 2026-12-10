# Aim Lock

A small client-side Fabric mod for Minecraft 26.3 that locks your crosshair onto an exact spot, and can hold right-click for you while the game is in the background.

Made by Floyd79.

## Features

- **Aim lock:** points your crosshair at a saved spot and keeps it there. Mouse movement is ignored while the lock is on, and if you move, your view turns to stay on the spot.
- **Direction lock:** freezes the direction you are facing right now instead of a spot. If something moves you (like a piston pushing you back and forth), the crosshair moves with you, so it lands on a different block in each position. Useful for placing all four saplings of a 2x2 tree.
- **Save a spot:** look at any block and press a key to save the exact point your crosshair is touching. The spot is saved to `config/aimlock.properties`, so it stays after a restart.
- **Auto right-click:** holds right-click every tick. It keeps working when you tab out of the game, and turns off "Pause on Lost Focus" while it runs. Your setting goes back to how it was when you turn it off.
- **Hotbar refill:** while auto right-click is on, the selected hotbar slot is topped back up to a full stack from the rest of your inventory. It keeps refilling after the slot runs out, as long as you have more of the same item.
- **Pickup filter:** while auto right-click is on, anything you pick up that doesn't match the selected hotbar item is thrown back out. Items you already had when you turned it on are never thrown; if one of those stacks grows, only the extra is thrown.

## Keys

All keys can be changed in Options > Controls > Key Binds, under Miscellaneous.

| Key | Action |
|---|---|
| `J` | Turn aim lock on or off |
| `G` | Lock the direction you are facing, or turn either lock off |
| `H` | Save the spot your crosshair is on |
| `K` | Turn auto right-click on or off |

## Commands

| Command | What it does |
|---|---|
| `/aimlock` or `/aimlock toggle` | Turn aim lock on or off |
| `/aimlock on` / `/aimlock off` | Turn aim lock on or off directly |
| `/aimlock direction` | Lock the direction you are facing, or turn either lock off |
| `/aimlock set` | Save the spot your crosshair is on |
| `/aimlock set <x> <y> <z>` | Save an exact point by its coordinates |
| `/aimlock click` | Turn auto right-click on or off |
| `/aimlock click on` / `/aimlock click off` | Turn auto right-click on or off directly |

Status messages show above the hotbar.

## Requirements

- Minecraft 26.3
- Fabric Loader 0.20.1 or newer
- Fabric API

This is a client-only mod. It does nothing on a server and doesn't need to be installed there.

## Building

```
./gradlew build
```

The jar is written to `build/libs/`.

## Note

Auto right-click and aim lock are automation. Check a server's rules before using them anywhere other than your own server.
