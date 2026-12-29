package com.spinbox.player.model;

import java.util.ArrayList;
import java.util.List;

/** A song's words; with timed lyrics, at.get(i) is when line i starts (ms). */
public final class Lyrics {
    public final List<String> lines = new ArrayList<>();
    public final List<Long> at = new ArrayList<>();
    public boolean timed;

    public boolean isEmpty() { return lines.isEmpty(); }

    /** The line being sung at ms, or -1 before the first. */
    public int lineAt(long ms) {
        int i = -1;
        while (i + 1 < at.size() && at.get(i + 1) <= ms) i++;
        return i;
    }
}
