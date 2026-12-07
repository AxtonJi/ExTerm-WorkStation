package pku.axtonji.exterm.workstation;

import androidx.annotation.Nullable;

import java.io.File;

public enum ShellProfile {
    UBUNTU_CHROOT("ubuntu", "Ubuntu 24.04", R.drawable.ic_profile_ubuntu),
    CLAUDE_DIRECT("claude", "Claude Code", R.drawable.ic_profile_claude),
    TERMUX_NATIVE("termux", "Termux", R.drawable.ic_profile_shell),
    ANDROID_ROOT("android_root", "Android Shell", R.drawable.ic_profile_shell);

    public static final String UBUNTU_ROOTFS =
            "/data/data/com.termux/files/usr/var/lib/proot-distro/installed-rootfs/ubuntu";
    public static final String UBUNTU_ROOTFS_FALLBACK =
            "/data/local/exterm/ubuntu";

    public final String id;
    public final String displayName;
    public final int iconRes;

    ShellProfile(String id, String displayName, int iconRes) {
        this.id = id;
        this.displayName = displayName;
        this.iconRes = iconRes;
    }

    public static ShellProfile fromId(String id) {
        if (id != null) {
            for (ShellProfile p : values()) {
                if (p.id.equals(id)) {
                    return p;
                }
            }
        }
        return UBUNTU_CHROOT;
    }

    public static String resolveSuBinary() {
        String[] candidates = new String[]{
                "/debug_ramdisk/su",
                "/sbin/su",
                "/system/bin/su",
                "/system/xbin/su"
        };
        for (String path : candidates) {
            File f = new File(path);
            if (f.exists()) {
                return path;
            }
        }
        return "/system/bin/sh";
    }

