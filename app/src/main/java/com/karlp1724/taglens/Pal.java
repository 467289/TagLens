package com.karlp1724.taglens;

import android.content.Context;
import android.content.res.Configuration;

/** Colours; follows the phone's light/dark setting. */
final class Pal {
    private Pal() { }
    static boolean dark;
    static void load(Context c) {
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
    static int theme() { return dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar; }
    static int dialog() { return dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert; }
    static int bg()      { return dark ? 0xFF111318 : 0xFFF2F4F8; }
    static int card()    { return dark ? 0xFF1C2028 : 0xFFFFFFFF; }
    static int text()    { return dark ? 0xFFE8EAED : 0xFF1A1F2B; }
    static int sub()     { return dark ? 0xFF9AA4B2 : 0xFF6B7485; }
    static int line()    { return dark ? 0xFF2C323C : 0xFFE3E7EE; }
    static int chip()    { return dark ? 0xFF262C36 : 0xFFEEF1F6; }
    static int field()   { return dark ? 0xFF161A21 : 0xFFF6F8FB; }
    static final int ACCENT = 0xFFE5484D;     // TagLens red
    static final int ACCENT2 = 0xFF7C3AED;    // violet
    static int header1() { return dark ? 0xFF3A1D3F : 0xFFE5484D; }
    static int header2() { return dark ? 0xFF1E1B3A : 0xFF7C3AED; }
}
