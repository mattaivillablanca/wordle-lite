package com.mattv.wordlelite;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import java.util.Locale;

/** Home screen widget: today's puzzle status, streak, one tap to play. */
public class WordleWidget extends AppWidgetProvider {

    public static void updateAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            ComponentName cn = new ComponentName(c, WordleWidget.class);
            int[] ids = m.getAppWidgetIds(cn);
            for (int i = 0; i < ids.length; i++) update(c, m, ids[i]);
        } catch (Throwable t) {
            // widget host unavailable - nothing to do
        }
    }

    static void update(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_wordle);
        Game g = Game.load(c);

        String status;
        if (g.answer == null) {
            status = "Tap to load today's word";
        } else if (g.won) {
            status = "Solved in " + g.guesses.size() + "/6";
        } else if (g.lost) {
            status = "Answer: " + g.answer.toUpperCase(Locale.US);
        } else if (g.guesses.size() > 0) {
            status = "In progress \u2014 " + g.guesses.size() + "/6";
        } else {
            status = "Not played yet";
        }

        v.setTextViewText(R.id.w_title, g.puzzleNo >= 0
                ? "Wordle " + String.format(Locale.US, "%,d", g.puzzleNo) : "Wordle");
        v.setTextViewText(R.id.w_status, status);
        v.setTextViewText(R.id.w_streak, "\uD83D\uDD25 " + g.streak);

        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.w_root, pi);

        m.updateAppWidget(id, v);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int i = 0; i < ids.length; i++) update(c, m, ids[i]);
    }
}
