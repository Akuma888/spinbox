package com.spinbox.player.ui;

/** A palette for the whole device: body, wheel and the LCD. All original. */
public final class Theme {
    public final String name;
    public int body, bodyLight, bodyShadow;
    public int wheel, wheelTex, wheelLight, wheelShadow, wheelPressed, wheelLabel;
    public int center, centerLight, centerShadow, gap, dragDot;
    public int bezel, lcdBg, lcdInk, lcdDim, lcdHiBg, lcdHiInk, lcdShade;
    public int wordmark;
    public boolean scanlines;
    /** Body finish: 0 plain, 1 brushed steel, 2 circuit board seen through tinted plastic. */
    public int texture;
    /** Body texture colour (streaks / traces). */
    public int bodyTex;
    /** If non-zero, the LCD background fades from lcdBg (top) to this (bottom). */
    public int lcdBg2;
    /** Draw the screen at full resolution in the REFRESH style (ported Rockbox theme). */
    public boolean hires;
    /** With hires: draw the TAPE style (ported retroTape theme) instead of REFRESH. */
    public boolean tapeSkin;

    private Theme(String name) { this.name = name; }

    /** Matte charcoal shell, green-gray reflective LCD. */
    public static final Theme BRICK = new Theme("BRICK");
    /** Black shell, magenta/cyan glowing rims, deep blue CRT screen. */
    public static final Theme NEON = new Theme("NEON ARCADE");

    /** Brushed steel body, deep blue gradient screen with amber text: a 90s weather channel. */
    public static final Theme WEATHER = new Theme("WEATHER 95");
    /** Translucent purple plastic with a circuit board inside, black and white LCD. */
    public static final Theme GRAPE = new Theme("CANDY GRAPE");
    /** Translucent lime plastic with a circuit board inside, black and white LCD. */
    public static final Theme LIME = new Theme("CANDY LIME");

    /** Graphite body; the screen uses the REFRESH style (port of the Rockbox theme "iPod reFresh Four" by Ciprian Dragu, CC BY-SA 3.0). */
    public static final Theme REFRESH = new Theme("REFRESH");

    /** Brushed-steel deck; the screen uses the TAPE style (port of "retroTape" v3.0 by Humberto Santana, CC BY-SA 3.0). */
    public static final Theme TAPE = new Theme("TAPE");

    public static final Theme[] ALL = {BRICK, NEON, WEATHER, GRAPE, LIME, REFRESH, TAPE};

