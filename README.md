<div align="center">

# ExTerm WorkStation

### 一台手机，就是一台真正的 Linux + AI 桌面电脑

**在 Android 手机与桌面模式上，原生运行 Ubuntu 24.04 / Claude Code / Codex / Termux / Android Shell，内置多厂商 AI 混合路由引擎，打造随身携带的终极移动端 AI 编程与办公工作站**

[![Version](https://img.shields.io/badge/Release-v1.4.0-0078D4?style=for-the-badge)](https://github.com/AxtonJi/ExTerm-WorkStation/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20|%20Desktop%20Mode-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#桌面模式与多窗口体验)
[![Ubuntu](https://img.shields.io/badge/Ubuntu-24.04%20LTS%20ARM64-E95420?style=for-the-badge&logo=ubuntu&logoColor=white)](#有无-root-分级能力矩阵)
[![Claude Code](https://img.shields.io/badge/AI%20Agent-Claude%20Code%20%2F%20Codex-8A2BE2?style=for-the-badge)](#内置-cc-switch-多厂商混合路由引擎)
[![License](https://img.shields.io/badge/License-Non--Commercial-D9383A?style=for-the-badge)](./LICENSE)

[简体中文](./README.md) | [English](./README_EN.md) | [立即下载 APK](https://github.com/AxtonJi/ExTerm-WorkStation/releases/latest) | [搭配 ExDP 外接屏工作站](https://github.com/AxtonJi/ExDP-WorkStation)

</div>

---

> **为什么还要天天背着 2 公斤的笔记本出门？**
> 今天的旗舰手机早已拥有 12GB-24GB 内存与桌面级 ARM64 算力，缺的从来不是性能，而是一套**真正为生产力、桌面模式与 AI Coding 时代而生的终端工作站**。
>
> 插上一根 USB-C 线连上显示器或 AR 眼镜，打开 **ExTerm WorkStation** —— Windows 11 Terminal 级的多窗口融合界面瞬间展开：左边开着 **Claude Code** 用中文写代码、调项目，右边并排跑着原生 **Ubuntu 24.04**、**Codex**、**Termux** 与 **Android Shell**，底下开着 Chrome 查文档，甚至内置了 **CC Switch 多厂商混合路由**，把 Claude、DeepSeek、腾讯混元等模型按槽位混搭调度。**无论你的手机有没有 Root，现在就能直接开干！**

---

## 实拍预览：这不是模拟器，这就是一台 Android 手机

### 1. Android 桌面模式多窗口实拍：边跑 Claude Code，边开多终端与浏览器

![ExTerm WorkStation 桌面模式多窗口实拍](./docs/screenshots/desktop-multiwindow.png)

> 实拍于小米 14 外接 4K 显示器桌面模式：双开独立 ExTerm 窗口（左 PowerShell 蓝运行原生 ARM64 Claude Code 流畅中文对话，右独立 Ubuntu 24.04 终端）+ Chrome 浏览器同屏协作；Chrome 风格透明融合标题栏将标签栏与系统 `- □ ×` 完美整合在同一行。

### 2. 多环境同窗切换 + 内置 CC Switch 线路管理与混合路由

![ExTerm WorkStation 多标签与内置 CC Switch 线路管理](./docs/screenshots/desktop-ccswitch.png)

> 右侧单个 ExTerm 窗口同时挂起 `Ubuntu`、`Termux`、`Android Shell` 多环境标签，内置可视化 **Claude 线路管理（CC Switch 引擎）** 与 **添加供应商** 面板，原生支持 Anthropic 协议与 OpenAI Chat 实时流式转译。

### 3. 四套 Fluent 桌面主题 + 移动端随身编程

![ExTerm WorkStation 四套 Fluent 主题手机端实拍](./docs/screenshots/mobile-themes.png)

> 内置 `Windows 深色`、`PowerShell 蓝`、`One Half Dark`、`Ubuntu` 四套高颜值配色，搭配全局 `Google Sans` + 等宽 `Google Sans Code` 字体与可收起快捷键栏，即使不接显示器，单手掏出手机也能随时让 Claude Code / Codex 帮你改 Bug、跑脚本。

---

## 有无 Root 分级能力矩阵：全机型都能直接起飞

很多 Linux 终端方案要么强依赖 Root 劝退普通用户，要么只靠虚拟化性能拉胯。**ExTerm WorkStation 采用分级自适应架构** —— 免 Root 设备开箱即享完整 AI 编程与办公体验，Root 设备则彻底解放内核级零损耗满血性能：

| 核心能力 | 免 Root 标准模式（全机型通用） | Root 满血模式（Magisk / KernelSU / APatch） |
| --- | --- | --- |
| **Win11 风格多标签与多窗口终端** | 完整支持（含透明融合标题栏、拖出拆窗、跨窗合并） | 完整支持 |
| **Android 桌面模式多窗生产力** | 完整支持（完美适配 1080p / 2K / 4K 外接屏与 AR 眼镜） | 完整支持 |
| **外接实体键盘原生中文输入法** | 完整支持（直接拼音/五笔与 AI 对话，不丢字不卡顿） | 完整支持 |
| **内置 CC Switch 线路管理与混合路由** | 完整支持（Anthropic / OpenAI 转译、多厂商槽位混搭、延迟测速） | 完整支持 |
| **运行 Claude Code / OpenAI Codex** | 完整支持（Termux 原生或 `proot-distro` Ubuntu 环境） | 满血原生 ARM64 Ubuntu 24.04 直接运行，零额外开销 |
| **Ubuntu 24.04 LTS Linux 环境** | 一键向导自动引导部署免 Root `proot-distro` Ubuntu | 零性能损耗原生 **Root chroot**，直接共享 Linux 内核 |
| **多标签环境隔离与稳定性** | 独立会话进程管理 | 独立 **Mount Namespace 沙盒**（`unshare -m` + `rslave`），零宿主机挂载污染 |
| **一键环境自动部署向导** | 内置国内镜像源 + 免 Root 一键复制部署脚本 | 全自动下载配置 Termux / Ubuntu 24.04 / Claude Code，点一下等完成 |
| **Termux 环境直连** | 完整支持 | 完整支持（自动穿透 Android 11+ `app_data_isolation`） |
| **Android Shell 系统调试** | 普通用户 Shell（`sh`） | 完整 Root Shell（`su`），随时管理系统与硬件参数 |

---

## 全功能深度拆解

### 1. 桌面模式原生融合标题栏与 Chrome 级多窗口体验
- **真融合透明标题栏**：适配 Android 15 / 16 / 17 `APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND`，自动避让系统 `- □ ×` 按钮边界，标签页与窗口控制按钮同行排布，消除丑陋双标题栏，空白区域直接拖拽移动窗口。
- **拖拽拆窗与跨窗合并**：像桌面版 Chrome / Windows Terminal 一样，**按住任意标签页直接拖到桌面上即可拆分为独立新窗口**；也可将标签从窗口 A 拖回窗口 B 合并，或同窗内拖动排序。
- **全局 Google 字体美学**：UI、弹窗与菜单全局内置 `Google Sans`，终端正文内置等宽 `Google Sans Code`，中文与代码混排锐利通透。

### 2. 手机 AI 办公中枢：内置 CC Switch 多厂商混合路由引擎
不用再羡慕桌面端的代理工具，ExTerm WorkStation 直接把核心路由引擎内置进 App：
- **本地透明路由网关**：内置基于 `farion1231/cc-switch` 流式架构移植的 Node.js 本地网关（`127.0.0.1:15723`），零依赖随手启停。
- **双协议实时流式转译**：同时支持 **Anthropic 原生协议** 与 **OpenAI Chat Completions 双向实时流式转译**（完整支持 Reasoning / Thinking 思考链、Tool Calling 工具调用、SSE 分块增量输出）。
- **Opus / Sonnet / Haiku 混合槽位调度**：支持自由组合不同厂商模型 —— 比如把主力架构设计留给顶级 Claude，把子代理读代码、跑单测、写摘要自动路由到 DeepSeek、腾讯混元或其他高性价比/免费模型，**AI 办公成本直降 90%**！
- **可视化供应商管理**：图形化添加、编辑、删除、一键切换供应商，内置实时 API 延迟测速，点击「应用并生效」自动同步配置文件。

### 3. 四合一多终端环境，一窗全掌控
在新建标签下拉菜单中，随时按需开启不同环境，每个标签自带专属图标与独立配色：
- **Ubuntu 24.04 LTS（ARM64）**：完整的 `apt` 软件源、GCC / Python / Node.js / Rust / Go / Git / Vim / tmux，真正像在 Linux 笔记本上一样开发。
- **Claude Code / Codex 专属 AI 会话**：一键直达 AI 编程代理，配合外接键鼠在大屏上全自动重构代码、调试服务、整理文档。
- **Termux Shell**：无缝调用 Termux 生态的海量 CLI 工具。
- **Android Shell**：一键进入设备原生 Shell（Root 模式下直通超级用户），查日志、调参数、跑系统脚本一气呵成。

### 4. 内置一键环境配置向导（国内镜像源极速加速）
告别繁琐的几十步手工敲命令：
- 打开「环境配置」自动扫描当前设备的 **Root 权限、Termux、Ubuntu 24.04 子系统、Claude Code** 四项状态。
- 内置 **清华 TUNA、中科大 USTC、阿里云与官方源** 四档镜像切换。
- **有 Root**：点一下即可全自动完成环境拉取、根文件系统初始化与 Claude Code 安装。
- **无 Root**：自动检测并切换降级路径，一键引导安装 Termux 并提供免 Root `proot-distro` 自动化部署脚本。

### 5. 专为硬核桌面生产力打磨的底层工程细节
- **桌面级鼠标拖拽选字与右键复制粘贴**：左键拖拽逐格高亮选中终端文本（支持滚轮跟随、边缘自动滚屏、双击选词、三击选行），鼠标指针处直接弹出右键复制/粘贴菜单；选中文本时按 `Ctrl + C` 自动复制选区而不误发中断信号。
- **在指定位置打开终端 + 目录直达映射**：顶部 `v` 下拉菜单新增「在指定位置打开终端」，内置 Fluent 目录浏览器（含 `手机存储` / `Download` / `Documents` / `Pictures` / `Ubuntu ~` / `Termux ~` 快捷入口与系统文件选择器），选完目录直接指定启动 Ubuntu / Claude Code / Termux / Android Shell；同时在 Ubuntu 与 Termux 中自动映射 `~/download`、`~/Download`、`~/sdcard` 等路径与交互式 `CDPATH`，随时 `cd download` / `cd sdcard` 一步到位。
- **彻底解决外接键盘无法打中文**：重构终端输入连接策略，接入蓝牙或有线实体键盘后，直接呼出系统中文输入法在终端及 Claude Code 中流畅打字。
- **零挂载污染架构（Root chroot）**：每个 Ubuntu 标签页通过 `su -mm` + `unshare -m` + `mount --make-rslave /` 在完全独立的私有 Mount Namespace 中运行，并使用 `/usr/bin/setsid -cw` 正确绑定控制终端（PTY），彻底杜绝宿主机挂载表膨胀与 `No controlling tty` 警告。

---

## 3 分钟快速上手

### 第一步：安装 ExTerm WorkStation
前往 [Releases 页面](https://github.com/AxtonJi/ExTerm-WorkStation/releases/latest) 下载最新版 `ExTerm-WorkStation-v1.4.0.apk` 并安装。

### 第二步：一键初始化环境
1. 打开 ExTerm WorkStation，点击顶部标签栏右侧的 **`v` 下拉菜单 -> 环境配置**。
2. 选择离你最近的镜像源（推荐 **清华 TUNA** 或 **阿里云**）：
   - **Root 设备**：点击「一键自动配置」，等待自动安装 Ubuntu 24.04 与 Claude Code 即可。
   - **免 Root 设备**：跟随向导安装 Termux，复制向导内置的一键脚本在 Termux 中运行，即可启用免 Root Ubuntu 与 Claude Code / Codex。

### 第三步：配置 AI 线路并启动 Claude Code / Codex
1. 点击顶部 **`v` 下拉菜单 -> Claude 线路管理（CC Switch）**。
2. 添加你的任意 Anthropic 或 OpenAI 兼容 API（支持官方 Claude、DeepSeek、腾讯混元、中转站或自建网关），可选开启混合路由为 Opus / Sonnet / Haiku 分别指定模型，点击 **应用并生效**。
3. 在终端里直接输入：
   ```bash
   claude
   # 或安装运行 OpenAI Codex
   npm i -g @openai/codex && codex
   ```

> **桌面模式最佳拍档**：如果你计划把手机外接显示器或 AR 眼镜当主力电脑使用，强烈推荐搭配同作者开源的 **[ExDP WorkStation](https://github.com/AxtonJi/ExDP-WorkStation)**（多屏分辨率/DPI 管理 + 手机秒变笔记本级多指触控板 + 陀螺仪空鼠 + 外接屏一键截图），两者合体即可组成完整的口袋工作站！

---

## 键盘快捷键速查

| 快捷键 | 功能 |
| --- | --- |
| `Ctrl + Shift + T` | 新建标签页 |
| `Ctrl + Shift + W` | 关闭当前标签页 |
| `Ctrl + Shift + N` | 新建独立终端窗口 |
| `Ctrl + Tab` / `Ctrl + Shift + Tab` | 切换到下一个 / 上一个标签页 |
| `Ctrl + 1` 至 `Ctrl + 9` | 瞬间跳转至第 1-9 个标签页 |
| `Ctrl + Shift + C` / `Ctrl + Shift + V` | 复制 / 粘贴 |
| `Ctrl + =` / `Ctrl + -` / `Ctrl + 0` | 放大 / 缩小 / 重置终端字号 |
| `Ctrl + Shift + K` | 显示 / 隐藏移动端快捷按键栏 |

---

## 从源码构建

环境要求：JDK 17+，Android SDK（Compile SDK 36）。

```bash
git clone https://github.com/AxtonJi/ExTerm-WorkStation.git
cd ExTerm-WorkStation
./gradlew :app:assembleRelease
```

编译产物位于 `app/build/outputs/apk/release/`。

---

## 致谢与第三方组件

- [Termux Terminal Emulator & Terminal View](https://github.com/termux/termux-app) — 优秀的 Android 终端仿真核心
- [farion1231/cc-switch](https://github.com/farion1231/cc-switch) — 本项目内置 CC Switch 流式转译与多厂商混合路由的设计灵感与流式协议参考
- `Google Sans` & `Google Sans Code` — SIL Open Font License 1.1

---

## 版权与非商业开源许可

**版权所有 © 2026 北京大学 季一舟 (Axton JI)**

本项目面向个人学习、学术研究与非商业交流免费开源，**严禁任何形式的商业用途**（包括但不限于出售、付费分发、集成至商业硬件/软件或用于营利性课程/服务）。完整条款请参阅 [LICENSE](./LICENSE)。

---

<div align="center">

**如果 ExTerm WorkStation 让你手里的 Android 手机瞬间变身随身 AI 编程电脑，欢迎点亮右上角的 Star 支持一下！**

**你的每一个 Star，都是持续迭代移动端桌面生产力生态的最大动力。**

</div>
