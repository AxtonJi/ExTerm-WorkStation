package pku.axtonji.exterm.workstation;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public class EnvironmentProvisioner {

    public static final String TERMUX_PKG = "com.termux";
    public static final String ROOTFS_TERMUX_PATH =
            "/data/data/com.termux/files/usr/var/lib/proot-distro/installed-rootfs/ubuntu";
    public static final String ROOTFS_FALLBACK_PATH = "/data/local/exterm/ubuntu";

    public static final String TERMUX_APK_GITHUB =
            "https://github.com/termux/termux-app/releases/download/v0.118.3/termux-app_v0.118.3+github-debug_arm64-v8a.apk";
    public static final String TERMUX_APK_MIRROR =
            "https://gh-proxy.com/" + TERMUX_APK_GITHUB;

    public static final String DEFAULT_ANDROID_ROOT_BRIDGE =
            "#!/bin/sh\n"
                    + "# ExTerm bridge from Ubuntu chroot to Android host Root (PID 1 mount/root namespace).\n"
                    + "# Zero extra mounts, zero PID 1 mount pollution.\n\n"
                    + "if [ \"$(id -u)\" -ne 0 ] || [ ! -r /proc/1/ns/mnt ]; then\n"
                    + "  echo \"android-root: Android host Root is unavailable in this environment (non-root or restricted container).\" >&2\n"
                    + "  exit 1\n"
                    + "fi\n\n"
                    + "HOST_PATH=\"/debug_ramdisk:/sbin:/system/bin:/system/xbin:/vendor/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin\"\n\n"
                    + "if [ \"$#\" -eq 0 ]; then\n"
                    + "  exec /usr/bin/env -i \\\n"
                    + "    PATH=\"$HOST_PATH\" HOME=/data/local/tmp TMPDIR=/data/local/tmp \\\n"
                    + "    ANDROID_ROOT=/system ANDROID_DATA=/data TERM=\"${TERM:-xterm-256color}\" \\\n"
                    + "    /usr/bin/nsenter -t 1 -m -r -- /system/bin/sh\n"
                    + "fi\n\n"
                    + "if [ \"$1\" = \"-c\" ]; then\n"
                    + "  shift\n"
                    + "  CMD=\"$*\"\n"
                    + "  exec /usr/bin/env -i \\\n"
                    + "    PATH=\"$HOST_PATH\" HOME=/data/local/tmp TMPDIR=/data/local/tmp \\\n"
                    + "    ANDROID_ROOT=/system ANDROID_DATA=/data TERM=\"${TERM:-xterm-256color}\" \\\n"
                    + "    /usr/bin/nsenter -t 1 -m -r -- /system/bin/sh -c \"$CMD\"\n"
                    + "fi\n\n"
                    + "exec /usr/bin/env -i \\\n"
                    + "  PATH=\"$HOST_PATH\" HOME=/data/local/tmp TMPDIR=/data/local/tmp \\\n"
                    + "  ANDROID_ROOT=/system ANDROID_DATA=/data TERM=\"${TERM:-xterm-256color}\" \\\n"
                    + "  /usr/bin/nsenter -t 1 -m -r -- \"$@\"\n";

    public static final String DEFAULT_CLAUDE_MD =
            "# 运行环境说明（ExTerm WorkStation on Android）\n\n"
                    + "## 1. 当前容器环境\n"
                    + "- 你运行在 Android 手机内的 **Ubuntu 24.04 ARM64** Linux 容器中（由 ExTerm WorkStation 启动）。\n"
                    + "- 默认以真实内核级 `chroot`（隔离挂载命名空间 `unshare -m`）运行，拥有原生 Linux ARM64 工具链（`bash`、`python3`、`node`、`git`、`rg` 等），不是普通受限 proot 沙盒；仅在无 Root 设备上会降级为 Termux `proot-distro`。\n\n"
                    + "## 2. 手机真实存储与工作目录\n"
                    + "- `/sdcard`（已软链为 `/storage/emulated/0`）：手机真实用户共享存储（如 `/sdcard/Download`、`/sdcard/Documents`、`/sdcard/Pictures`、`/sdcard/DCIM`）。处理用户手机里的文件或产出给 Android App 使用的文件时，直接读写 `/sdcard/...`。\n"
                    + "- 注意 `/sdcard` 是 Android FUSE 挂载且带 `noexec`：编译、安装依赖、执行脚本或存放临时工程请放在 `/root` 或 `/tmp`，不要直接在 `/sdcard` 上运行二进制或修改可执行位。\n"
                    + "- `/termux`：Termux 主目录（`/data/data/com.termux/files/home`）。\n"
                    + "- `/root`：Ubuntu 容器主工作目录。\n\n"
                    + "## 3. Android 宿主机 Root 权限与底层文件操作\n"
                    + "- 如果当前具备 Root 权限（运行 `android-root id` 返回 `uid=0(root)`，通常为 Magisk/KernelSU 真 Root），**允许你在用户要求时使用 Root 权限检查和修改 Android 底层系统文件、应用数据与模块配置**。\n"
                    + "- 由于当前处于 Ubuntu `chroot` 视图，Android 宿主机根目录和系统命令（`getprop`、`pm`、`am`、`dumpsys`、`settings`、`cmd`、`screencap`、`magisk` 等）不在 `/` 下，请通过以下两种方式操作宿主机：\n"
                    + "  1. 执行 Android 宿主机 Root 命令：`android-root -c '<命令>'` 或 `android-root <命令> [参数...]`（通过 `nsenter -t 1 -m -r` 零污染切入宿主机命名空间）。\n"
                    + "  2. 直接用 Ubuntu 工具读写宿主机底层文件：访问 `/proc/1/root/<Android路径>`（如 `/proc/1/root/data/adb/...`、`/proc/1/root/data/data/...`、`/proc/1/root/data/media/0/Android/data/...`、`/proc/1/root/system/...`）。\n"
                    + "- 安全要求：切勿在宿主机 PID 1 全局挂载命名空间里直接执行 `mount`（如确需挂载必须包裹在 `unshare -m` 与 `mount --make-rslave /` 中）；修改关键系统或 Magisk 底层文件前先备份原文件。\n";

    public enum MirrorPreset {
        TUNA(
                "tuna",
                "清华大学 TUNA（推荐）",
                "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-cdimage/ubuntu-base/releases/24.04/release",
                "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/",
                "https://registry.npmmirror.com",
                "https://pypi.tuna.tsinghua.edu.cn/simple",
                true
        ),
        USTC(
                "ustc",
                "中科大 USTC",
                "https://mirrors.ustc.edu.cn/ubuntu-cdimage/ubuntu-base/releases/24.04/release",
                "https://mirrors.ustc.edu.cn/ubuntu-ports/",
                "https://registry.npmmirror.com",
                "https://pypi.mirrors.ustc.edu.cn/simple",
                true
        ),
        ALIYUN(
                "aliyun",
                "阿里云镜像",
                "https://mirrors.aliyun.com/ubuntu-cdimage/ubuntu-base/releases/24.04/release",
                "https://mirrors.aliyun.com/ubuntu-ports/",
                "https://registry.npmmirror.com",
                "https://mirrors.aliyun.com/pypi/simple/",
                true
        ),
        OFFICIAL(
                "official",
                "Ubuntu 官方源",
                "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release",
                "http://ports.ubuntu.com/ubuntu-ports/",
                "https://registry.npmjs.org",
                "https://pypi.org/simple",
                false
        );

        public final String id;
        public final String displayName;
        public final String ubuntuBaseDirUrl;
        public final String ubuntuPortsUrl;
        public final String npmRegistry;
        public final String pypiIndex;
        public final boolean useChinaApkMirror;

        MirrorPreset(
                String id,
                String displayName,
                String ubuntuBaseDirUrl,
                String ubuntuPortsUrl,
                String npmRegistry,
                String pypiIndex,
                boolean useChinaApkMirror
        ) {
            this.id = id;
            this.displayName = displayName;
            this.ubuntuBaseDirUrl = ubuntuBaseDirUrl;
            this.ubuntuPortsUrl = ubuntuPortsUrl;
            this.npmRegistry = npmRegistry;
            this.pypiIndex = pypiIndex;
            this.useChinaApkMirror = useChinaApkMirror;
        }

        public static MirrorPreset fromId(String id) {
            if (id != null) {
                for (MirrorPreset m : values()) {
                    if (m.id.equals(id)) return m;
                }
            }
            return TUNA;
        }
    }

    public static class EnvStatus {
        public boolean suBinaryFound;
        public boolean rootGranted;
        public boolean termuxInstalled;
        public String termuxVersion = "";
        public boolean ubuntuInstalled;
        public String ubuntuRootfsPath = "";
        public boolean claudeInstalled;
        public String claudeVersion = "";
        public boolean claudeConfigured;

        public boolean isFullyReady() {
            return rootGranted && ubuntuInstalled && claudeInstalled;
        }

        public boolean isNonRootDegraded() {
            return !rootGranted;
        }
    }

    public static EnvStatus probe(Context context, boolean allowSuPrompt) {
        EnvStatus s = new EnvStatus();

        // 1. Check Termux installed via PackageManager (works with or without Root)
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(TERMUX_PKG, 0);
            s.termuxInstalled = true;
            s.termuxVersion = pi.versionName != null ? pi.versionName : "";
        } catch (PackageManager.NameNotFoundException ignored) {
            s.termuxInstalled = false;
        }

        // 2. Check su binary & Root grant
        String su = ShellProfile.resolveSuBinary();
        s.suBinaryFound = !"/system/bin/sh".equals(su);
        if (s.suBinaryFound && allowSuPrompt) {
            String probeCmd =
                    "echo ROOT_UID=$(id -u); "
                            + "ROOTFS=''; "
                            + "if [ -x '" + ROOTFS_TERMUX_PATH + "/bin/bash' ]; then ROOTFS='" + ROOTFS_TERMUX_PATH + "'; "
                            + "elif [ -x '" + ROOTFS_FALLBACK_PATH + "/bin/bash' ]; then ROOTFS='" + ROOTFS_FALLBACK_PATH + "'; fi; "
                            + "echo UBUNTU_PATH=$ROOTFS; "
                            + "if [ -n \"$ROOTFS\" ]; then "
                            + "  if [ -x \"$ROOTFS/usr/local/bin/claude\" ] || [ -x \"$ROOTFS/usr/bin/claude\" ]; then echo CLAUDE_OK=1; else echo CLAUDE_OK=0; fi; "
                            + "  if [ -s \"$ROOTFS/root/.claude/settings.json\" ]; then echo CLAUDE_CFG=1; else echo CLAUDE_CFG=0; fi; "
                            + "fi";

            String out = runProcessCapture(new String[]{su, "-mm", "-c", probeCmd}, 8);
            if (out != null && out.contains("ROOT_UID=0")) {
                s.rootGranted = true;
                for (String line : out.split("\n")) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("UBUNTU_PATH=")) {
                        String p = trimmed.substring("UBUNTU_PATH=".length()).trim();
                        if (!p.isEmpty()) {
                            s.ubuntuInstalled = true;
                            s.ubuntuRootfsPath = p;
                        }
                    } else if ("CLAUDE_OK=1".equals(trimmed)) {
                        s.claudeInstalled = true;
                    } else if ("CLAUDE_CFG=1".equals(trimmed)) {
                        s.claudeConfigured = true;
                    }
                }
            }
        }
        return s;
    }

    private static String runProcessCapture(String[] cmd, int timeoutSec) {
        Process p = null;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * Full automatic Root provisioning script run visibly inside an ExTerm terminal tab.
     * Idempotent: skips already-installed components, installs Termux (if missing),
     * downloads and configures Ubuntu 24.04 ARM64 with selected mirror, Node.js 22 LTS,
     * dev tools, native ARM64 Claude Code, and optional API credentials.
     */
    public static String buildRootAutoSetupScript(
            MirrorPreset mirror,
            boolean installTermuxIfMissing,
            String apiBaseUrl,
            String apiToken,
            String defaultModel
    ) {
        String apkPrimary = mirror.useChinaApkMirror ? TERMUX_APK_MIRROR : TERMUX_APK_GITHUB;
        String apkSecondary = TERMUX_APK_GITHUB;
        String safeBaseUrl = sanitizeSingleQuote(apiBaseUrl);
        String safeToken = sanitizeSingleQuote(apiToken);
        String safeModel = sanitizeSingleQuote(defaultModel);

        StringBuilder sb = new StringBuilder();
        sb.append("set -e\n");
        sb.append("export PATH=/debug_ramdisk:/sbin:/system/bin:/system/xbin:/data/data/com.termux/files/usr/bin\n");
        sb.append("echo '================================================='\n");
        sb.append("echo '  ExTerm WorkStation 一键全自动环境配置'\n");
        sb.append("echo '  当前镜像源: ").append(mirror.displayName).append("'\n");
        sb.append("echo '================================================='\n");
        sb.append("echo ''\n");

        // Helper downloader using curl or toybox/wget or python
        sb.append("download_file() {\n");
        sb.append("  URL=\"$1\"; DST=\"$2\"\n");
        sb.append("  if command -v curl >/dev/null 2>&1; then\n");
        sb.append("    curl -fL --connect-timeout 15 --retry 2 -o \"$DST\" \"$URL\"\n");
        sb.append("  elif [ -x /data/data/com.termux/files/usr/bin/curl ]; then\n");
        sb.append("    LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib /data/data/com.termux/files/usr/bin/curl -fL --connect-timeout 15 --retry 2 -o \"$DST\" \"$URL\"\n");
        sb.append("  elif command -v wget >/dev/null 2>&1; then\n");
        sb.append("    wget -O \"$DST\" \"$URL\"\n");
        sb.append("  else\n");
        sb.append("    echo '[错误] 系统缺少 curl/wget，请先通过向导安装 Termux'\n");
        sb.append("    return 1\n");
        sb.append("  fi\n");
        sb.append("}\n\n");

        // Step 1: Termux check & auto install
        if (installTermuxIfMissing) {
            sb.append("echo '[1/5] 检查 Termux...'\n");
            sb.append("if ! pm path com.termux >/dev/null 2>&1; then\n");
            sb.append("  echo '  -> 正在下载 Termux 官方 ARM64 安装包...'\n");
            sb.append("  TMP_APK=/data/local/tmp/termux_exterm.apk\n");
            sb.append("  rm -f \"$TMP_APK\"\n");
            sb.append("  download_file '").append(apkPrimary).append("' \"$TMP_APK\" || download_file '").append(apkSecondary).append("' \"$TMP_APK\"\n");
            sb.append("  echo '  -> 正在静默安装 Termux...'\n");
            sb.append("  pm install -r \"$TMP_APK\"\n");
            sb.append("  rm -f \"$TMP_APK\"\n");
            sb.append("  pm grant com.termux android.permission.POST_NOTIFICATIONS 2>/dev/null || true\n");
            sb.append("  appops set com.termux MANAGE_EXTERNAL_STORAGE allow 2>/dev/null || true\n");
            sb.append("  dumpsys deviceidle whitelist +com.termux >/dev/null 2>&1 || true\n");
            sb.append("  echo '  -> Termux 安装与授权完成'\n");
            sb.append("else\n");
            sb.append("  echo '  -> Termux 已安装，跳过'\n");
            sb.append("fi\n\n");
        }

        // Step 2: Determine Ubuntu rootfs path & download if missing
        sb.append("echo '[2/5] 检查 Ubuntu 24.04 ARM64 子系统...'\n");
        sb.append("if [ -d /data/data/com.termux ]; then\n");
        sb.append("  ROOTFS='").append(ROOTFS_TERMUX_PATH).append("'\n");
        sb.append("else\n");
        sb.append("  ROOTFS='").append(ROOTFS_FALLBACK_PATH).append("'\n");
        sb.append("fi\n");
        sb.append("if [ ! -x \"$ROOTFS/bin/bash\" ]; then\n");
        sb.append("  mkdir -p \"$ROOTFS\"\n");
        sb.append("  TARBALL=/data/local/tmp/ubuntu-base-arm64.tar.gz\n");
        sb.append("  rm -f \"$TARBALL\"\n");
        sb.append("  BASE_DIR='").append(mirror.ubuntuBaseDirUrl).append("'\n");
        sb.append("  echo '  -> 正在从镜像拉取 Ubuntu 24.04 ARM64 基础镜像...'\n");
        sb.append("  if ! download_file \"$BASE_DIR/ubuntu-base-24.04.5-base-arm64.tar.gz\" \"$TARBALL\"; then\n");
        sb.append("    echo '  -> 尝试自动探测最新 24.04 点版本...'\n");
        sb.append("    IDX=/data/local/tmp/ubu_idx.html\n");
        sb.append("    download_file \"$BASE_DIR/\" \"$IDX\"\n");
        sb.append("    FNAME=$(grep -oE 'ubuntu-base-24\\.04\\.[0-9]+-base-arm64\\.tar\\.gz' \"$IDX\" | sort -V | tail -n 1)\n");
        sb.append("    rm -f \"$IDX\"\n");
        sb.append("    [ -n \"$FNAME\" ] || { echo '[错误] 未找到 Ubuntu 24.04 ARM64 镜像文件'; exit 1; }\n");
        sb.append("    download_file \"$BASE_DIR/$FNAME\" \"$TARBALL\"\n");
        sb.append("  fi\n");
        sb.append("  echo '  -> 正在解压 Ubuntu 24.04 rootfs 到 '\"$ROOTFS\"\n");
        sb.append("  tar -xzf \"$TARBALL\" -C \"$ROOTFS\"\n");
        sb.append("  rm -f \"$TARBALL\"\n");
        sb.append("else\n");
        sb.append("  echo '  -> Ubuntu 24.04 子系统已就绪: '\"$ROOTFS\"\n");
        sb.append("fi\n\n");

        // Step 3: Mount & configure Android network groups + mirrors (inside private unshare -m namespace)
        sb.append("echo '[3/5] 挂载系统目录与配置国内高速镜像...'\n");
        sb.append("mkdir -p \"$ROOTFS/proc\" \"$ROOTFS/sys\" \"$ROOTFS/dev\" \"$ROOTFS/tmp\" \"$ROOTFS/sdcard\" \"$ROOTFS/termux\" \"$ROOTFS/root/.claude\" \"$ROOTFS/root/.pip\"\n");
        sb.append("is_mounted() { grep -Fq \" $1 \" /proc/self/mountinfo 2>/dev/null; }\n");
        sb.append("is_mounted \"$ROOTFS/proc\" || mount -t proc proc \"$ROOTFS/proc\"\n");
        sb.append("is_mounted \"$ROOTFS/sys\" || mount -t sysfs sysfs \"$ROOTFS/sys\"\n");
        sb.append("is_mounted \"$ROOTFS/dev\" || mount --bind /dev \"$ROOTFS/dev\"\n");
        sb.append("mkdir -p \"$ROOTFS/dev/pts\" \"$ROOTFS/dev/shm\" 2>/dev/null || true\n");
        sb.append("[ -d \"$ROOTFS/dev/pts\" ] && (is_mounted \"$ROOTFS/dev/pts\" || mount -t devpts devpts \"$ROOTFS/dev/pts\" -o gid=5,mode=620 2>/dev/null || true)\n");
        sb.append("[ -d \"$ROOTFS/dev/shm\" ] && (is_mounted \"$ROOTFS/dev/shm\" || mount -t tmpfs tmpfs \"$ROOTFS/dev/shm\" 2>/dev/null || true)\n");
        sb.append("is_mounted \"$ROOTFS/tmp\" || mount -t tmpfs tmpfs \"$ROOTFS/tmp\"\n");
        sb.append("[ -d /storage/emulated/0 ] && (is_mounted \"$ROOTFS/sdcard\" || mount --bind /storage/emulated/0 \"$ROOTFS/sdcard\")\n");
        sb.append("[ -d /data/data/com.termux/files/home ] && (is_mounted \"$ROOTFS/termux\" || mount --bind /data/data/com.termux/files/home \"$ROOTFS/termux\")\n");

        sb.append("printf 'nameserver 223.5.5.5\\nnameserver 119.29.29.29\\nnameserver 8.8.8.8\\n' > \"$ROOTFS/etc/resolv.conf\"\n");
        sb.append("grep -q '^aid_inet:' \"$ROOTFS/etc/group\" || echo 'aid_inet:x:3003:root,_apt' >> \"$ROOTFS/etc/group\"\n");
        sb.append("echo 'APT::Sandbox::User \"root\";' > \"$ROOTFS/etc/apt/apt.conf.d/99sandbox\"\n");
        sb.append("printf '[global]\\nindex-url = ").append(mirror.pypiIndex).append("\\n' > \"$ROOTFS/root/.pip/pip.conf\"\n");

        // Bootstrap ca-certificates over HTTP if needed, then switch to chosen mirror
        String httpApt = mirror.ubuntuPortsUrl.replace("https://", "http://");
        sb.append("if [ ! -f \"$ROOTFS/etc/ssl/certs/ca-certificates.crt\" ]; then\n");
        sb.append("  cat > \"$ROOTFS/etc/apt/sources.list\" <<'APT_EOF'\n");
        sb.append("deb ").append(httpApt).append(" noble main restricted universe multiverse\n");
        sb.append("deb ").append(httpApt).append(" noble-updates main restricted universe multiverse\n");
        sb.append("deb ").append(httpApt).append(" noble-security main restricted universe multiverse\n");
        sb.append("APT_EOF\n");
        sb.append("  rm -f \"$ROOTFS/etc/apt/sources.list.d/ubuntu.sources\"\n");
        sb.append("  chroot \"$ROOTFS\" /usr/bin/env -i HOME=/root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin DEBIAN_FRONTEND=noninteractive /bin/bash -c 'apt-get update && apt-get install -y --no-install-recommends ca-certificates curl gnupg'\n");
        sb.append("fi\n");
        sb.append("cat > \"$ROOTFS/etc/apt/sources.list\" <<'APT_EOF'\n");
        sb.append("deb ").append(mirror.ubuntuPortsUrl).append(" noble main restricted universe multiverse\n");
        sb.append("deb ").append(mirror.ubuntuPortsUrl).append(" noble-updates main restricted universe multiverse\n");
        sb.append("deb ").append(mirror.ubuntuPortsUrl).append(" noble-security main restricted universe multiverse\n");
        sb.append("APT_EOF\n");
        sb.append("rm -f \"$ROOTFS/etc/apt/sources.list.d/ubuntu.sources\"\n\n");

        // Step 4: Install base dev tools + Node.js 22 LTS + native ARM64 Claude Code
        sb.append("echo '[4/5] 安装基础开发工具、Node.js 与原生 ARM64 Claude Code...'\n");
        sb.append("chroot \"$ROOTFS\" /usr/bin/env -i HOME=/root USER=root TERM=xterm-256color LANG=C.UTF-8 DEBIAN_FRONTEND=noninteractive PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin /bin/bash -c '\n");
        sb.append("set -e\n");
        sb.append("if ! command -v git >/dev/null 2>&1 || ! command -v rg >/dev/null 2>&1 || ! command -v python3 >/dev/null 2>&1; then\n");
        sb.append("  apt-get update\n");
        sb.append("  apt-get install -y --no-install-recommends ca-certificates curl git vim ripgrep fd-find jq tmux python3 python3-pip build-essential openssh-client\n");
        sb.append("fi\n");
        sb.append("if ! command -v node >/dev/null 2>&1; then\n");
        sb.append("  echo \"  -> 安装 Node.js 22 LTS...\"\n");
        sb.append("  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -\n");
        sb.append("  apt-get install -y nodejs\n");
        sb.append("fi\n");
        sb.append("npm config set registry ").append(mirror.npmRegistry).append("\n");
        sb.append("if ! command -v claude >/dev/null 2>&1; then\n");
        sb.append("  echo \"  -> 安装 Claude Code (原生 Linux ARM64)...\"\n");
        sb.append("  npm install -g @anthropic-ai/claude-code\n");
        sb.append("else\n");
        sb.append("  echo \"  -> Claude Code 已安装: $(claude --version 2>/dev/null || true)\"\n");
        sb.append("fi\n");
        sb.append("if ! grep -q \"ubuntu-arm64\" /root/.bashrc 2>/dev/null; then\n");
        sb.append("  cat >> /root/.bashrc <<\"BASH_EOF\"\n");
        sb.append("export TERM=xterm-256color\n");
        sb.append("export LANG=C.UTF-8\n");
        sb.append("export LC_ALL=C.UTF-8\n");
        sb.append("alias ll=\"ls -la --color=auto\"\n");
        sb.append("alias ls=\"ls --color=auto\"\n");
        sb.append("alias cc=\"claude\"\n");
        sb.append("export PS1=\"\\[\\e]0;Ubuntu: \\w\\a\\]\\[\\e[1;32m\\](ubuntu-arm64)\\[\\e[0m\\] \\[\\e[1;34m\\]\\w\\[\\e[0m\\]# \"\n");
        sb.append("BASH_EOF\n");
        sb.append("fi\n");
        sb.append("'\n\n");

        // Step 5: Install Android host Root bridge, storage symlink, default CLAUDE.md, and optional API config
        sb.append("echo '[5/5] 写入容器环境说明、宿主机 Root 桥接与 Claude Code 配置...'\n");
        sb.append("mkdir -p \"$ROOTFS/usr/local/bin\" \"$ROOTFS/root/.claude\" \"$ROOTFS/storage/emulated\"\n");
        sb.append("ln -sfn /sdcard \"$ROOTFS/storage/emulated/0\"\n");
        sb.append("cat > \"$ROOTFS/usr/local/bin/android-root\" <<'ANDROID_ROOT_EOF'\n");
        sb.append(DEFAULT_ANDROID_ROOT_BRIDGE);
        sb.append("ANDROID_ROOT_EOF\n");
        sb.append("chmod 755 \"$ROOTFS/usr/local/bin/android-root\"\n");
        sb.append("if [ ! -s \"$ROOTFS/root/.claude/CLAUDE.md\" ]; then\n");
        sb.append("  cat > \"$ROOTFS/root/.claude/CLAUDE.md\" <<'CLAUDE_MD_EOF'\n");
        sb.append(DEFAULT_CLAUDE_MD);
        sb.append("CLAUDE_MD_EOF\n");
        sb.append("  chmod 644 \"$ROOTFS/root/.claude/CLAUDE.md\"\n");
        sb.append("  echo '  -> 已写入默认容器环境与宿主机 Root 认知至 /root/.claude/CLAUDE.md'\n");
        sb.append("fi\n");
        if (!safeBaseUrl.isEmpty() || !safeToken.isEmpty()) {
            sb.append("chroot \"$ROOTFS\" /usr/bin/env -i HOME=/root PATH=/usr/local/bin:/usr/bin:/bin python3 -c '\n");
            sb.append("import json, os\n");
            sb.append("p = \"/root/.claude/settings.json\"\n");
            sb.append("os.makedirs(os.path.dirname(p), exist_ok=True)\n");
            sb.append("d = json.load(open(p)) if os.path.exists(p) else {}\n");
            sb.append("env = d.get(\"env\", {})\n");
            if (!safeBaseUrl.isEmpty()) {
                sb.append("env[\"ANTHROPIC_BASE_URL\"] = \"").append(safeBaseUrl).append("\"\n");
            }
            if (!safeToken.isEmpty()) {
                sb.append("env[\"ANTHROPIC_AUTH_TOKEN\"] = \"").append(safeToken).append("\"\n");
            }
            if (!safeModel.isEmpty()) {
                sb.append("env[\"ANTHROPIC_MODEL\"] = \"").append(safeModel).append("\"\n");
            }
            sb.append("env.setdefault(\"CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC\", \"1\")\n");
            sb.append("d[\"env\"] = env\n");
            sb.append("json.dump(d, open(p, \"w\"), ensure_ascii=False, indent=2)\n");
            sb.append("print(\"  -> 已保存 API 配置至 /root/.claude/settings.json\")\n");
            sb.append("'\n");
        } else {
            sb.append("echo '  -> 保留现有 Claude 凭据（首次使用可直接输入 claude 登录或在菜单中配置）'\n");
        }

        sb.append("echo ''\n");
        sb.append("echo '================================================='\n");
        sb.append("echo '  全部配置完成！正在进入 Ubuntu 24.04 环境...'\n");
        sb.append("echo '  输入 claude 或 cc 即可启动 Claude Code'\n");
        sb.append("echo '================================================='\n");
        sb.append("exec chroot \"$ROOTFS\" /usr/bin/env -i HOME=/root USER=root LOGNAME=root TERM=xterm-256color COLORTERM=truecolor LANG=C.UTF-8 LC_ALL=C.UTF-8 PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin /usr/bin/setsid -cw /bin/sh -c 'cd /root; exec /bin/bash -l'\n");
        return sb.toString();
    }

    /**
     * Non-Root degraded fallback script for Termux + proot-distro Ubuntu 24.04 + Claude Code.
     * Copied automatically to clipboard so non-root users can paste once inside Termux!
     */
    public static String buildNonRootTermuxScript(
            MirrorPreset mirror,
            String apiBaseUrl,
            String apiToken,
            String defaultModel
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("pkg update -y && pkg install -y proot-distro curl git && ");
        sb.append("proot-distro install ubuntu || true; ");
        sb.append("proot-distro login ubuntu -- bash -lc '");
        sb.append("cat > /etc/apt/sources.list <<EOF\n");
        sb.append("deb ").append(mirror.ubuntuPortsUrl).append(" noble main restricted universe multiverse\n");
        sb.append("deb ").append(mirror.ubuntuPortsUrl).append(" noble-updates main restricted universe multiverse\n");
        sb.append("deb ").append(mirror.ubuntuPortsUrl).append(" noble-security main restricted universe multiverse\n");
        sb.append("EOF\n");
        sb.append("rm -f /etc/apt/sources.list.d/ubuntu.sources && ");
        sb.append("apt-get update && apt-get install -y ca-certificates curl git ripgrep python3 && ");
        sb.append("(command -v node >/dev/null || (curl -fsSL https://deb.nodesource.com/setup_22.x | bash - && apt-get install -y nodejs)) && ");
        sb.append("npm config set registry ").append(mirror.npmRegistry).append(" && ");
        sb.append("npm install -g @anthropic-ai/claude-code");
        String safeUrl = sanitizeSingleQuote(apiBaseUrl);
        String safeTok = sanitizeSingleQuote(apiToken);
        if (!safeUrl.isEmpty() || !safeTok.isEmpty()) {
            sb.append(" && mkdir -p ~/.claude && python3 -c \"import json,os;p=os.path.expanduser(\\\"~/.claude/settings.json\\\");d=json.load(open(p)) if os.path.exists(p) else {};e=d.get(\\\"env\\\",{});");
            if (!safeUrl.isEmpty()) sb.append("e[\\\"ANTHROPIC_BASE_URL\\\"]=\\\"").append(safeUrl).append("\\\";");
            if (!safeTok.isEmpty()) sb.append("e[\\\"ANTHROPIC_AUTH_TOKEN\\\"]=\\\"").append(safeTok).append("\\\";");
            String safeMod = sanitizeSingleQuote(defaultModel);
            if (!safeMod.isEmpty()) sb.append("e[\\\"ANTHROPIC_MODEL\\\"]=\\\"").append(safeMod).append("\\\";");
            sb.append("d[\\\"env\\\"]=e;json.dump(d,open(p,\\\"w\\\"),indent=2)\"");
        }
        sb.append(" && echo \"=== ExTerm 免 Root Ubuntu + Claude Code 配置完成 ===\"' && ");
        sb.append("echo 'alias ubuntu=\"proot-distro login ubuntu\"' >> ~/.bashrc && proot-distro login ubuntu");
        return sb.toString();
    }

    private static String sanitizeSingleQuote(String s) {
        if (s == null) return "";
        return s.trim().replace("'", "").replace("\"", "").replace("\n", "").replace("\r", "");
    }
}
