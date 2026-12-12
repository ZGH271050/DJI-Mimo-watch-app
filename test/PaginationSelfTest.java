import com.watch.osmo.proto.MediaFile;
import com.watch.osmo.proto.Pagination;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Desktop checks for the paging rules in {@link Pagination}.
 *
 * <p>No JUnit, no Android: the class under test is pure Java, which is the point of keeping the paging
 * arithmetic out of {@code OsmoClient}. The three decision rules are pinned here so a later refactor
 * cannot quietly turn "page is short" into "there may be more" (an endless walk) or "end marker" into
 * "keep going" (a wasted request per scroll).
 */
public final class PaginationSelfTest {

    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        System.out.println("=== osmo pagination self-test ===");
        decisionRules();
        oldestBelow();
        stepDedup();
        System.out.println();
        System.out.println("SUMMARY: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void decisionRules() {
        // A store whose cursor did not move has nothing older, whatever the page looked like.
        check("no cursor move means no older page", false,
                Pagination.hasOlderPage(new Pagination.SliceInfo(45, 45, false), 45, false));
        // A short page is the end of the library, even when the cursor moved.
        check("short page means done", false,
                Pagination.hasOlderPage(new Pagination.SliceInfo(6, 6, false), 6, true));
        // A full page means there is more.
        check("full page means more", true,
                Pagination.hasOlderPage(new Pagination.SliceInfo(45, 45, false), 45, true));
        // The camera's 0c 01 end marker outranks the count rule.
        check("end marker beats a full page", false,
                Pagination.hasOlderPage(new Pagination.SliceInfo(45, 45, true), 45, true));
        // A slice that lost chunks was cut short, not short: the next page brings the tail back.
        check("truncated page means more", true,
                Pagination.hasOlderPage(new Pagination.SliceInfo(45, 40, false), 40, true));
        // A nonsense declared count (some bodies put something else at offset 0) is not trusted.
        check("implausible header falls back to the count rule", false,
                Pagination.hasOlderPage(new Pagination.SliceInfo(0x1310, 6, false), 6, true));
        // No per-store wire facts at all: the merged decode still gets the count rule.
        check("no slice info falls back to the count rule", true,
                Pagination.hasOlderPage(null, 45, true));
    }

    private static void oldestBelow() {
        List<MediaFile> slice = new ArrayList<MediaFile>();
        slice.add(file("DCIM/A.JPG", 0x40103680L));
        slice.add(file("DCIM/B.JPG", 0x40103640L));
        slice.add(file("DCIM/C.JPG", 0L));            // "no handle", must not park the cursor at 0
        eq("oldest handle strictly below the cursor", 0x40103640L,
                Pagination.oldestBelow(slice, 0x401036c0L));
        eq("oldest handle ignores records at/after the cursor", 0x40103640L,
                Pagination.oldestBelow(slice, 0x40103650L));
        eq("nothing older leaves 0", 0L,
                Pagination.oldestBelow(slice, 0x40103640L));
    }

    private static void stepDedup() {
        List<MediaFile> page = new ArrayList<MediaFile>();
        page.add(file("DCIM/A.JPG", 0x40100000L));
        page.add(file("DCIM/B.JPG", 0x400FFFC0L));
        Set<String> seen = new LinkedHashSet<String>();
        seen.add("DCIM/A.JPG");
        // Empty raw: no per-store slices, so no cursor can move and no page can claim more.
        Pagination.Step step = Pagination.step(Pagination.NEWEST_SD, Pagination.NEWEST_INTERNAL,
                new byte[0], new byte[0], page, seen);
        eq("only the unseen file is fresh", 1, step.fresh.size());
        eq("the fresh one is B", "DCIM/B.JPG", step.fresh.get(0).getPath());
        eq("no slices, so no older page", false, step.more);
        eq("sd cursor stays put", Pagination.NEWEST_SD, step.sdCursor);
        eq("internal cursor stays put", Pagination.NEWEST_INTERNAL, step.internalCursor);
    }

    private static MediaFile file(String path, long handle) {
        return new MediaFile.Builder().path(path).handle(handle).sizeBytes(1024).build();
    }

    private static void eq(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            passed++;
            System.out.println("  ok   " + what);
        } else {
            failed++;
            System.out.println("  FAIL " + what + "   expected " + expected + " but was " + actual);
        }
    }

    private static void eq(String what, long expected, long actual) {
        eq(what, Long.valueOf(expected), Long.valueOf(actual));
    }

    private static void check(String what, boolean expected, boolean actual) {
        eq(what, Boolean.valueOf(expected), Boolean.valueOf(actual));
    }
}
