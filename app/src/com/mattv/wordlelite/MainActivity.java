package com.mattv.wordlelite;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Wordle Lite - ad-free, instant, and playing the exact same word as NYT.
 * The word comes from NYT's public daily endpoint:
 *   https://www.nytimes.com/svc/wordle/v2/YYYY-MM-DD.json
 * No accounts, no analytics, no other network traffic.
 *
 * Design rules worth preserving:
 *  - The board is the only colourful thing. Green/yellow/grey mean correct/present/absent and
 *    nothing else uses those hues; Enter and Copy result are ink, not green.
 *  - The keyboard shows what you have learned: ruled-out letters go ghosted, not dark.
 *  - No action buttons while playing. When the puzzle ends the keyboard is replaced by a
 *    result panel of exactly the same height, so nothing jumps.
 *  - The answer is never visible until the puzzle is over.
 */
public class MainActivity extends Activity {

    private static final String ENDPOINT = "https://www.nytimes.com/svc/wordle/v2/";

    // ---- palette (contrast ratios measured, see the project note) ----
    private static final int INK          = 0xFF17181C;   // 15.7:1 on light keys
    private static final int SECONDARY    = 0xFF5F646D;   // 5.95:1 on white
    private static final int CORRECT      = 0xFF3A8548;   // 4.54:1 with white text
    private static final int PRESENT      = 0xFFA98410;   // 3.50:1 with white text (AA large)
    private static final int ABSENT       = 0xFF656B75;   // 5.37:1 with white text
    private static final int KEY_UNUSED   = 0xFFDEE1E6;
    private static final int KEY_RULED_BG = 0xFFF0F1F3;
    private static final int KEY_RULED_FG = 0xFF6E737C;   // 4.5:1 on KEY_RULED_BG
    private static final int TILE_EMPTY   = 0xFFD5D8DE;
    private static final int TILE_TYPED   = 0xFF4A4E57;
    private static final int STREAK_BG    = 0xFFFBF0DC;
    private static final int STREAK_FG    = 0xFF9A6B1F;

    // ---- metrics (dp) ----
    private static final int TILE_DP     = 66;
    private static final int TILE_MARGIN = 3;    // each side -> 6dp gaps on BOTH axes
    private static final int KEY_H       = 54;
    private static final int KEY_ROW_GAP = 8;
    private static final int KEY_SIDE    = 6;
    private static final int PANEL_H     = KEY_H * 3 + KEY_ROW_GAP * 2;   // 178dp

    private static final String E_GREEN  = "\uD83D\uDFE9";
    private static final String E_YELLOW = "\uD83D\uDFE8";
    private static final String E_BLACK  = "\u2B1B";

    private Game game;
    private String typed = "";
    private boolean fetching = false;
    private boolean flipping = false;
    private final Set<String> dict = new HashSet<String>();

    private final TextView[][] cells = new TextView[Game.ROWS][Game.COLS];
    private final Map<Character, TextView> keyViews = new HashMap<Character, TextView>();

    private TextView titleTv, subTv, streakTv, slotTv, panelTitle, panelSub;
    private LinearLayout keyboard, panel;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable msgClear = new Runnable() {
        public void run() { slotTv.setText(""); }
    };

    private final Runnable countdownTick = new Runnable() {
        public void run() {
            if (game != null && game.finished()) {
                panelSub.setText("Next puzzle in " + untilMidnight());
                ui.postDelayed(this, 30000);
            }
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);

        game = Game.load(this);
        loadDictionary();
        applyWindowInsets();
        buildHeader();
        buildGrid();
        buildKeyboard();
        buildPanel();
        render();

        if (game.answer == null) fetchAnswer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Handles rollover past midnight and state changed while we were backgrounded.
        game = Game.load(this);
        typed = "";
        render();
        if (game.answer == null) fetchAnswer();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(countdownTick);
        WordleWidget.updateAll(this);
    }

