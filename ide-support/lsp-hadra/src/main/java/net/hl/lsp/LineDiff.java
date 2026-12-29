package net.hl.lsp;

import java.util.ArrayList;
import java.util.List;

/** Line-level diff, used to restrict whole-document formatting to a range. */
final class LineDiff {

    /** Lines [aStart,aEnd) of the old text become lines [bStart,bEnd) of the new text. */
    record Hunk(int aStart, int aEnd, int bStart, int bEnd) {
    }

    private LineDiff() {
    }

    /** Splits keeping the line terminators, so that joining gives the text back. */
    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                out.add(text.substring(start, i + 1));
                start = i + 1;
            }
        }
        if (start < text.length()) {
            out.add(text.substring(start));
        }
        return out;
    }

    static List<Hunk> diff(List<String> a, List<String> b) {
        int prefix = 0;
        while (prefix < a.size() && prefix < b.size() && a.get(prefix).equals(b.get(prefix))) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < a.size() - prefix && suffix < b.size() - prefix
                && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) {
            suffix++;
        }
        int n = a.size() - prefix - suffix;
        int m = b.size() - prefix - suffix;
        List<Hunk> hunks = new ArrayList<>();
        if (n == 0 && m == 0) {
            return hunks;
        }
        if ((long) n * m > 4_000_000L) {
            hunks.add(new Hunk(prefix, prefix + n, prefix, prefix + m)); // too big for an exact diff
            return hunks;
        }
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(prefix + i).equals(b.get(prefix + j))
                        ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        int i = 0;
        int j = 0;
        int hunkA = -1;
        int hunkB = -1;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(prefix + i).equals(b.get(prefix + j))) {
                if (hunkA >= 0) {
                    hunks.add(new Hunk(prefix + hunkA, prefix + i, prefix + hunkB, prefix + j));
                    hunkA = -1;
                }
                i++;
                j++;
            } else {
                if (hunkA < 0) {
                    hunkA = i;
                    hunkB = j;
                }
                if (j < m && (i >= n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                    j++;
                } else {
                    i++;
                }
            }
        }
        if (hunkA >= 0) {
            hunks.add(new Hunk(prefix + hunkA, prefix + n, prefix + hunkB, prefix + m));
        }
        return hunks;
    }
}
