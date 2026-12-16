package app.searchbridge.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

/** Blank-tab customization adapted from Search for macOS. Copyright 2026 Office Commun, MIT. */
final class HomeTheme {
    enum Choice {
        OFF(R.string.home_theme_plain, 0, 0),

        STONE(R.string.home_theme_stone, 0xffedeae4, 0xff32363a),
        SAND(R.string.home_theme_sand, 0xfff2e5cc, 0xff40372c),
        CLAY(R.string.home_theme_clay, 0xffeddfd7, 0xff403130),
        ROSEWOOD(R.string.home_theme_rosewood, 0xffead8db, 0xff402c36),
        OLIVE(R.string.home_theme_olive, 0xffe6e8cd, 0xff383c2b),
        MOSS(R.string.home_theme_moss, 0xffdce9ce, 0xff2c3c2e),
        PINE(R.string.home_theme_pine, 0xffdbeada, 0xff1d392e),
        TEAL(R.string.home_theme_teal, 0xffd2ebe6, 0xff1b3738),
        SLATE(R.string.home_theme_slate, 0xffdee8ef, 0xff253747),
        DENIM(R.string.home_theme_denim, 0xffdce5f6, 0xff233554),
        LILAC(R.string.home_theme_lilac, 0xffebe2f1, 0xff37304d),
        MULBERRY(R.string.home_theme_mulberry, 0xffeddfeb, 0xff402d47),

        MIST(R.string.home_theme_mist, 0xfff0f1ea, 0xffd9e4ea, 0xff343638, 0xff263343),
        DUNE(R.string.home_theme_dune, 0xfff7edd8, 0xffe6d3bb, 0xff40372b, 0xff45312b),
        AMBER(R.string.home_theme_amber, 0xfffaebc9, 0xffedcfbe, 0xff463822, 0xff492e30),
        DAWN(R.string.home_theme_dawn, 0xfffbefd5, 0xffdccae4, 0xff453622, 0xff382e49),
        ORCHARD(R.string.home_theme_orchard, 0xfff1edcf, 0xffcbe5c6, 0xff3a3e24, 0xff23402d),
        GROVE(R.string.home_theme_grove, 0xffe4efd7, 0xffc6e4db, 0xff283a29, 0xff203c37),
        TIDE(R.string.home_theme_tide, 0xffe6f4dd, 0xffbadde5, 0xff1b3d33, 0xff203149),
        GLACIER(R.string.home_theme_glacier, 0xffe3f1fb, 0xffc3e4f0, 0xff263747, 0xff1e3946),
        RAIN(R.string.home_theme_rain, 0xffe1eff0, 0xffc7d4ec, 0xff233d45, 0xff292f49),
        TWILIGHT(R.string.home_theme_twilight, 0xffdde6f6, 0xffd8cfeb, 0xff233250, 0xff392d4d),
        WISTERIA(R.string.home_theme_wisteria, 0xffe6ddf4, 0xffefd8e9, 0xff3b3051, 0xff452c42),
        BLOOM(R.string.home_theme_bloom, 0xfff9dfdc, 0xffd9d4f4, 0xff492b3c, 0xff2e3153);

        final int label;
        final int lightStart, lightEnd, darkStart, darkEnd;

        Choice(int label, int light, int dark) {
            this(label, light, light, dark, dark);
        }

        Choice(int label, int lightStart, int lightEnd, int darkStart, int darkEnd) {
            this.label = label;
            this.lightStart = lightStart;
            this.lightEnd = lightEnd;
            this.darkStart = darkStart;
            this.darkEnd = darkEnd;
        }

        boolean gradient() {
            return lightStart != lightEnd || darkStart != darkEnd;
        }
    }

    private final SharedPreferences preferences;

    HomeTheme(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("home_theme", Context.MODE_PRIVATE);
    }

    Choice choice() {
        try {
            return Choice.valueOf(preferences.getString("choice", Choice.OFF.name()));
        } catch (IllegalArgumentException ex) {
            return Choice.OFF;
        }
    }

    void select(Choice choice) {
        preferences.edit().putString("choice", choice.name()).apply();
    }

    Drawable background(boolean dark, int paper) {
        return background(choice(), dark, paper);
    }

    int topColor(boolean dark, int paper) {
        Choice selected = choice();
        return selected == Choice.OFF ? paper : dark ? selected.darkStart : selected.lightStart;
    }

    Drawable background(Choice selection, boolean dark, int paper) {
        if (selection == Choice.OFF) return new ColorDrawable(paper);
        int start = dark ? selection.darkStart : selection.lightStart;
        int end = dark ? selection.darkEnd : selection.lightEnd;
        if (start == end) return new ColorDrawable(start);
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {start, end});
    }

}