    /**
     * Maps any Android host path (/storage/emulated/0/..., /sdcard/..., Termux home,
     * or Ubuntu rootfs host path) into the corresponding path inside Ubuntu 24.04 chroot.
     */
    public static String mapPathForUbuntu(@Nullable String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            return "/root";
        }
        String p = FolderPickerDialog.normalizePath(rawPath);
        if ("/storage/emulated/0".equals(p)) {
            return "/sdcard";
        }
        if (p.startsWith("/storage/emulated/0/")) {
            return "/sdcard/" + p.substring("/storage/emulated/0/".length());
        }
        if ("/data/data/com.termux/files/home".equals(p)) {
            return "/termux";
        }
        if (p.startsWith("/data/data/com.termux/files/home/")) {
            return "/termux/" + p.substring("/data/data/com.termux/files/home/".length());
        }
        if (p.startsWith(UBUNTU_ROOTFS + "/")) {
            return p.substring(UBUNTU_ROOTFS.length());
        }
        if (p.startsWith(UBUNTU_ROOTFS_FALLBACK + "/")) {
            return p.substring(UBUNTU_ROOTFS_FALLBACK.length());
        }
        return p;
    }

    /**
     * Maps logical paths (/sdcard/..., /root/..., /termux/...) to real Android host paths
     * for Termux and Android Shell.
     */
    public static String mapPathForHost(@Nullable String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            return "/storage/emulated/0";
        }
        String p = FolderPickerDialog.normalizePath(rawPath);
        if ("/sdcard".equals(p)) {
            return "/storage/emulated/0";
        }
        if (p.startsWith("/sdcard/")) {
            return "/storage/emulated/0/" + p.substring("/sdcard/".length());
        }
        if ("/termux".equals(p)) {
            return "/data/data/com.termux/files/home";
        }
        if (p.startsWith("/termux/")) {
            return "/data/data/com.termux/files/home/" + p.substring("/termux/".length());
        }
        if ("/root".equals(p) || p.startsWith("/root/")) {
            String rootfs = new File(UBUNTU_ROOTFS + "/bin/bash").exists()
                    ? UBUNTU_ROOTFS : UBUNTU_ROOTFS_FALLBACK;
            return rootfs + p;
        }
        return p;
    }

    private static String shSingleQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    public static class LaunchSpec {
        public final String executablePath;
        public final String cwd;
        public final String[] args;
        public final String[] env;

        public LaunchSpec(String executablePath, String cwd, String[] args, String[] env) {
            this.executablePath = executablePath;
            this.cwd = cwd;
            this.args = args;
            this.env = env;
        }
    }

    public static LaunchSpec buildCustomCommandSpec(String fallbackCwd, String script, boolean useRoot) {
        String su = resolveSuBinary();
        boolean hasSu = !"/system/bin/sh".equals(su);
        String[] env = new String[]{
                "TERM=xterm-256color",
                "COLORTERM=truecolor",
                "LANG=C.UTF-8",
                "HOME=" + fallbackCwd,
                "PATH=/debug_ramdisk:/sbin:/system/bin:/system/xbin"
        };
        if (useRoot && hasSu) {
            return new LaunchSpec(
                    su,
                    fallbackCwd,
                    new String[]{"su", "-mm", "-c", wrapInPrivateMountNamespace(script)},
                    env
            );
        }
        return new LaunchSpec(
                "/system/bin/sh",
                fallbackCwd,
                new String[]{"sh", "-c", script},
                env
        );
    }

    /**
     * Wraps a root shell script inside an isolated mount namespace (unshare -m)
     * with MS_SLAVE propagation so mounts NEVER leak into PID 1 (init) or trigger
     * Android MS_SHARED exponential mount multiplication.
     */
    public static String wrapInPrivateMountNamespace(String innerScript) {
        StringBuilder body = new StringBuilder();
        body.append("RSLAVE_OK=0\n");
        body.append("for BB in /data/adb/magisk/busybox /data/adb/ksu/bin/busybox /data/adb/ap/bin/busybox; do\n");
        body.append("  if [ -x \"$BB\" ] && \"$BB\" mount --make-rslave / 2>/dev/null; then RSLAVE_OK=1; break; fi\n");
        body.append("done\n");
        body.append("if [ \"$RSLAVE_OK\" -eq 0 ]; then\n");
        body.append("  mount --make-rslave / 2>/dev/null || mount -o remount,rslave / 2>/dev/null || true\n");
        body.append("fi\n");
        body.append(innerScript);

        String escaped = body.toString().replace("'", "'\\''");
        StringBuilder sb = new StringBuilder();
        sb.append("UNSHARE=''\n");
        sb.append("if [ -x /system/bin/unshare ]; then UNSHARE=/system/bin/unshare\n");
        sb.append("elif [ -x /data/adb/magisk/busybox ]; then UNSHARE='/data/adb/magisk/busybox unshare'\n");
        sb.append("elif [ -x /data/adb/ksu/bin/busybox ]; then UNSHARE='/data/adb/ksu/bin/busybox unshare'\n");
        sb.append("elif [ -x /data/adb/ap/bin/busybox ]; then UNSHARE='/data/adb/ap/bin/busybox unshare'\n");
        sb.append("fi\n");
        sb.append("if [ -z \"$UNSHARE\" ]; then\n");
        sb.append("  echo '[ExTerm] 缺少 unshare 工具，已跳过隔离挂载以保护系统'\n");
        sb.append("  exec /system/bin/sh\n");
        sb.append("fi\n");
        sb.append("exec $UNSHARE -m /system/bin/sh -c '").append(escaped).append("'\n");
        return sb.toString();
    }

    public LaunchSpec buildLaunchSpec(String fallbackCwd) {
        return buildLaunchSpec(fallbackCwd, null);
    }

    public LaunchSpec buildLaunchSpec(String fallbackCwd, @Nullable String startDir) {
        String su = resolveSuBinary();
        boolean hasSu = !"/system/bin/sh".equals(su);
        String[] env = new String[]{
                "TERM=xterm-256color",
                "COLORTERM=truecolor",
                "LANG=C.UTF-8",
                "HOME=" + fallbackCwd,
                "PATH=/debug_ramdisk:/sbin:/system/bin:/system/xbin"
        };

        if (!hasSu) {
            String hostStart = (startDir != null && !startDir.trim().isEmpty())
                    ? mapPathForHost(startDir) : fallbackCwd;
            String cdPrefix = "cd " + shSingleQuote(hostStart) + " 2>/dev/null || true; ";
            return new LaunchSpec(
                    "/system/bin/sh",
                    fallbackCwd,
                    new String[]{
                            "sh",
                            "-c",
                            cdPrefix
                                    + "echo '[ExTerm] 当前设备未检测到 Root，已降级为本地 Shell 模式。';"
                                    + "echo '[提示] 点击顶部菜单 ▾ -> 环境配置，可一键下载 Termux 并配置免 Root Ubuntu 与 Claude Code。';"
                                    + "echo ''; export PS1='[exterm \\w]$ '; exec /system/bin/sh"
                    },
                    env
            );
        }

        switch (this) {
            case UBUNTU_CHROOT:
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", wrapInPrivateMountNamespace(buildUbuntuChrootScript(null, startDir))},
                        env
                );
            case CLAUDE_DIRECT:
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", wrapInPrivateMountNamespace(buildUbuntuChrootScript("claude; exec /bin/bash -l", startDir))},
                        env
                );
            case TERMUX_NATIVE:
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", buildTermuxScript(startDir)},
                        env
                );
            case ANDROID_ROOT:
            default: {
                String target = (startDir != null && !startDir.trim().isEmpty())
                        ? mapPathForHost(startDir) : "/storage/emulated/0";
                String cmd = "cd " + shSingleQuote(target)
                        + " 2>/dev/null || cd /storage/emulated/0 2>/dev/null || cd /; "
                        + "export CDPATH='.:/storage/emulated/0:/'; "
                        + "export PS1='[root@android \\w]# '; exec /system/bin/sh";
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", cmd},
                        env
                );
            }
        }
    }

    private static String buildUbuntuChrootScript(@Nullable String initialCommand, @Nullable String startDir) {
        StringBuilder sb = new StringBuilder();
        sb.append("ROOTFS='").append(UBUNTU_ROOTFS).append("'\n");
        sb.append("if [ ! -x \"$ROOTFS/bin/bash\" ] && [ -x '").append(UBUNTU_ROOTFS_FALLBACK).append("/bin/bash' ]; then\n");
        sb.append("  ROOTFS='").append(UBUNTU_ROOTFS_FALLBACK).append("'\n");
        sb.append("fi\n");
        sb.append("if [ ! -x \"$ROOTFS/bin/bash\" ]; then\n");
        sb.append("  echo '[ExTerm] 尚未安装 Ubuntu 24.04 子系统。'\n");
        sb.append("  echo '[提示] 请点击顶部 ▾ -> 环境配置，选择国内镜像一键全自动安装 Termux、Ubuntu 与 Claude Code。'\n");
        sb.append("  echo ''\n");
        sb.append("  export PS1='[root@android \\w]# '\n");
        sb.append("  exec /system/bin/sh\n");
        sb.append("fi\n");
        sb.append("mkdir -p \"$ROOTFS/proc\" \"$ROOTFS/sys\" \"$ROOTFS/dev\" \"$ROOTFS/tmp\" \"$ROOTFS/sdcard\" \"$ROOTFS/termux\"\n");
        sb.append("is_mounted() { grep -Fq \" $1 \" /proc/self/mountinfo 2>/dev/null; }\n");
        sb.append("is_mounted \"$ROOTFS/proc\" || mount -t proc proc \"$ROOTFS/proc\"\n");
        sb.append("is_mounted \"$ROOTFS/sys\" || mount -t sysfs sysfs \"$ROOTFS/sys\"\n");
        sb.append("is_mounted \"$ROOTFS/dev\" || mount --bind /dev \"$ROOTFS/dev\"\n");
        sb.append("mkdir -p \"$ROOTFS/dev/pts\" \"$ROOTFS/dev/shm\" 2>/dev/null || true\n");
        sb.append("[ -d \"$ROOTFS/dev/pts\" ] && (is_mounted \"$ROOTFS/dev/pts\" || mount -t devpts devpts \"$ROOTFS/dev/pts\" -o gid=5,mode=620 2>/dev/null || true)\n");
        sb.append("[ -d \"$ROOTFS/dev/shm\" ] && (is_mounted \"$ROOTFS/dev/shm\" || mount -t tmpfs tmpfs \"$ROOTFS/dev/shm\" 2>/dev/null || true)\n");
        sb.append("is_mounted \"$ROOTFS/tmp\" || mount -t tmpfs tmpfs \"$ROOTFS/tmp\"\n");
        sb.append("[ -d /storage/emulated/0 ] && (is_mounted \"$ROOTFS/sdcard\" || mount --bind /storage/emulated/0 \"$ROOTFS/sdcard\")\n");
        sb.append("mkdir -p \"$ROOTFS/storage/emulated\" 2>/dev/null && ln -sfn /sdcard \"$ROOTFS/storage/emulated/0\" 2>/dev/null || true\n");
        sb.append("[ -d /data/data/com.termux/files/home ] && (is_mounted \"$ROOTFS/termux\" || mount --bind /data/data/com.termux/files/home \"$ROOTFS/termux\")\n");

        // Seamless shortcut symlinks so `cd sdcard`, `cd download`, `cd Download`, `cd documents`, `cd pictures`, `cd termux` work effortlessly!
        sb.append("mklink() { [ ! -e \"$1\" ] || [ -L \"$1\" ] && ln -sfn \"$2\" \"$1\" 2>/dev/null || true; }\n");
        sb.append("mklink \"$ROOTFS/download\" /sdcard/Download\n");
        sb.append("mklink \"$ROOTFS/Download\" /sdcard/Download\n");
        sb.append("mklink \"$ROOTFS/root/sdcard\" /sdcard\n");
        sb.append("mklink \"$ROOTFS/root/download\" /sdcard/Download\n");
        sb.append("mklink \"$ROOTFS/root/Download\" /sdcard/Download\n");
        sb.append("mklink \"$ROOTFS/root/documents\" /sdcard/Documents\n");
        sb.append("mklink \"$ROOTFS/root/Documents\" /sdcard/Documents\n");
        sb.append("mklink \"$ROOTFS/root/pictures\" /sdcard/Pictures\n");
        sb.append("mklink \"$ROOTFS/root/Pictures\" /sdcard/Pictures\n");
        sb.append("mklink \"$ROOTFS/root/dcim\" /sdcard/DCIM\n");
        sb.append("mklink \"$ROOTFS/root/termux\" /termux\n");

        // Interactive-only CDPATH in /etc/profile.d so `cd download` / `cd sdcard` works from ANY directory without affecting scripts
        sb.append("if [ -d \"$ROOTFS/etc/profile.d\" ] && [ ! -f \"$ROOTFS/etc/profile.d/exterm-paths.sh\" ]; then\n");
        sb.append("  printf 'case $- in *i*) CDPATH=\".:/root:/sdcard\";; esac\\n' > \"$ROOTFS/etc/profile.d/exterm-paths.sh\" 2>/dev/null || true\n");
        sb.append("fi\n");

        sb.append("if [ ! -s \"$ROOTFS/etc/resolv.conf\" ]; then\n");
        sb.append("  printf 'nameserver 223.5.5.5\\nnameserver 8.8.8.8\\n' > \"$ROOTFS/etc/resolv.conf\"\n");
        sb.append("fi\n");
        sb.append("exec chroot \"$ROOTFS\" /usr/bin/env -i ")
                .append("HOME=/root USER=root LOGNAME=root ")
                .append("TERM=xterm-256color COLORTERM=truecolor ")
                .append("LANG=C.UTF-8 LC_ALL=C.UTF-8 ")
                .append("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin ");

        String ubuntuTarget = mapPathForUbuntu(startDir);
        String cdCmd = "cd " + shSingleQuote(ubuntuTarget) + " 2>/dev/null || cd /root 2>/dev/null || true; ";
        String innerCmd;
        if (initialCommand != null && !initialCommand.isEmpty()) {
            innerCmd = cdCmd + initialCommand;
        } else {
            innerCmd = cdCmd + "exec /bin/bash -l";
        }
        String escapedInner = innerCmd.replace("'", "'\\''");
        sb.append("/bin/sh -c 'if [ -x /usr/bin/setsid ]; then exec /usr/bin/setsid -cw /bin/sh -c \"")
                .append(escapedInner.replace("\"", "\\\""))
                .append("\"; else ")
                .append(escapedInner)
                .append("; fi'\n");
        return sb.toString();
    }

    private static String buildTermuxScript(@Nullable String startDir) {
        String targetDir = (startDir != null && !startDir.trim().isEmpty())
                ? mapPathForHost(startDir) : null;
        StringBuilder sb = new StringBuilder();
        sb.append("TDIR=/data/data/com.termux/files\n");
        sb.append("if [ ! -x \"$TDIR/usr/bin/bash\" ]; then\n");
        sb.append("  echo '[ExTerm] 未检测到 Termux 环境，请先在 ▾ -> 环境配置 中一键安装 Termux。'\n");
        sb.append("  exec /system/bin/sh\n");
        sb.append("fi\n");
        sb.append("TUID=$(stat -c %u /data/data/com.termux)\n");
        sb.append("mklink() { [ ! -e \"$1\" ] || [ -L \"$1\" ] && ln -sfn \"$2\" \"$1\" 2>/dev/null || true; }\n");
        sb.append("mklink \"$TDIR/home/sdcard\" /storage/emulated/0\n");
        sb.append("mklink \"$TDIR/home/download\" /storage/emulated/0/Download\n");
        sb.append("mklink \"$TDIR/home/Download\" /storage/emulated/0/Download\n");
        sb.append("mklink \"$TDIR/home/documents\" /storage/emulated/0/Documents\n");
        sb.append("mklink \"$TDIR/home/pictures\" /storage/emulated/0/Pictures\n");
        sb.append("export HOME=\"$TDIR/home\"\n");
        sb.append("export PREFIX=\"$TDIR/usr\"\n");
        sb.append("export TMPDIR=\"$TDIR/usr/tmp\"\n");
        sb.append("export PATH=\"$TDIR/usr/bin:$PATH\"\n");
        sb.append("export LD_LIBRARY_PATH=\"$TDIR/usr/lib\"\n");
        sb.append("export TERM=xterm-256color\n");
        sb.append("export COLORTERM=truecolor\n");
        sb.append("export LANG=en_US.UTF-8\n");

        String cdTarget = (targetDir != null) ? shSingleQuote(targetDir) : "$HOME";
        String inner = "export HOME=$HOME PREFIX=$PREFIX TMPDIR=$TMPDIR PATH=$TDIR/usr/bin:/system/bin "
                + "LD_LIBRARY_PATH=$TDIR/usr/lib TERM=xterm-256color COLORTERM=truecolor LANG=en_US.UTF-8; "
                + "cd " + cdTarget + " 2>/dev/null || cd $HOME; "
                + "exec $TDIR/usr/bin/bash -l";
        sb.append("exec su \"$TUID\" -c \"").append(inner.replace("\"", "\\\"")).append("\"\n");
        return sb.toString();
    }
}
