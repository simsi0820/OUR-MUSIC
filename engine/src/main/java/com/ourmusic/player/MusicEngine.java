package com.ourmusic.player;

import android.net.Uri;
import android.text.Html;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Independent source and playback routing for OUR MUSIC's existing UI. */
final class MusicEngine {
    interface LocalMatcher {
        Track match(YouTubeCatalog.Item item);
    }

    static final class QueueSelection {
        final ArrayList<Track> tracks;
        final int index;
        QueueSelection(ArrayList<Track> tracks, int index) {
            this.tracks = tracks;
            this.index = index;
        }
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return Normalizer.normalize(
            Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString(),
            Normalizer.Form.NFKC
        ).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    static Track matchLocal(YouTubeCatalog.Item item, Track linked,
                            Iterable<Track> library, boolean automatic) {
        if (linked != null) return linked;
        if (!automatic || item == null) return null;
        String title = normalize(item.title);
        String artist = normalize(item.channel).replaceFirst(" [–-] topic$", "").trim();
        if (title.isEmpty() || artist.isEmpty()) return null;
        Track match = null;
        for (Track track : library) {
            if (!"Local".equals(track.source)) continue;
            if (!title.equals(normalize(track.title)) ||
                !artist.equals(normalize(track.artist).replaceFirst(" [–-] topic$", "").trim())) continue;
            if (match != null && !match.uri.equals(track.uri)) return null;
            match = track;
        }
        return match;
    }

    static QueueSelection localQueue(Track selected, Iterable<YouTubeCatalog.Item> candidates,
                                     LocalMatcher matcher) {
        ArrayList<Track> tracks = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        int index = 0;
        for (YouTubeCatalog.Item item : candidates) {
            Track track = matcher.match(item);
            if (track == null || !seen.add(track.uri)) continue;
            if (track.uri.equals(selected.uri)) index = tracks.size();
            tracks.add(track);
        }
        if (!seen.contains(selected.uri)) {
            tracks.add(0, selected);
            index = 0;
        }
        return new QueueSelection(tracks, index);
    }

    static List<Track> searchPublicAudio(String query) throws Exception {
        return AudiusCatalog.search(query);
    }

    static boolean acceptsPublicStream(Uri uri) {
        return AudiusCatalog.accepts(uri);
    }

    private MusicEngine() {}
}
