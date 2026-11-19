package com.spinbox.player.model;

/** A song from the library (Plex type 10). */
public final class Track {
    public String ratingKey, title, artist, album, albumKey, artistKey, thumb, partKey;
    public int year, trackNo;
    public long durationMs;
    /** Plex's 0..10 rating, 0 = none. */
    public float userRating;
    /** Position in a server play queue, 0 if not from one. */
    public long playQueueItemID;

    @Override
    public boolean equals(Object o) {
        return o instanceof Track && ratingKey != null && ratingKey.equals(((Track) o).ratingKey);
    }

    @Override
    public int hashCode() { return ratingKey == null ? 0 : ratingKey.hashCode(); }
}
