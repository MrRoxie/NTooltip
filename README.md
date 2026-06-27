# NTooltip

**Minecraft 1.21.2+ Tooltip Style Manager**

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.2%2B-brightgreen)](https://builtbybit.com/resources/104080/)
[![Version](https://img.shields.io/github/v/release/MrRoxie/NTooltip?color=orange)](https://github.com/MrRoxie/NTooltip/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Paper%20%2F%20Spigot-blue)](https://papermc.io)

NTooltip is a Paper/Spigot plugin that lets you apply custom tooltip backgrounds and frames to any item — globally or per-item — using Minecraft's built-in `tooltip_style` component (1.21.2+).

---

## Features

- **Global tooltip** — applies a custom background and frame to all vanilla tooltips
- **Per-item overrides** — assign different styles to specific materials or categories
- **Standalone mode** — no external plugin required; generates a ready-to-use ZIP resource pack
- **ItemsAdder support** — integrates directly with ItemsAdder
- **License system** — Builtbybit license verification with heartbeat checks
- **Multi-language** — English, Türkçe, Deutsch, Français, Español, Português
- **Auto update checker** — notifies admins in-game and console when a newer version is available

---

## Requirements

| | |
|---|---|
| Server | Paper or Spigot 1.21.2+ |
| Java | 21+ |
| Optional | ItemsAdder |

---

## Installation

1. Purchase and download the latest JAR from [Builtbybit](https://builtbybit.com/resources/104080/)
2. Place it in your `plugins/` folder
3. Restart the server
4. Set your Builtbybit member ID in `plugins/NTooltip/config.yml`
5. Restart the server again
6. Run `/ntooltip generate`

---

## Quick Start

### Standalone Mode (no ItemsAdder)

1. Put your tooltip PNGs in `plugins/NTooltip/textures/global/`
   - one file with `background` in its name
   - one file with `frame` in its name
2. Run `/ntooltip generate`
3. Upload the ZIP from `plugins/NTooltip/output/` to a public host
4. Set it as `resource-pack` in `server.properties`

### ItemsAdder Mode

1. Put textures in `plugins/NTooltip/textures/global/` and/or `textures/overrides/{style}/`
2. Run `/ntooltip generate`
3. Run `/iazip`

---

## Commands

| Command | Description |
|---|---|
| `/ntooltip reload` | Reload config and re-apply tooltips |
| `/ntooltip generate` | Build resource pack files |
| `/ntooltip info` | Show tooltip info for held item |
| `/ntooltip apply` | Apply tooltips to your inventory |
| `/ntooltip clear` | Remove tooltip styles from your inventory |
| `/ntooltip clearall` | Remove styles from all online players |
| `/ntooltip list` | List all loaded tooltips and overrides |
| `/ntooltip version` | Show version and update status |
| `/ntooltip debug` | Toggle debug logging |

**Permission:** `narva.ntooltip.admin` (default: OP)

---

## Support

- Discord: discord.gg/narvastudio
- Author: sRoXieS

---

*2025 Narva Development — All Rights Reserved*
