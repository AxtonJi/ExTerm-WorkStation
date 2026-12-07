package pku.axtonji.exterm.workstation;

import java.util.Properties;

public enum TerminalTheme {
    WIN11_DARK(
            "win11_dark",
            "Windows 深色",
            0xFF202020,
            0xFF0C0C0C,
            0xFF2C2C2C,
            0xFF2E2E2E,
            0xFFF3F3F3,
            0xFFA0A0A0,
            0xFF60CDFF,
            0xFF181818,
            "#CCCCCC",
            "#0C0C0C",
            "#FFFFFF",
            new String[]{
                    "#0C0C0C", "#C50F1F", "#13A10E", "#C19C00",
                    "#0037DA", "#881798", "#3A96DD", "#CCCCCC",
                    "#767676", "#E74856", "#16C60C", "#F9F1A5",
                    "#3B78FF", "#B4009E", "#61D6D6", "#F2F2F2"
            }
    ),
    POWERSHELL_BLUE(
            "powershell_blue",
            "PowerShell 蓝",
            0xFF001736,
            0xFF012456,
            0xFF0A2E5C,
            0xFF174178,
            0xFFFFFFFF,
            0xFF9CB4D4,
            0xFF60CDFF,
            0xFF001B40,
            "#EEEDF0",
            "#012456",
            "#FFFFFF",
            new String[]{
                    "#0C0C0C", "#C50F1F", "#13A10E", "#C19C00",
                    "#0037DA", "#881798", "#3A96DD", "#CCCCCC",
                    "#767676", "#E74856", "#16C60C", "#F9F1A5",
                    "#3B78FF", "#B4009E", "#61D6D6", "#F2F2F2"
            }
    ),
    ONE_HALF_DARK(
            "one_half_dark",
            "One Half Dark",
            0xFF21252B,
            0xFF282C34,
            0xFF2F343D,
            0xFF353B45,
            0xFFDCDFE4,
            0xFF8B92A0,
            0xFF61AFEF,
            0xFF1E2227,
            "#DCDFE4",
            "#282C34",
            "#A3B3CC",
            new String[]{
                    "#282C34", "#E06C75", "#98C379", "#E5C07B",
                    "#61AFEF", "#C678DD", "#56B6C2", "#DCDFE4",
                    "#5A6374", "#E06C75", "#98C379", "#E5C07B",
                    "#61AFEF", "#C678DD", "#56B6C2", "#FFFFFF"
            }
    ),
    UBUNTU_YARU(
            "ubuntu_yaru",
            "Ubuntu",
            0xFF241422,
            0xFF300A24,
            0xFF3B1E35,
            0xFF4A2843,
            0xFFFFFFFF,
            0xFFBCA5B8,
            0xFFE95420,
            0xFF220A1B,
            "#EEEEEC",
            "#300A24",
            "#FFFFFF",
            new String[]{
                    "#2E3436", "#CC0000", "#4E9A06", "#C4A000",
                    "#3465A4", "#75507B", "#06989A", "#D3D7CF",
                    "#555753", "#EF2929", "#8AE234", "#FCE94F",
                    "#729FCF", "#AD7FA8", "#34E2E2", "#EEEEEC"
            }
    );

    public final String id;
    public final String displayName;
    public final int tabStripBg;
    public final int terminalBg;
    public final int tabHoverBg;
    public final int dividerColor;
    public final int activeTextColor;
    public final int inactiveTextColor;
    public final int accentColor;
    public final int extraKeysBg;
    public final String foregroundHex;
    public final String backgroundHex;
    public final String cursorHex;
    public final String[] paletteHex;

    TerminalTheme(
            String id,
            String displayName,
            int tabStripBg,
            int terminalBg,
            int tabHoverBg,
            int dividerColor,
            int activeTextColor,
            int inactiveTextColor,
            int accentColor,
            int extraKeysBg,
            String foregroundHex,
            String backgroundHex,
            String cursorHex,
            String[] paletteHex
    ) {
        this.id = id;
        this.displayName = displayName;
        this.tabStripBg = tabStripBg;
        this.terminalBg = terminalBg;
        this.tabHoverBg = tabHoverBg;
        this.dividerColor = dividerColor;
        this.activeTextColor = activeTextColor;
        this.inactiveTextColor = inactiveTextColor;
        this.accentColor = accentColor;
        this.extraKeysBg = extraKeysBg;
        this.foregroundHex = foregroundHex;
        this.backgroundHex = backgroundHex;
        this.cursorHex = cursorHex;
        this.paletteHex = paletteHex;
    }

    public static TerminalTheme fromId(String id) {
        if (id != null) {
            for (TerminalTheme t : values()) {
                if (t.id.equals(id)) {
                    return t;
                }
            }
        }
        return WIN11_DARK;
    }

    public Properties toColorProperties() {
        Properties props = new Properties();
        props.setProperty("foreground", foregroundHex);
        props.setProperty("background", backgroundHex);
        props.setProperty("cursor", cursorHex);
        for (int i = 0; i < paletteHex.length; i++) {
            props.setProperty("color" + i, paletteHex[i]);
        }
        return props;
    }
}