    static {
        Theme t = BRICK;
        t.body = 0xFF2F3134; t.bodyLight = 0xFF484B50; t.bodyShadow = 0xFF1B1C1E;
        t.wheel = 0xFF3B3E43; t.wheelTex = 0xFF42454B; t.wheelLight = 0xFF565A60; t.wheelShadow = 0xFF25272A;
        t.wheelPressed = 0xFF4C5644; t.wheelLabel = 0xFFB9BEC4;
        t.center = 0xFF34373B; t.centerLight = 0xFF50545A; t.centerShadow = 0xFF1F2023;
        t.gap = 0xFF151617; t.dragDot = 0xFFA3B18A;
        t.bezel = 0xFF1E2022; t.lcdBg = 0xFFA3B18A; t.lcdInk = 0xFF263020; t.lcdDim = 0xFF66744F;
        t.lcdHiBg = 0xFF3A4630; t.lcdHiInk = 0xFFB7C59C; t.lcdShade = 0xFF8C9A74;
        t.wordmark = 0xFF5C6066; t.scanlines = false;

        t = NEON;
        t.body = 0xFF0E0E16; t.bodyLight = 0xFF2A1F3D; t.bodyShadow = 0xFF050508;
        t.wheel = 0xFF17172A; t.wheelTex = 0xFF1E1E36; t.wheelLight = 0xFFFF3EA5; t.wheelShadow = 0xFF36E2F0;
        t.wheelPressed = 0xFF3A1550; t.wheelLabel = 0xFF36E2F0;
        t.center = 0xFF141428; t.centerLight = 0xFF36E2F0; t.centerShadow = 0xFFFF3EA5;
        t.gap = 0xFF050508; t.dragDot = 0xFFFFE14D;
        t.bezel = 0xFF2A1F3D; t.lcdBg = 0xFF07142E; t.lcdInk = 0xFF7FF3FF; t.lcdDim = 0xFF2F6C9A;
        t.lcdHiBg = 0xFFFF3EA5; t.lcdHiInk = 0xFF0A0A14; t.lcdShade = 0xFF173A6B;
        t.wordmark = 0xFFFF3EA5; t.scanlines = true;

        t = WEATHER;
        t.body = 0xFF8D939B; t.bodyLight = 0xFFB9BFC6; t.bodyShadow = 0xFF5B6168; t.texture = 1; t.bodyTex = 0xFF7F858D;
        t.wheel = 0xFF6E747C; t.wheelTex = 0xFF787E86; t.wheelLight = 0xFFC9CED4; t.wheelShadow = 0xFF474C52;
        t.wheelPressed = 0xFF2A4C8C; t.wheelLabel = 0xFF16203A;
        t.center = 0xFF7D838B; t.centerLight = 0xFFD0D5DA; t.centerShadow = 0xFF4A4F55;
        t.gap = 0xFF33373C; t.dragDot = 0xFFFFB000;
        t.bezel = 0xFF20252C; t.lcdBg = 0xFF15266A; t.lcdBg2 = 0xFF2F5CC2; t.lcdInk = 0xFFFFC21A; t.lcdDim = 0xFFC08A22;
        t.lcdHiBg = 0xFFFFC21A; t.lcdHiInk = 0xFF101C4E; t.lcdShade = 0xFF4069C6;
        t.wordmark = 0xFF3A3F46;

        t = GRAPE;
        t.body = 0xFF6B3FA0; t.bodyLight = 0xFF9C72D2; t.bodyShadow = 0xFF41226B; t.texture = 2; t.bodyTex = 0xFF5A3289;
        t.wheel = 0xFFDCD3EA; t.wheelTex = 0xFFE6DFF1; t.wheelLight = 0xFFFFFFFF; t.wheelShadow = 0xFFA897C2;
        t.wheelPressed = 0xFFB8A2DE; t.wheelLabel = 0xFF5A3388;
        t.center = 0xFFE3DBEF; t.centerLight = 0xFFFFFFFF; t.centerShadow = 0xFFA897C2;
        t.gap = 0xFF41226B; t.dragDot = 0xFFFFE14D;
        t.bezel = 0xFF111114; t.lcdBg = 0xFF0B0B0F; t.lcdInk = 0xFFF2F2F2; t.lcdDim = 0xFF8A8A92;
        t.lcdHiBg = 0xFFF2F2F2; t.lcdHiInk = 0xFF0B0B0F; t.lcdShade = 0xFF3A3A44;
        t.wordmark = 0xFFD8C7F0;

        t = LIME;
        t.body = 0xFF5DAE2E; t.bodyLight = 0xFF92D861; t.bodyShadow = 0xFF3A7418; t.texture = 2; t.bodyTex = 0xFF4C9622;
        t.wheel = 0xFFDDEBD3; t.wheelTex = 0xFFE6F1DE; t.wheelLight = 0xFFFFFFFF; t.wheelShadow = 0xFF9DB98A;
        t.wheelPressed = 0xFFB4D99A; t.wheelLabel = 0xFF2F6A12;
        t.center = 0xFFE3EFDB; t.centerLight = 0xFFFFFFFF; t.centerShadow = 0xFF9DB98A;
        t.gap = 0xFF2C5A12; t.dragDot = 0xFFFF5FA2;
        t.bezel = 0xFF111114; t.lcdBg = 0xFF0B0B0F; t.lcdInk = 0xFFF2F2F2; t.lcdDim = 0xFF8A8A92;
        t.lcdHiBg = 0xFFF2F2F2; t.lcdHiInk = 0xFF0B0B0F; t.lcdShade = 0xFF3A3A44;
        t.wordmark = 0xFFE5F7D2;

        t = REFRESH;
        t.body = 0xFF1E2124; t.bodyLight = 0xFF3A3F45; t.bodyShadow = 0xFF0E1012; t.texture = 0;
        t.wheel = 0xFF2A2E33; t.wheelTex = 0xFF30353B; t.wheelLight = 0xFF4A5057; t.wheelShadow = 0xFF181A1D;
        t.wheelPressed = 0xFF1C6676; t.wheelLabel = 0xFFE6EEF0;
        t.center = 0xFF26292E; t.centerLight = 0xFF454B52; t.centerShadow = 0xFF141618;
        t.gap = 0xFF0E1012; t.dragDot = 0xFF2592AA;
        t.bezel = 0xFF050607; t.lcdBg = 0xFF0E3B45; t.lcdBg2 = 0xFF0B4F4A; t.lcdInk = 0xFFFFFFFF; t.lcdDim = 0xFF9FD3DC;
        t.lcdHiBg = 0xFF2592AA; t.lcdHiInk = 0xFFFFFFFF; t.lcdShade = 0xFF1C6676;
        t.wordmark = 0xFF4A5057; t.hires = true;

        t = TAPE;
        t.body = 0xFFA9ADB2; t.bodyLight = 0xFFD3D6DA; t.bodyShadow = 0xFF6E7277; t.texture = 1; t.bodyTex = 0xFF9A9EA3;
        t.wheel = 0xFF5D6166; t.wheelTex = 0xFF676B70; t.wheelLight = 0xFF9FA3A8; t.wheelShadow = 0xFF34373A;
        t.wheelPressed = 0xFF30A1ED; t.wheelLabel = 0xFFF0F0F0;
        t.center = 0xFF6A6E73; t.centerLight = 0xFFB4B8BC; t.centerShadow = 0xFF3A3D40;
        t.gap = 0xFF2A2C2E; t.dragDot = 0xFFF0D202;
        t.bezel = 0xFF1C1C1C; t.lcdBg = 0xFFF6F6F4; t.lcdInk = 0xFF393939; t.lcdDim = 0xFF8A8A8A;
        t.lcdHiBg = 0xFF43A9ED; t.lcdHiInk = 0xFF292929; t.lcdShade = 0xFFD9D6CC;
        t.wordmark = 0xFF4A4E53; t.hires = true; t.tapeSkin = true;
    }

    public static int indexOf(Theme t) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i] == t) return i;
        return 0;
    }
}
