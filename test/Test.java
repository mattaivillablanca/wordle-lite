package com.mattv.wordlelite;

/** Plain-JVM harness for the real Game.evaluate() scoring logic (no Android runtime needed). */
public class Test {

    static int fails = 0;

    static void check(String name, String guess, String answer, String expect) {
        int[] r = Game.evaluate(guess, answer);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < r.length; i++) sb.append(r[i]);
        boolean ok = sb.toString().equals(expect);
        if (!ok) fails++;
        System.out.println((ok ? "PASS " : "FAIL ") + name + "  " + guess + "/" + answer
                + " -> " + sb + " (expected " + expect + ")");
    }

    static void checkNo(String name, String date, int expect) {
        int got = Game.puzzleNumberFor(date);
        boolean ok = got == expect;
        if (!ok) fails++;
        System.out.println((ok ? "PASS " : "FAIL ") + "puzzleNo " + name + "  " + date
                + " -> " + got + " (expected " + expect + ")");
    }

    public static void main(String[] a) {
        // 2 = green, 1 = yellow, 0 = grey
        check("all green",       "APPLE", "APPLE", "22222");
        check("no overlap",      "CRANE", "IMPLY", "00000");
        check("all yellow rot",  "CRANE", "NACRE", "11112");
        check("dup letters",     "SPEED", "ERASE", "10110");
        check("dup over-count",  "EERIE", "SPEED", "11000");
        check("one green mid",   "TIMID", "TIMID", "22222");
        check("partial",         "STONE", "ATONE", "02222");

        // Puzzle number. Anchors verified independently: #0 = 2021-06-19 (CIGAR) and
        // #1000 = 2024-03-15 (ERUPT) per multiple answer archives, and the endpoint's
        // days_since_launch agrees with both. The endpoint's "id" field is NOT this number.
        checkNo("launch day", "2021-06-19", 0);
        checkNo("early", "2022-01-01", 196);
        checkNo("#1000 ERUPT", "2024-03-15", 1000);
        checkNo("today", "2026-12-29", 2019);
        checkNo("tomorrow", "2026-12-30", 2020);

        // emoji used in the shared result (must be the real codepoints)
        String g = "\uD83D\uDFE9", y = "\uD83D\uDFE8", b = "\u2B1B";
        System.out.println("share emoji: green=" + g + " yellow=" + y + " black=" + b
                + " greenCp=" + Integer.toHexString(g.codePointAt(0))
                + " yellowCp=" + Integer.toHexString(y.codePointAt(0))
                + " blackCp=" + Integer.toHexString(b.codePointAt(0)));

        // date/key helpers used for the NYT URL and streak rollover
        System.out.println("today=" + Game.today() + " yesterday=" + Game.yesterday());

        System.out.println(fails == 0 ? "ALL LOGIC TESTS PASSED" : (fails + " TEST(S) FAILED"));
        if (fails > 0) System.exit(1);
    }
}
