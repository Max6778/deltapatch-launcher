package com.deltapatch.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.content.Intent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;

/** Full-page controls for the launcher preferences. */
public final class SettingsActivity extends Activity {
    private LinearLayout rows;
    private final String[] modes={"Auto", "Launcher buttons", "Game’s own controls"};
    private final String[] sizes={"Small", "Medium", "Large"};
    private final String[] alphas={"Faint", "Normal", "Strong"};
    private final String[] orients={"Landscape locked", "Reverse landscape", "Follow sensor"};
    @Override protected void onCreate(Bundle b){super.onCreate(b);LauncherUi.applyWindow(this);render();}
    private void render(){
        LinearLayout page=LauncherUi.page(this);page.addView(LauncherUi.title(this,"Settings"));page.addView(LauncherUi.muted(this,"Touch controls and launcher storage"));
        ScrollView scroll=new ScrollView(this);rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        row("Touch controls",modes[Store.prefs(this).getInt("ctlmode",0)],"Auto uses launcher buttons when a mod has no built-in controls.",()->cycle("ctlmode",3));
        row("Button size",sizes[Store.prefs(this).getInt("ctlsize",1)],"Size of the launcher’s on-screen buttons.",()->cycle("ctlsize",3));
        row("Button opacity",alphas[Store.prefs(this).getInt("ctlalpha",1)],"How visible the launcher’s buttons are in-game.",()->cycle("ctlalpha",3));
        row("Screen orientation",orients[Store.prefs(this).getInt("orient",0)],"Sensor rotation may flip the screen while you play.",()->cycle("orient",3));
        row("Reset button layouts","Reset all","Remove custom in-game button layouts.",()->new AlertDialog.Builder(this).setTitle("Reset button layouts?").setMessage("All saved layouts will be removed.").setPositiveButton("Reset",(d,w)->{PadLayout.deleteAll(this);render();}).setNegativeButton("Cancel",null).show());
        long cache=dirSize(Store.dir(this,"built"))+dirSize(Store.dir(this,"tmp"));
        row("Build cache",Store.human(cache),"Clear generated files. The next Play rebuilds the chapters.",()->new AlertDialog.Builder(this).setTitle("Clear build cache?").setPositiveButton("Clear",(d,w)->{clear(Store.dir(this,"built"));clear(Store.dir(this,"tmp"));render();}).setNegativeButton("Cancel",null).show());
        row("Logs","View launcher logs","Open recent crash and launcher notes.",()->startActivity(new Intent(this,LogsActivity.class)));
        page.addView(LauncherUi.button(this,"Done",v->finish(),true));setContentView(page);
    }
    private void row(String title,String value,String hint,Runnable action){LinearLayout card=LauncherUi.card(this);LinearLayout.LayoutParams lp=LauncherUi.row();lp.bottomMargin=LauncherUi.dp(this,9);card.setLayoutParams(lp);LinearLayout top=new LinearLayout(this);top.setGravity(android.view.Gravity.CENTER_VERTICAL);TextView a=LauncherUi.heading(this,title);top.addView(a,new LinearLayout.LayoutParams(0,-2,1));TextView val=LauncherUi.muted(this,value);val.setGravity(android.view.Gravity.RIGHT);top.addView(val);card.addView(top);TextView desc=LauncherUi.muted(this,hint);desc.setPadding(0,LauncherUi.dp(this,5),0,0);card.addView(desc);card.setMinimumHeight(LauncherUi.dp(this,76));card.setOnClickListener(v->action.run());rows.addView(card);}
    private void cycle(String key,int count){Store.prefs(this).edit().putInt(key,(Store.prefs(this).getInt(key,0)+1)%count).apply();render();}
    private static long dirSize(File d){long n=0;File[]fs=d.listFiles();if(fs!=null)for(File f:fs)n+=f.isDirectory()?dirSize(f):f.length();return n;}
    private static void clear(File d){File[]fs=d.listFiles();if(fs!=null)for(File f:fs){if(f.isDirectory())clear(f);f.delete();}}
}
