package com.onetoall.generation.diff;

import java.util.ArrayList;
import java.util.List;

/**
 * 行级差异：用最长公共子序列标注每一行是保留、新增还是删除。
 * 只服务于版本对比的展示，不参与生成或校验。
 */
public final class LineDiff {

    private static final int MAX_CELLS = 1_000_000;

    public record Line(String type, String text) {
    }

    private LineDiff() {
    }

    public static List<Line> compare(String base, String target) {
        String[] a = lines(base);
        String[] b = lines(target);
        if ((long) a.length * b.length > MAX_CELLS) {
            return naive(a, b);
        }
        int[][] lcs = new int[a.length + 1][b.length + 1];
        for (int i = a.length - 1; i >= 0; i--) {
            for (int j = b.length - 1; j >= 0; j--) {
                lcs[i][j] = a[i].equals(b[j])
                        ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<Line> result = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < a.length && j < b.length) {
            if (a[i].equals(b[j])) {
                result.add(new Line("same", a[i]));
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                result.add(new Line("removed", a[i]));
                i++;
            } else {
                result.add(new Line("added", b[j]));
                j++;
            }
        }
        while (i < a.length) {
            result.add(new Line("removed", a[i++]));
        }
        while (j < b.length) {
            result.add(new Line("added", b[j++]));
        }
        return result;
    }

    private static List<Line> naive(String[] a, String[] b) {
        List<Line> result = new ArrayList<>();
        for (String line : a) {
            result.add(new Line("removed", line));
        }
        for (String line : b) {
            result.add(new Line("added", line));
        }
        return result;
    }

    private static String[] lines(String text) {
        if (text == null || text.isEmpty()) {
            return new String[0];
        }
        String[] lines = text.split("\n", -1);
        if (lines.length > 0 && lines[lines.length - 1].isEmpty()) {
            String[] trimmed = new String[lines.length - 1];
            System.arraycopy(lines, 0, trimmed, 0, trimmed.length);
            return trimmed;
        }
        return lines;
    }
}
