package pku.axtonji.exterm.workstation;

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
            return new LaunchSpec(
                    "/system/bin/sh",
                    fallbackCwd,
                    new String[]{
                            "sh",
                            "-c",
                            "echo '[ExTerm] 当前设备未检测到 Root，已降级为本地 Shell 模式。';"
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
                        new String[]{"su", "-mm", "-c", wrapInPrivateMountNamespace(buildUbuntuChrootScript(null))},
                        env
                );
            case CLAUDE_DIRECT:
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", wrapInPrivateMountNamespace(buildUbuntuChrootScript("claude; exec /bin/bash -l"))},
                        env
                );
            case TERMUX_NATIVE:
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", buildTermuxScript()},
                        env
                );
            case ANDROID_ROOT:
            default:
                return new LaunchSpec(
                        su,
                        fallbackCwd,
                        new String[]{"su", "-mm", "-c", "cd /storage/emulated/0 2>/dev/null || cd /; export PS1='[root@android \\w]# '; exec /system/bin/sh"},
                        env
                );
        }
    }

    private static String buildUbuntuChrootScript(String initialCommand) {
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
        sb.append("if [ ! -s \"$ROOTFS/etc/resolv.conf\" ]; then\n");
        sb.append("  printf 'nameserver 223.5.5.5\\nnameserver 8.8.8.8\\n' > \"$ROOTFS/etc/resolv.conf\"\n");
        sb.append("fi\n");
        sb.append("exec chroot \"$ROOTFS\" /usr/bin/env -i ")
                .append("HOME=/root USER=root LOGNAME=root ")
                .append("TERM=xterm-256color COLORTERM=truecolor ")
                .append("LANG=C.UTF-8 LC_ALL=C.UTF-8 ")
                .append("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin ");
        String innerCmd;
        if (initialCommand != null && !initialCommand.isEmpty()) {
            innerCmd = "cd /root 2>/dev/null || true; " + initialCommand;
        } else {
            innerCmd = "cd /root 2>/dev/null || true; exec /bin/bash -l";
        }
        String escapedInner = innerCmd.replace("'", "'\\''");
        sb.append("/bin/sh -c 'if [ -x /usr/bin/setsid ]; then exec /usr/bin/setsid -cw /bin/sh -c \"")
                .append(escapedInner.replace("\"", "\\\""))
                .append("\"; else ")
                .append(escapedInner)
                .append("; fi'\n");
        return sb.toString();
    }

    private static String buildTermuxScript() {
        return "TDIR=/data/data/com.termux/files\n"
                + "if [ ! -x \"$TDIR/usr/bin/bash\" ]; then\n"
                + "  echo '[ExTerm] 未检测到 Termux 环境，请先在 ▾ -> 环境配置 中一键安装 Termux。'\n"
                + "  exec /system/bin/sh\n"
                + "fi\n"
                + "TUID=$(stat -c %u /data/data/com.termux)\n"
                + "export HOME=\"$TDIR/home\"\n"
                + "export PREFIX=\"$TDIR/usr\"\n"
                + "export TMPDIR=\"$TDIR/usr/tmp\"\n"
                + "export PATH=\"$TDIR/usr/bin:$PATH\"\n"
                + "export LD_LIBRARY_PATH=\"$TDIR/usr/lib\"\n"
                + "export TERM=xterm-256color\n"
                + "export COLORTERM=truecolor\n"
                + "export LANG=en_US.UTF-8\n"
                + "cd \"$HOME\" 2>/dev/null || cd /\n"
                + "exec su \"$TUID\" -c \"export HOME=$HOME PREFIX=$PREFIX TMPDIR=$TMPDIR PATH=$TDIR/usr/bin:/system/bin LD_LIBRARY_PATH=$TDIR/usr/lib TERM=xterm-256color COLORTERM=truecolor LANG=en_US.UTF-8; cd $HOME; exec $TDIR/usr/bin/bash -l\"\n";
    }
}