    // ------------------------------------------------------------------ plumbing

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * Android 15+ forces edge-to-edge for apps targeting SDK 35, so the content view is laid
     * out underneath the status and navigation bars. On pre-15 devices the decor has already
     * consumed these insets, so they arrive as 0 and nothing is added twice.
     */
    private void applyWindowInsets() {
        final View scroll = findViewById(R.id.scroll);
        final View root = findViewById(R.id.root);
        final int pl = root.getPaddingLeft();
        final int pt = root.getPaddingTop();
        final int pr = root.getPaddingRight();
        final int pb = root.getPaddingBottom();

        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top, bottom;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                    top = bars.top;
                    bottom = bars.bottom;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                // pt/pb are captured once, so repeated dispatches can't accumulate.
                root.setPadding(pl, pt + top, pr, pb + bottom);
                return insets;
            }
        });
        scroll.requestApplyInsets();
    }

    // ------------------------------------------------------------------ UI build

    private void buildHeader() {
        LinearLayout header = (LinearLayout) findViewById(R.id.header);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        titleTv = new TextView(this);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(INK);
        left.addView(titleTv);

        subTv = new TextView(this);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subTv.setTextColor(SECONDARY);
        subTv.setPadding(0, dp(3), 0, 0);
        left.addView(subTv);

        streakTv = new TextView(this);
        streakTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        streakTv.setTypeface(Typeface.DEFAULT_BOLD);
        streakTv.setGravity(Gravity.CENTER);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(20));
        pill.setColor(STREAK_BG);
        streakTv.setBackground(pill);
        streakTv.setTextColor(STREAK_FG);
        streakTv.setPadding(dp(12), dp(6), dp(12), dp(6));

        ImageView stats = new ImageView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(48), dp(48));
        slp.leftMargin = dp(4);
        stats.setLayoutParams(slp);
        stats.setImageResource(R.drawable.ic_stats);
        stats.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        stats.setPadding(dp(13), dp(13), dp(13), dp(13));
        stats.setContentDescription("Stats");
        stats.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showStats(); }
        });

        row.addView(left);
        row.addView(streakTv);
        row.addView(stats);
        header.addView(row);

        slotTv = new TextView(this);
        slotTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        slotTv.setTypeface(Typeface.DEFAULT_BOLD);
        slotTv.setGravity(Gravity.CENTER);
        LinearLayout slot = (LinearLayout) findViewById(R.id.slot);
        slot.addView(slotTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildGrid() {
        LinearLayout grid = (LinearLayout) findViewById(R.id.grid);
        grid.setGravity(Gravity.CENTER_HORIZONTAL);

        // No card and no divider: the board sits directly on the page.
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int availW = w - dp(32);
        int availH = h - dp(400);   // system bars + header + slot + keyboard
        int cell = Math.min(dp(TILE_DP), (availW - dp(TILE_MARGIN * 2)) / 5);
        cell = Math.min(cell, (availH - dp(TILE_MARGIN * 2)) / 6);
        cell = Math.max(cell, dp(28));

        for (int r = 0; r < Game.ROWS; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_HORIZONTAL);
            // No extra top margin: the 3dp cell margins already give 6dp on both axes.
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            for (int c = 0; c < Game.COLS; c++) {
                TextView tv = new TextView(this);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cell, cell);
                cp.setMargins(dp(TILE_MARGIN), dp(TILE_MARGIN), dp(TILE_MARGIN), dp(TILE_MARGIN));
                tv.setLayoutParams(cp);
                tv.setGravity(Gravity.CENTER);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, cell * 0.48f);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setTextColor(INK);
                cells[r][c] = tv;
                row.addView(tv);
            }
            grid.addView(row);
        }
    }

    private void buildKeyboard() {
        keyboard = (LinearLayout) findViewById(R.id.keyboard);
        keyboard.setPadding(dp(KEY_SIDE), 0, dp(KEY_SIDE), 0);
        String[] rows = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};

        for (int i = 0; i < rows.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rp.topMargin = dp(KEY_ROW_GAP);
            row.setLayoutParams(rp);

            if (i == 2) addKey(row, "\u21B5", 1.6f, 1);
            for (int j = 0; j < rows[i].length(); j++) {
                addKey(row, String.valueOf(rows[i].charAt(j)), 1f, 0);
            }
            if (i == 2) addKey(row, "\u232B", 1.6f, 2);
            keyboard.addView(row);
        }
    }

    private void addKey(LinearLayout row, final String label, float weight, int kind) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(KEY_H), weight);
        lp.setMargins(dp(2), 0, dp(2), 0);
        tv.setLayoutParams(lp);
        tv.setGravity(Gravity.CENTER);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTag(Integer.valueOf(kind));
        styleKey(tv, -1);

        if (kind == 0) {
            keyViews.put(label.charAt(0), tv);
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { onLetter(label.charAt(0)); }
            });
        } else if (kind == 1) {
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { onEnter(); }
            });
        } else {
            tv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { onBack(); }
            });
        }
        row.addView(tv);
    }

    private void buildPanel() {
        panel = (LinearLayout) findViewById(R.id.panel);
        panel.setPadding(dp(KEY_SIDE), 0, dp(KEY_SIDE), 0);

        panelTitle = new TextView(this);
        panelTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        panelTitle.setTypeface(Typeface.DEFAULT_BOLD);
        panelTitle.setTextColor(INK);
        panelTitle.setGravity(Gravity.CENTER);
        panel.addView(panelTitle);

        panelSub = new TextView(this);
        panelSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        panelSub.setTextColor(SECONDARY);
        panelSub.setGravity(Gravity.CENTER);
        panelSub.setPadding(0, dp(4), 0, 0);
        panel.addView(panelSub);

        TextView copy = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(16);
        copy.setLayoutParams(lp);
        copy.setGravity(Gravity.CENTER);
        copy.setText("Copy result");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        copy.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(10));
        d.setColor(INK);
        copy.setBackground(d);
        copy.setTextColor(0xFFFFFFFF);
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { copyResult(true); }
        });
        panel.addView(copy);
    }

    // ------------------------------------------------------------------ painting

    private void paintCell(TextView tv, String ch, int state) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(6));
        int fill, stroke, txt;
        if (state == 2)      { fill = CORRECT; stroke = CORRECT; txt = 0xFFFFFFFF; }
        else if (state == 1) { fill = PRESENT; stroke = PRESENT; txt = 0xFFFFFFFF; }
        else if (state == 0) { fill = ABSENT;  stroke = ABSENT;  txt = 0xFFFFFFFF; }
        else if (ch.length() > 0) { fill = 0xFFFFFFFF; stroke = TILE_TYPED; txt = INK; }
        else                 { fill = 0xFFFFFFFF; stroke = TILE_EMPTY; txt = INK; }
        d.setColor(fill);
        if (state < 0) d.setStroke(dp(2), stroke);   // revealed tiles carry no border
        tv.setBackground(d);
        tv.setText(ch);
        tv.setTextColor(txt);
    }

    /** Correct beats present beats absent. Ruled-out keys go ghosted, not dark. */
    private void styleKey(TextView tv, int state) {
        int kind = tv.getTag() instanceof Integer ? ((Integer) tv.getTag()).intValue() : 0;
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(8));
        int fill, txt;
        if (state == 2)      { fill = CORRECT;      txt = 0xFFFFFFFF; }
        else if (state == 1) { fill = PRESENT;      txt = 0xFFFFFFFF; }
        else if (state == 0) { fill = KEY_RULED_BG; txt = KEY_RULED_FG; }
        else if (kind == 1)  { fill = INK;          txt = 0xFFFFFFFF; }   // enter
        else                 { fill = KEY_UNUSED;   txt = INK; }
        d.setColor(fill);
        tv.setBackground(d);
        tv.setTextColor(txt);
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        String ansU = game.answerUpper();
        int lastRow = game.guesses.size() - 1;

        for (int r = 0; r < Game.ROWS; r++) {
            if (flipping && r == lastRow) {
                continue;   // mid-flip: leave the row exactly as it was typed
            }
            if (r < game.guesses.size()) {
                String g = game.guesses.get(r);
                int[] st = Game.evaluate(g, ansU);
                for (int c = 0; c < Game.COLS; c++) {
                    paintCell(cells[r][c], g.substring(c, c + 1), st[c]);
                }
            } else if (r == game.guesses.size() && !game.finished()) {
                for (int c = 0; c < Game.COLS; c++) {
                    String ch = c < typed.length() ? typed.substring(c, c + 1) : "";
                    paintCell(cells[r][c], ch, -1);
                }
            } else {
                for (int c = 0; c < Game.COLS; c++) paintCell(cells[r][c], "", -1);
            }
        }

        // Keyboard colours land after the flip, so they never spoil the reveal.
        if (!flipping) {
            Map<Character, Integer> best = new HashMap<Character, Integer>();
            for (String g : game.guesses) {
                int[] st = Game.evaluate(g, ansU);
                for (int c = 0; c < Game.COLS; c++) {
                    char ch = g.charAt(c);
                    Integer cur = best.get(ch);
                    if (cur == null || st[c] > cur.intValue()) best.put(ch, Integer.valueOf(st[c]));
                }
            }
            for (Map.Entry<Character, TextView> e : keyViews.entrySet()) {
                Integer v = best.get(e.getKey());
                styleKey(e.getValue(), v == null ? -1 : v.intValue());
            }
        }

        titleTv.setText("Wordle");
        subTv.setText((game.puzzleNo >= 0 ? "No. " + withCommas(game.puzzleNo) + " \u00B7 " : "")
                + prettyDate(game.date));
        streakTv.setText("\uD83D\uDD25 " + game.streak);

        // The slot carries the fetch state, and transient errors once the word is loaded.
        if (game.answer == null) {
            slotTv.setText(fetching
                    ? "Loading today's word\u2026"
                    : "Couldn't reach NYT \u2014 tap to retry");
            slotTv.setOnClickListener(fetching ? null : new View.OnClickListener() {
                public void onClick(View v) { fetchAnswer(); }
            });
        } else {
            slotTv.setOnClickListener(null);
        }

        updatePanel();
    }

    private void updatePanel() {
        if (game.finished()) {
            keyboard.setVisibility(View.GONE);
            panel.setVisibility(View.VISIBLE);
            panelTitle.setText(game.won
                    ? "Solved in " + game.guesses.size()
                    : "The word was " + game.answer.toUpperCase(Locale.US));
            panelSub.setText("Next puzzle in " + untilMidnight());
            ui.removeCallbacks(countdownTick);
            ui.postDelayed(countdownTick, 30000);
        } else {
            panel.setVisibility(View.GONE);
            keyboard.setVisibility(View.VISIBLE);
            ui.removeCallbacks(countdownTick);
        }
    }

    private void showMessage(String msg) {
        slotTv.setText(msg);
        ui.removeCallbacks(msgClear);
        ui.postDelayed(msgClear, 1800);
    }

    // ------------------------------------------------------------------ input

    private void onLetter(char c) {
        if (game.answer == null || game.finished() || flipping) return;
        if (typed.length() >= Game.COLS) return;
        typed = typed + c;
        render();
    }

    private void onBack() {
        if (game.answer == null || game.finished() || flipping) return;
        if (typed.length() > 0) {
            typed = typed.substring(0, typed.length() - 1);
            render();
        }
    }

    private void onEnter() {
        if (game.answer == null || game.finished() || flipping) return;
        if (typed.length() < Game.COLS) { showMessage("Not enough letters"); rejectRow(); return; }
        if (!dict.isEmpty() && !dict.contains(typed)) { showMessage("Not in word list"); rejectRow(); return; }

        final String guess = typed;
        game.submitGuess(guess);
        typed = "";
        final int row = game.guesses.size() - 1;
        final int[] states = Game.evaluate(guess, game.answerUpper());

        flipping = true;
        render();
        flipRow(row, guess, states, new Runnable() {
            public void run() {
                flipping = false;
                render();
                WordleWidget.updateAll(MainActivity.this);
                if (game.won) copyResult(false);
            }
        });
    }

    /** Left-to-right 3D flip, colour swapping at 90 degrees. */
    private void flipRow(final int row, final String guess, final int[] states, final Runnable done) {
        final int STAGGER = 70, HALF = 110;
        for (int c = 0; c < Game.COLS; c++) {
            final TextView cell = cells[row][c];
            final int state = states[c];
            final String ch = guess.substring(c, c + 1);
            cell.setPivotY(cell.getHeight() / 2f);
            cell.setCameraDistance(dp(8000));
            cell.animate().rotationX(90f).setStartDelay(c * STAGGER).setDuration(HALF).start();
            ui.postDelayed(new Runnable() {
                public void run() {
                    paintCell(cell, ch, state);
                    cell.animate().rotationX(0f).setDuration(HALF).start();
                }
            }, c * STAGGER + HALF);
        }
        ui.postDelayed(done, Game.COLS * STAGGER + HALF * 2 + 60);
    }

    private void rejectRow() {
        int row = Math.min(game.guesses.size(), Game.ROWS - 1);
        View rowView = (View) cells[row][0].getParent();
        ObjectAnimator shake = ObjectAnimator.ofFloat(rowView, "translationX",
                0f, -dp(8), dp(8), -dp(6), dp(6), 0f);
        shake.setDuration(300);
        shake.start();
        int constant = Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.REJECT
                : HapticFeedbackConstants.LONG_PRESS;
        rowView.performHapticFeedback(constant);
    }

    // ------------------------------------------------------------------ answer fetch

    private void fetchAnswer() {
        if (fetching) return;
        fetching = true;
        render();
        final String url = ENDPOINT + game.date + ".json";

        new Thread(new Runnable() {
            public void run() {
                String sol = null;
                int no = -1;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(10000);
                    c.setRequestProperty("User-Agent", "WordleLite/1.0 (personal use)");
                    if (c.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(
                                new InputStreamReader(c.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                        JSONObject j = new JSONObject(sb.toString());
                        sol = j.getString("solution").toLowerCase(Locale.US);
                        // days_since_launch is the puzzle number. The "id" field is NOT it -
                        // it is an unstable internal id that jumps between consecutive days.
                        if (j.has("days_since_launch")) no = j.optInt("days_since_launch", -1);
                    }
                    c.disconnect();
                } catch (Throwable t) {
                    sol = null;
                }
                final String fsol = sol;
                final int fno = no;
                ui.post(new Runnable() {
                    public void run() {
                        fetching = false;
                        if (fsol != null) game.setAnswer(fsol, fno);
                        render();
                        WordleWidget.updateAll(MainActivity.this);
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ extras

    private void loadDictionary() {
        try {
            InputStream in = getAssets().open("words.txt");
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim().toUpperCase(Locale.US);
                if (line.length() == Game.COLS) dict.add(line);
            }
            br.close();
        } catch (Throwable t) {
            // No dictionary -> accept any 5-letter guess.
        }
    }

    private String prettyDate(String iso) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            SimpleDateFormat out = new SimpleDateFormat("d MMMM", Locale.US);
            return out.format(in.parse(iso));
        } catch (Throwable t) {
            return iso;
        }
    }

    private String withCommas(int n) {
        return String.format(Locale.US, "%,d", n);
    }

    private String untilMidnight() {
        Calendar mid = Calendar.getInstance();
        mid.add(Calendar.DAY_OF_YEAR, 1);
        mid.set(Calendar.HOUR_OF_DAY, 0);
        mid.set(Calendar.MINUTE, 0);
        mid.set(Calendar.SECOND, 0);
        mid.set(Calendar.MILLISECOND, 0);
        long ms = Math.max(0, mid.getTimeInMillis() - System.currentTimeMillis());
        long h = ms / 3600000L;
        long m = (ms % 3600000L) / 60000L;
        return h > 0 ? h + "h " + m + "m" : Math.max(1, m) + "m";
    }

    private String resultText() {
        String score = game.won ? String.valueOf(game.guesses.size())
                : (game.lost ? "X" : String.valueOf(game.guesses.size()));
        StringBuilder sb = new StringBuilder();
        sb.append("Wordle ").append(withCommas(game.puzzleNo)).append(" ").append(score).append("/6\n\n");
        String ansU = game.answerUpper();
        for (String g : game.guesses) {
            int[] st = Game.evaluate(g, ansU);
            for (int c = 0; c < Game.COLS; c++) {
                sb.append(st[c] == 2 ? E_GREEN : (st[c] == 1 ? E_YELLOW : E_BLACK));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private void copyResult(boolean announce) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Wordle", resultText()));
            if (announce) toast("Result copied");
        } catch (Throwable t) {
            toast("Couldn't copy");
        }
    }

    private void showStats() {
        int pct = game.played == 0 ? 0 : (int) Math.round(100.0 * game.wins / game.played);
        StringBuilder sb = new StringBuilder();
        sb.append("Played: ").append(game.played)
          .append("    Win %: ").append(pct)
          .append("\nStreak: ").append(game.streak)
          .append("    Max streak: ").append(game.maxStreak).append("\n\n");
        for (int i = 0; i < Game.ROWS; i++) {
            sb.append(i + 1).append("/6  ");
            for (int k = 0; k < game.dist[i]; k++) sb.append('\u2588');
            sb.append("  ").append(game.dist[i]).append('\n');
        }
        new AlertDialog.Builder(this)
                .setTitle("Stats")
                .setMessage(sb.toString())
                .setPositiveButton("Close", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { }
                })
                .show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
