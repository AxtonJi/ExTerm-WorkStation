<div align="center">

# ExTerm WorkStation

### Turn Your Android Phone Into a Real Linux + AI Desktop Computer

**Run native Ubuntu 24.04, Claude Code, OpenAI Codex, Termux, and Android Shell inside a Windows 11 Terminal-class multi-window workspace with a built-in CC Switch multi-provider AI router.**

[![Version](https://img.shields.io/badge/Release-v1.4.0-0078D4?style=for-the-badge)](https://github.com/AxtonJi/ExTerm-WorkStation/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20|%20Desktop%20Mode-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#screenshots)
[![Ubuntu](https://img.shields.io/badge/Ubuntu-24.04%20LTS%20ARM64-E95420?style=for-the-badge&logo=ubuntu&logoColor=white)](#root-vs-non-root-capabilities)
[![Claude Code](https://img.shields.io/badge/AI%20Agent-Claude%20Code%20%2F%20Codex-8A2BE2?style=for-the-badge)](#built-in-cc-switch-hybrid-ai-router)
[![License](https://img.shields.io/badge/License-Non--Commercial-D9383A?style=for-the-badge)](./LICENSE)

[简体中文](./README.md) | [English](./README_EN.md) | [Download APK](https://github.com/AxtonJi/ExTerm-WorkStation/releases/latest) | [Companion: ExDP WorkStation](https://github.com/AxtonJi/ExDP-WorkStation)

</div>

---

> **Why carry a 2 kg laptop everywhere?**
> Modern smartphones already pack desktop-class ARM64 CPUs and 12-24 GB of RAM. Plug into any USB-C monitor or AR glasses in Android Desktop Mode, launch **ExTerm WorkStation**, and get a real multi-window developer workstation running **Ubuntu 24.04**, **Claude Code**, **OpenAI Codex**, **Termux**, and **Android Shell** — **with or without Root**.

---

## Screenshots

### Multi-Window Android Desktop Mode (4K External Display)
![ExTerm WorkStation Desktop Mode](./docs/screenshots/desktop-multiwindow.png)

### Multi-Environment Tabs + Built-In CC Switch Hybrid Router UI
![ExTerm WorkStation CC Switch](./docs/screenshots/desktop-ccswitch.png)

### Four Fluent Themes on Mobile
![ExTerm WorkStation Mobile Themes](./docs/screenshots/mobile-themes.png)

---

## Root vs Non-Root Capabilities

ExTerm WorkStation adapts automatically to your device permissions so both rooted power users and non-rooted devices get first-class productivity:

| Capability | Non-Root Mode (All Android Devices) | Root Mode (Magisk / KernelSU / APatch) |
| --- | --- | --- |
| **Win11 Fluent Multi-Tab & Multi-Window UI** | Full support (Chrome-style caption bar, tab tear-off, cross-window merge) | Full support |
| **Android Desktop Mode Productivity** | Full support (1080p / 2K / 4K external monitors & AR glasses) | Full support |
| **External Hardware Keyboard CJK IME** | Full support (native Pinyin/CJK input directly in terminal & AI CLIs) | Full support |
| **Built-In CC Switch AI Router** | Full support (Anthropic & OpenAI translation, hybrid slots, latency test) | Full support |
| **Claude Code & OpenAI Codex** | Full support via Termux / `proot-distro` Ubuntu | Native zero-overhead ARM64 Ubuntu 24.04 execution |
| **Ubuntu 24.04 LTS Environment** | Guided non-Root `proot-distro` Ubuntu setup | Native **Root chroot** sharing the host Linux kernel directly |
| **Per-Tab Isolation** | Independent session processes | Private **Mount Namespace** (`unshare -m` + `rslave`) + proper PTY (`setsid -cw`) |
| **One-Click Setup Wizard** | Built-in mirrors + non-Root bootstrap guide | Fully automated Termux + Ubuntu 24.04 + Claude Code provisioning |
| **Termux & Android Shell** | Full Termux + standard Android Shell | Full Termux + privileged Root Android Shell |

---

## Key Highlights

- **Native Desktop Mode Caption Bar**: Uses Android 15/16/17 `APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND` so tabs sit inline with system `- □ ×` window buttons, with Chrome-style drag-tab-out into standalone windows and cross-window tab merging.
- **Built-In CC Switch Hybrid AI Router**: Bundled local streaming router (`127.0.0.1:15723`) inspired by `farion1231/cc-switch` with bidirectional **Anthropic <-> OpenAI Chat** streaming translation (including thinking & tool calls), per-tier **Opus / Sonnet / Haiku** hybrid model routing, provider CRUD, and live latency testing.
- **Four-in-One Shell Profiles**: Switch freely between **Ubuntu 24.04**, **Claude Code / Codex**, **Termux**, and **Android Shell** in one unified tabbed workspace.
- **Typography & Themes**: Ships globally with `Google Sans` (UI) and `Google Sans Code` (terminal) across 4 themes (`Windows Dark`, `PowerShell Blue`, `One Half Dark`, `Ubuntu`).
- **Desktop Mouse Selection & Context Menu**: Left-drag to highlight exact terminal cells (with double-click word, triple-click line, smart `Ctrl+C` copy when selected) and right-click at cursor to copy/paste.
- **Open Terminal at Location & Shortcut Path Mapping**: Pick any folder from the dropdown menu (with quick chips for `/sdcard`, `Download`, `Documents`, `Ubuntu ~`, `Termux ~`, plus system SAF picker), choose your shell profile, and use `cd download` / `cd sdcard` seamlessly across Ubuntu and Termux.
- **Companion Desktop Ecosystem**: Pair with [ExDP WorkStation](https://github.com/AxtonJi/ExDP-WorkStation) for multi-display DPI/resolution control, laptop-grade multi-touch trackpad, air mouse, and one-tap external display screenshots.

---

## Quick Start

1. Download and install `ExTerm-WorkStation-v1.4.0.apk` from [Releases](https://github.com/AxtonJi/ExTerm-WorkStation/releases/latest).
2. Open the dropdown menu (`v`) in the tab bar -> **Environment Setup** to initialize Ubuntu 24.04 & Claude Code (automatic on Root; guided `proot-distro` on non-Root).
3. Open **`v` -> Claude Route Manager (CC Switch)** to configure your Anthropic / OpenAI-compatible providers or hybrid routing rules.
4. Launch `claude` or `codex` right in your phone or external monitor!

---

## Build From Source

Requires JDK 17+ and Android SDK (Compile SDK 36):

```bash
git clone https://github.com/AxtonJi/ExTerm-WorkStation.git
cd ExTerm-WorkStation
./gradlew :app:assembleRelease
```

---

## Copyright & License

**Copyright (c) 2026 Yizhou Ji (Axton JI), Peking University. All rights reserved.**

Free and open-source for personal learning, academic research, and non-commercial use only. **Commercial use is strictly prohibited.** See [LICENSE](./LICENSE) for full terms.
