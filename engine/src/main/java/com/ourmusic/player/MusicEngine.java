package com.ourmusic.player;

import android.net.Uri;
import android.text.Html;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import android.os.SystemClock;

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

    // Short-lived metadata only. Never cache restricted audio or signed URLs here.
    private static final long CACHE_TTL_MS = 90_000L;
    private static final int CACHE_LIMIT = 32;
    private static final Object CACHE_LOCK = new Object();
    private static final LinkedHashMap<String, CachedSearch> SEARCH_CACHE =
        new LinkedHashMap<>(CACHE_LIMIT, 0.75f, true);

    private static final class CachedSearch {
        final long created;
        final ArrayList<Track> tracks;
        CachedSearch(long created, List<Track> tracks) {
            this.created = created;
            this.tracks = new ArrayList<>(tracks);
        }
    }

    static List<Track> searchPublicAudio(String query) throws Exception {
        if (query == null || query.trim().isEmpty()) return new ArrayList<>();
        String term = query.trim();
        String key = Normalizer.normalize(term, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        synchronized (CACHE_LOCK) {
            CachedSearch cached = SEARCH_CACHE.get(key);
            if (cached != null && SystemClock.elapsedRealtime() - cached.created < CACHE_TTL_MS) {
                return new ArrayList<>(cached.tracks);
            }
            SEARCH_CACHE.remove(key);
        }
        List<Track> found = AudiusCatalog.search(term);
        ArrayList<Track> approved = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Track track : found) {
            if (track != null && track.uri != null &&
                acceptsPublicStream(Uri.parse(track.uri)) && seen.add(track.uri)) approved.add(track);
        }
        // Cache successes only; empty results and errors can be retried.
        if (!approved.isEmpty()) {
            synchronized (CACHE_LOCK) {
                SEARCH_CACHE.put(key, new CachedSearch(SystemClock.elapsedRealtime(), approved));
                while (SEARCH_CACHE.size() > CACHE_LIMIT)
                    SEARCH_CACHE.remove(SEARCH_CACHE.keySet().iterator().next());
            }
        }
        return approved;
    }

    static void clearSearchCache() {
        synchronized (CACHE_LOCK) { SEARCH_CACHE.clear(); }
    }

    static boolean acceptsPublicStream(Uri uri) {
        return AudiusCatalog.accepts(uri);
    }

    /** Resolve a catalog title only against public audio explicitly provided by its service.
     * A title/artist match does not establish recording identity: the UI asks before playing.
     */
    static List<Track> findPublicMatches(YouTubeCatalog.Item item) throws Exception {
        ArrayList<Track> matches = new ArrayList<>();
        if (item == null) return matches;
        String title = normalize(item.title);
        String artist = normalize(item.channel).replaceFirst(" [–-] topic$", "").trim();
        if (title.isEmpty() || artist.isEmpty()) return matches;
        List<Track> found = searchPublicAudio(title + " " + artist);
        HashSet<String> seen = new HashSet<>();
        for (Track track : found) {
            if (!"Audius".equals(track.source) || !title.equals(normalize(track.title))
                || !artist.equals(normalize(track.artist)) || !seen.add(track.uri)) continue;
            matches.add(track);
            if (matches.size() >= 5) break;
        }
        return matches;
    }

    private MusicEngine() {}
}
