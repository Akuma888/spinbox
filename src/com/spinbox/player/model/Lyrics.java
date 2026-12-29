package com.spinbox.player.model;

import java.util.ArrayList;
import java.util.List;

/** A song's words; with timed lyrics, at.get(i) is when line i starts (ms). */
public final class Lyrics {
    public final List<String> lines = new ArrayList<>();
    public final List<Long> at = new ArrayList<>();
    public boolean timed;
    /** Your own correction in ms: positive shows the lines later. */
    public int shift;

    public boolean isEmpty() { return lines.isEmpty(); }

    /**
     * Timings nobody could sing: a volunteer tapped through them (29 lines in 11 seconds, say). Even fast
     * rap averages well over a second a line.
     */
    public boolean badTiming() {
        return timed && at.size() >= 8 && (at.get(at.size() - 1) - at.get(0)) / (at.size() - 1) < 900;
    }

    /** Keep the words, forget the timing. */
    public void untime() {
        timed = false;
        at.clear();
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
    }

    /** The line being sung at ms, or -1 before the first. */
    public int lineAt(long ms) {
        int i = -1;
        while (i + 1 < at.size() && at.get(i + 1) + shift <= ms) i++;
        return i;
    }
}
