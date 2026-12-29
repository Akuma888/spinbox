package com.spinbox.player.play;

import com.spinbox.player.plex.PlexLibrary;

import java.util.Locale;

/** Compares what the Assistant heard with how names are written: "ac dc" is AC/DC, "pink" is P!nk. */
final class Spoken {
    static final int SAME = 0, NEARLY = 1, STARTS = 2, CONTAINS = 3, NO = 9;

    private Spoken() {}

    /** Lower case, no accents or punctuation, "&" and "n" as "and". */
    static String plain(String s) {
        String t = PlexLibrary.fold(s).replaceAll("(?<=\\p{L})!(?=\\p{L})", "i").replaceAll("\\$(?=\\p{L})", "s")
                .replaceAll("['\u2019.`\u00b4]", "").replace("&", " and ").replace("+", " and ")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("(?<= )n(?= )", "and").trim();
        return t.startsWith("the ") ? t.substring(4) : t;
    }

    /** How well a written title fits what was said; lower is better. */
    static int score(String title, String said) {
        String a = plain(title), b = plain(said);
        if (a.isEmpty() || b.isEmpty()) return title != null && said != null && title.trim().equalsIgnoreCase(said.trim()) ? SAME : NO;
        String x = a.replace(" ", ""), y = b.replace(" ", "");
        if (x.equals(y)) return SAME;
        // "Song (Remastered 2011)" is the song that was asked for
        String core = plain(title.replaceAll("\\s*[(\\[].*$", "").replaceAll("(?i)\\s+-\\s+.*(remaster|live|version|mix|edit).*$", "")).replace(" ", "");
        if (core.length() > 1 && core.equals(y)) return SAME;
        int slack = y.length() >= 9 ? 2 : y.length() >= 5 ? 1 : 0;
        if (slack > 0 && Math.abs(x.length() - y.length()) <= slack && distance(x, y) <= slack) return NEARLY;
        if ((a + " ").startsWith(b + " ")) return STARTS;
        if ((" " + a + " ").contains(" " + b + " ")) return CONTAINS;
        return NO;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] cur = new int[b.length() + 1];
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1], prev[j]) + 1, prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            prev = cur;
        }
        return prev[b.length()];
    }

    /** The word most likely to find a name whose punctuation we can't guess ("guns" for Guns N' Roses). */
    static String keyword(String said) {
        String best = "";
        for (String w : said.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (w.length() > best.length() && !w.equals("the")) best = w;
        return best.length() >= 3 ? best : "";
    }

    /** Drops "on Spinbox" and the like. */
    static String request(String q) {
        return q.replaceAll("(?i)\\s+(on|in|from|with|using)\\s+(spin ?box)\\s*$", "").replaceAll("(?i)^play\\s+", "").trim();
    }

    /** Without "songs by", "the band", "some ... music"; the same text if there's nothing to drop. */
    static String bare(String q) {
        String s = q.replaceAll("(?i)^(some |any )?(songs?|music|tracks?|tunes|anything|something|stuff) (by|from) ", "")
                .replaceAll("(?i)^(the )?(song|track|album|artist|band|group|singer) (called |named )?", "")
                .replaceAll("(?i)^some ", "").replaceAll("(?i) (songs|music)$", "").trim();
        return s.isEmpty() ? q : s;
    }
}