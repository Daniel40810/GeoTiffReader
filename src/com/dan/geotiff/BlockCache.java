package com.dan.geotiff;

import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Hebt die zuletzt entpackten Datenblöcke auf, in denen mehrere Bänder
 * zusammen liegen. Ein Farbbild braucht jeden Block dreimal, einmal je Band.
 * Gemeinsam für alle Dateien; wird der Speicher knapp, verschwindet alles.
 */
final class BlockCache {

    static final long LIMIT = 64L << 20;

    private record Key(TiffImage image, int index) { }

    private static final class Store {
        private final Map<Key, ByteBuffer> blocks = new LinkedHashMap<>(64, 0.75f, true);
        private long bytes;
    }

    private static SoftReference<Store> store = new SoftReference<>(null);

    private BlockCache() { }

    static synchronized ByteBuffer get(TiffImage image, int index) {
        Store s = store.get();
        return s == null ? null : s.blocks.get(new Key(image, index));
    }

    static synchronized void put(TiffImage image, int index, ByteBuffer data) {
        Store s = store.get();
        if (s == null) {
            s = new Store();
            store = new SoftReference<>(s);
        }
        if (s.blocks.put(new Key(image, index), data) == null) {
            s.bytes += data.capacity();
        }
        Iterator<ByteBuffer> oldest = s.blocks.values().iterator();
        while (s.bytes > LIMIT && oldest.hasNext()) {
            s.bytes -= oldest.next().capacity();
            oldest.remove();
        }
    }

    /** Vergisst die Blöcke einer geschlossenen Datei. */
    static synchronized void drop(Predicate<TiffImage> of) {
        Store s = store.get();
        if (s != null) {
            s.blocks.entrySet().removeIf(e -> {
                boolean gone = of.test(e.getKey().image);
                s.bytes -= gone ? e.getValue().capacity() : 0;
                return gone;
            });
        }
    }
}
