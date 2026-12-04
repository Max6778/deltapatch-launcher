package com.deltapatch.launcher;

import android.content.Context;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small shared style helpers for the launcher’s native Java screens. */
final class LauncherUi {
    static final int BG=0xff101318, SURFACE=0xff1a2028, SURFACE_RAISED=0xff222a34;
    static final int TEXT=0xfff3f5f7, MUTED=0xffaab5c2, ACCENT=0xffa9d5ff, BORDER=0xff303a46;
    private LauncherUi() { }
    static void applyWindow(Activity a){a.getWindow().setStatusBarColor(BG);a.getWindow().setNavigationBarColor(BG);a.getWindow().getDecorView().setSystemUiVisibility(0);}
    static LinearLayout page(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(c,18),dp(c,14),dp(c,18),dp(c,12));l.setBackgroundColor(BG);return l;}
    static LinearLayout card(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(c,14),dp(c,12),dp(c,14),dp(c,12));GradientDrawable d=shape(c,SURFACE,true);l.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22ffffff),d,shape(c,0xffffffff,false)));return l;}
    static TextView title(Context c,String value){TextView t=text(c,value);t.setTextSize(25);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(0,0,0,dp(c,5));return t;}
    static TextView heading(Context c,String value){TextView t=text(c,value);t.setTextSize(17);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    static TextView text(Context c,String value){TextView t=new TextView(c);t.setText(value);t.setTextColor(TEXT);t.setTextSize(14);return t;}
    static TextView muted(Context c,String value){TextView t=text(c,value);t.setTextColor(MUTED);t.setTextSize(13);return t;}
    static Button button(Context c,String label,View.OnClickListener click,boolean primary){Button b=new Button(c);b.setText(label);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setTextSize(14);b.setMinHeight(dp(c,48));b.setOnClickListener(click);GradientDrawable d=shape(c,primary?ACCENT:SURFACE_RAISED,!primary);b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary?0x33000000:0x33ffffff),d,shape(c,0xffffffff,false)));return b;}
    private static GradientDrawable shape(Context c,int color,boolean border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,16));if(border)d.setStroke(dp(c,1),BORDER);return d;}
    static LinearLayout.LayoutParams row(){return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);}
    static int dp(Context c,int n){return (int)(n*c.getResources().getDisplayMetrics().density+0.5f);}
}
