package com.watch.osmo.proto;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Lazy paging over the camera's media manifest.
 *
 * <p>One query returns only the newest page — 45 records, {@link #PAGE_SIZE}, because that is the
 * record count Mimo itself asks for. Older pages are addressed by a <b>cursor</b>, a handle the camera
 * reads as "give me the records below this one", and a page request is a <b>pair</b> of queries:
 * counter 1 carries the SD cursor, counter 2 the internal one (the {@code 0x40000000} bit in the
 * selector is the store bit, which is why the newest selectors are {@code 0x00000001} and
 * {@code 0x40000001}).
 *
 * <p>So there are <b>two</b> cursors, advanced independently: a store that runs out simply stops
 * advancing while the other keeps going, and an SD-only body pages on its SD cursor alone. Ported
 * from the reference implementation {@code osmosis} ({@code CameraSession.stepPagination}, MIT) —
 * including the rule that the cursor is the oldest handle of that store's slice, with no
 * {@code 0x40000000} floor: the slice is one store by construction, so its handles all share a base
 * and a camera whose handles are {@code 0x0004xxxx} pages with the same code.
 *
 * <p>Pure Java 8: no Android API, so the paging rules are testable on the desktop.
 */
public final class Pagination {

    /** Records requested per file-list query — Mimo's own {@code BaseFetchData.mCount}. */
    public static final int PAGE_SIZE = 45;
    /** Newest-page selector for the SD store (goes on counter {@value #SD_COUNTER}). */
    public static final long NEWEST_SD = 0x00000001L;
    /** Newest-page selector for the internal store (goes on counter {@value #INTERNAL_COUNTER}). */
    public static final long NEWEST_INTERNAL = 0x40000001L;
    /** Request counter the camera echoes for the SD query. */
    public static final int SD_COUNTER = 1;
    /** Request counter the camera echoes for the internal-storage query. */
    public static final int INTERNAL_COUNTER = 2;

    private Pagination() {
        // static API only
    }

    /** What one store's answer to a page query looked like, for the log and for the "more?" rule. */
    public static final class SliceInfo {
        /** Records the manifest's own {@code u32-LE} header declares, or -1. */
        public final int declared;
        /** Media-path fields actually decoded from the bytes. */
        public final int records;
        /** The camera's {@code 0c 01} end-of-list TLV: nothing older. */
        public final boolean endMarker;

        public SliceInfo(int declared, int records, boolean endMarker) {
            this.declared = declared;
            this.records = records;
            this.endMarker = endMarker;
        }

        /**
         * Fewer records than the header promised: the answer was <b>cut short</b>, not short. The
         * declared count is only trusted when it is a plausible page count — several bodies write
         * something else at offset 0.
         */
        public boolean incomplete() {
            return declared >= 1 && declared <= PAGE_SIZE && records < declared;
        }
    }

    /** The result of one paging step: the new files, both cursors, and whether to look again. */
    public static final class Step {
        /** Files this page brought that were not delivered before, in manifest order. */
        public final List<MediaFile> fresh;
        /** Cursor for the next SD page; unchanged when that store has nothing older. */
        public final long sdCursor;
        /** Cursor for the next internal page; unchanged when that store has nothing older. */
        public final long internalCursor;
        /** True when at least one store has an older page to fetch. */
        public final boolean more;
        public final SliceInfo sd;
        public final SliceInfo internal;
        public final boolean sdMoved;
        public final boolean internalMoved;

        Step(List<MediaFile> fresh, long sdCursor, long internalCursor, boolean more,
             SliceInfo sd, SliceInfo internal, boolean sdMoved, boolean internalMoved) {
            this.fresh = fresh;
            this.sdCursor = sdCursor;
            this.internalCursor = internalCursor;
            this.more = more;
            this.sd = sd;
            this.internal = internal;
            this.sdMoved = sdMoved;
            this.internalMoved = internalMoved;
        }

        /** One line for the diagnostic log: both slices, both cursors, the verdict. */
        public String describe() {
            return "SD " + sd.records + "/" + sd.declared + (sd.endMarker ? " end" : "")
                    + (sd.incomplete() ? " TRUNC" : "") + " 游标 " + hex(sdCursor) + (sdMoved ? "" : "(未动)")
                    + "；内置 " + internal.records + "/" + internal.declared
                    + (internal.endMarker ? " end" : "")
                    + (internal.incomplete() ? " TRUNC" : "") + " 游标 " + hex(internalCursor)
                    + (internalMoved ? "" : "(未动)") + "；新增 " + fresh.size()
                    + "，还有更多=" + more;
        }

        private static String hex(long v) {
            String s = Long.toHexString(v);
            while (s.length() < 8) {
                s = "0" + s;
            }
            return "0x" + s;
        }
    }

    /**
     * One store's slice of a collected blob, decoded: the chunks whose sub-header echoes
     * {@code counter}, reassembled and parsed on their own.
     */
    public static List<MediaFile> slice(byte[] storeBytes) {
        if (storeBytes == null || storeBytes.length == 0) {
            return new ArrayList<MediaFile>();
        }
        return ManifestParser.parseAssembled(storeBytes);
    }

    /** Facts about one store's slice: declared count, decoded records, end marker. */
    public static SliceInfo inspect(byte[] storeBytes) {
        byte[] bytes = storeBytes == null ? new byte[0] : storeBytes;
        int declared = bytes.length >= 4 ? (int) ManifestParser.declaredCount(bytes) : -1;
        return new SliceInfo(declared, ManifestParser.countRecords(bytes),
                ManifestParser.hasEndMarker(bytes));
    }

    /**
     * The oldest usable handle in {@code slice} strictly below {@code cursor}, or 0 when the store has
     * nothing older. Handle 0 means "no handle", not "very old": taking it would park the cursor at the
     * bottom forever.
     */
    public static long oldestBelow(List<MediaFile> slice, long cursor) {
        long best = 0;
        if (slice == null) {
            return 0;
        }
        for (MediaFile f : slice) {
            long h = f.getHandle();
            if (h != 0 && h < cursor && (best == 0 || h < best)) {
                best = h;
            }
        }
        return best;
    }

    /**
     * Does this store have an older page? Needs the cursor to have moved, and then:
     * <ul>
     *   <li>a slice with fewer records than its header declared was <b>cut short</b>, and whatever it
     *       lost is older than the new cursor — so the next page brings it back;</li>
     *   <li>the camera's {@code 0c 01} end marker is final — nothing older, even on a full page;</li>
     *   <li>otherwise: a full page means more, a short one means done.</li>
     * </ul>
     */
    public static boolean hasOlderPage(SliceInfo info, int records, boolean moved) {
        if (!moved) {
            return false;
        }
        if (info == null) {
            return records >= PAGE_SIZE;
        }
        if (info.incomplete()) {
            return true;
        }
        if (info.endMarker) {
            return false;
        }
        return records >= PAGE_SIZE;
    }

    /**
     * One paging step. Feeds {@code seen} with this page's paths and returns the ones it had not
     * already delivered, the advanced cursors, and whether another page is worth asking for.
     *
     * <p>Dedup is by media path: consecutive pages overlap by one boundary file, so a page that
     * brought nothing new means the walk has stopped making progress and must not loop.
     */
    public static Step step(long sdCursor, long internalCursor, byte[] sdBytes, byte[] internalBytes,
                            List<MediaFile> page, Set<String> seen) {
        List<MediaFile> sd = slice(sdBytes);
        List<MediaFile> internal = slice(internalBytes);
        SliceInfo sdInfo = inspect(sdBytes);
        SliceInfo intInfo = inspect(internalBytes);

        // On the newest page the cursor is still the store selector (1 / 0x40000001), not a file
        // handle, and every real handle is larger than 1 — so "strictly below the cursor" found nothing
        // and the cursors never left the selector. That is why every page reported 还有更多=false after
        // the first fix: the slices decoded, but the seed looked for a handle below 1.
        long sdBound = sdCursor == NEWEST_SD ? Long.MAX_VALUE : sdCursor;
        long intBound = internalCursor == NEWEST_INTERNAL ? Long.MAX_VALUE : internalCursor;
        long sdOldest = oldestBelow(sd, sdBound);
        long intOldest = oldestBelow(internal, intBound);

        List<MediaFile> fresh = new ArrayList<MediaFile>();
        if (page != null) {
            for (MediaFile f : page) {
                if (seen.add(f.getPath())) {
                    fresh.add(f);
                }
            }
        }

        boolean sdMoved = sdOldest != 0;
        boolean intMoved = intOldest != 0;
        boolean more = !fresh.isEmpty()
                && (hasOlderPage(sdInfo, sd.size(), sdMoved)
                || hasOlderPage(intInfo, internal.size(), intMoved));
        return new Step(fresh, sdMoved ? sdOldest : sdCursor, intMoved ? intOldest : internalCursor,
                more, sdInfo, intInfo, sdMoved, intMoved);
    }
}
