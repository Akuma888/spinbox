package com.spinbox.player.ui;

import java.util.ArrayList;
import java.util.List;

/** Centered, word-wrapped text. The wheel scrolls it if it's long. */
public final class MessageScreen extends Screen {
    private final String[] paragraphs;
    private int scroll;
    private int maxScroll;

    public MessageScreen(Controller ctl, String title, String... paragraphs) {
        super(ctl, PixelFont.clean(title));
        this.paragraphs = new String[paragraphs.length];
        for (int i = 0; i < paragraphs.length; i++) this.paragraphs[i] = PixelFont.clean(paragraphs[i]);
        this.raw = paragraphs.clone();
        hiTitle = title;
    }

    private final String[] raw;

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        int extra = h.paragraphs(raw, scroll, 16);
        maxScroll = Math.max(maxScroll, extra);
    }

    @Override
    public boolean onTick(int dir, int mult) {
        int n = Math.max(0, Math.min(maxScroll, scroll + dir));
        if (n == scroll) return false;
        scroll = n;
        return true;
    }

    @Override
    public void draw(Gfx g, long now) {
        int perLine = Math.max(4, (g.w - 6) / PixelFont.ADV);
        List<String> lines = new ArrayList<>();
        for (String p : paragraphs) {
            if (p.isEmpty()) { lines.add(""); continue; }
            StringBuilder line = new StringBuilder();
            for (String word : p.split(" ")) {
                while (word.length() > perLine) {
                    if (line.length() > 0) { lines.add(line.toString()); line.setLength(0); }
                    lines.add(word.substring(0, perLine));
                    word = word.substring(perLine);
                }
                if (line.length() + (line.length() > 0 ? 1 : 0) + word.length() > perLine) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            if (line.length() > 0) lines.add(line.toString());
        }
        int rows = Math.max(1, (g.h - 4) / ListScreen.ROW);
        maxScroll = Math.max(0, lines.size() - rows);
        scroll = Math.min(scroll, maxScroll);
        int shown = Math.min(rows, lines.size());
        int y0 = lines.size() <= rows ? (g.h - shown * ListScreen.ROW) / 2 : 2;
        for (int i = 0; i < shown; i++) {
            g.textCenter(lines.get(scroll + i), y0 + i * ListScreen.ROW + 1, g.t.lcdInk);
        }
    }
}
