package com.mattv.wordlelite;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * All game + stats state. One puzzle per local calendar day, same word as NYT
 * (the answer is fetched from NYT's public daily JSON endpoint by MainActivity).
 */
public class Game {

    public static final int ROWS = 6, COLS = 5;
    private static final String PREFS = "wordle_v1";

    public String date;            // yyyy-MM-dd, today
    public String answer;          // lowercase, null until fetched
    public int puzzleNo;           // NYT puzzle number (days since launch), e.g. 2019
    public List<String> guesses = new ArrayList<String>();
    public boolean won, lost;
    public String typed = "";      // in-progress row

    public int streak, maxStreak, played, wins;
    public int[] dist = new int[ROWS];

    private SharedPreferences p;

    /**
     * NYT's puzzle number, derived from the date. Puzzle #0 was 2021-06-19 (CIGAR), and
     * #1000 was 2024-03-15 (ERUPT) - verified against the endpoint's days_since_launch and
     * against independent answer archives. NOTE: the endpoint's "id" field is NOT this number;
     * it is an unstable internal id (it jumps around between consecutive days).
     */
    public static int puzzleNumberFor(String isoDate) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            long launch = f.parse("2021-06-19").getTime();
            long day = f.parse(isoDate).getTime();
            return (int) Math.round((day - launch) / 86400000.0);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
    }

    public static String yesterday() {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -1);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
    }

    public static Game load(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Game g = new Game();
        g.p = sp;
        g.date = today();

        // New day -> wipe only the daily puzzle, keep lifetime stats.
        if (!g.date.equals(sp.getString("date", ""))) {
            sp.edit().putString("date", g.date)
                    .putString("guesses", "")
                    .putString("answer", "")
                    .putInt("pno", puzzleNumberFor(g.date))
                    .putBoolean("won", false)
                    .putBoolean("lost", false)
                    .apply();
        }

        String a = sp.getString("answer", "");
        g.answer = (a == null || a.length() == 0) ? null : a;
        g.puzzleNo = sp.getInt("pno", puzzleNumberFor(g.date));

        String gs = sp.getString("guesses", "");
        if (gs != null && gs.length() > 0) {
            for (String s : gs.split(",")) {
                if (s.length() == COLS) g.guesses.add(s);
            }
        }
        g.won = sp.getBoolean("won", false);
        g.lost = sp.getBoolean("lost", false);
        g.streak = sp.getInt("streak", 0);
        g.maxStreak = sp.getInt("max", 0);
        g.played = sp.getInt("played", 0);
        g.wins = sp.getInt("wins", 0);
        for (int i = 0; i < ROWS; i++) g.dist[i] = sp.getInt("dist" + i, 0);
        return g;
    }

    public boolean finished() { return won || lost; }

    public String answerUpper() { return answer == null ? "" : answer.toUpperCase(Locale.US); }

    public void setAnswer(String solution, int no) {
        answer = solution.toLowerCase(Locale.US);
        puzzleNo = no >= 0 ? no : puzzleNumberFor(date);
        p.edit().putString("answer", answer).putInt("pno", puzzleNo).apply();
    }

    private void persistDaily() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < guesses.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(guesses.get(i));
        }
        p.edit().putString("guesses", sb.toString())
                .putBoolean("won", won)
                .putBoolean("lost", lost)
                .apply();
    }

    public void submitGuess(String guess) {
        guesses.add(guess);
        typed = "";
        if (guess.equals(answerUpper())) {
            won = true;
            played++;
            wins++;
            dist[guesses.size() - 1]++;
            if (yesterday().equals(p.getString("lastWin", ""))) streak++;
            else streak = 1;
            if (streak > maxStreak) maxStreak = streak;
            p.edit().putString("lastWin", date)
                    .putInt("streak", streak)
                    .putInt("max", maxStreak)
                    .putInt("played", played)
                    .putInt("wins", wins)
                    .putInt("dist" + (guesses.size() - 1), dist[guesses.size() - 1])
                    .apply();
        } else if (guesses.size() >= ROWS) {
            lost = true;
            played++;
            streak = 0;
            p.edit().putInt("streak", 0).putInt("played", played).apply();
        }
        persistDaily();
    }

    /** Standard Wordle scoring: 2 = green, 1 = yellow, 0 = grey. Handles duplicates. */
    public static int[] evaluate(String guess, String answer) {
        int[] res = new int[COLS];
        boolean[] used = new boolean[COLS];
        for (int i = 0; i < COLS; i++) {
            if (guess.charAt(i) == answer.charAt(i)) {
                res[i] = 2;
                used[i] = true;
            }
        }
        for (int i = 0; i < COLS; i++) {
            if (res[i] == 2) continue;
            for (int j = 0; j < COLS; j++) {
                if (!used[j] && answer.charAt(j) == guess.charAt(i)) {
                    res[i] = 1;
                    used[j] = true;
                    break;
                }
            }
        }
        return res;
    }
}
