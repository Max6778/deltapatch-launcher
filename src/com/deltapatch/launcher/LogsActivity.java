package com.deltapatch.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.Arrays;
import java.util.Comparator;

/** Full-page crash and launcher log reader with share support. */
public final class LogsActivity extends Activity {
    private boolean showingLog;
    @Override protected void onCreate(Bundle b){super.onCreate(b);LauncherUi.applyWindow(this);showList();}
    private void showList(){
        showingLog=false;LinearLayout page=LauncherUi.page(this);page.addView(LauncherUi.title(this,"Logs"));page.addView(LauncherUi.muted(this,"Crash reports and launcher notes"));
        ScrollView scroll=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        File[] fs=CrashLog.dir(this).listFiles();if(fs==null)fs=new File[0];Arrays.sort(fs,new Comparator<File>(){public int compare(File a,File b){return Long.compare(b.lastModified(),a.lastModified());}});
        if(fs.length==0)list.addView(LauncherUi.muted(this,"No logs saved yet."));
        for(File f:fs){LinearLayout card=LauncherUi.card(this);LinearLayout.LayoutParams lp=LauncherUi.row();lp.bottomMargin=LauncherUi.dp(this,8);card.setLayoutParams(lp);card.addView(LauncherUi.heading(this,f.getName()));card.addView(LauncherUi.muted(this,Store.human(f.length())+"  ·  "+android.text.format.DateFormat.format("yyyy-MM-dd HH:mm",f.lastModified())));card.setOnClickListener(v->showFile(f));list.addView(card);}
        page.addView(LauncherUi.button(this,"Save the game’s system log",v->saveSystemLog(),false));page.addView(LauncherUi.button(this,"Done",v->finish(),true));Store.prefs(this).edit().putLong("crashSeen",System.currentTimeMillis()).apply();setContentView(page);
    }
    private void saveSystemLog(){LinearLayout page=LauncherUi.page(this);page.addView(LauncherUi.title(this,"Save system log"));page.addView(LauncherUi.muted(this,"Reading the recent game log…"));setContentView(page);new Thread(()->{File f=CrashLog.capture(getApplicationContext());runOnUiThread(()->{if(f==null){page.removeAllViews();page.addView(LauncherUi.title(this,"Could not read the system log"));page.addView(LauncherUi.button(this,"Back to logs",v->showList(),true));}else showFile(f);});}).start();}
    private void showFile(File f){showingLog=true;String text;try{byte[] b=Store.readBytes(f);text=new String(b,0,Math.min(b.length,120*1024),"UTF-8");}catch(Exception e){text="Cannot read this log: "+e;}final String shown=text;LinearLayout page=LauncherUi.page(this);page.addView(LauncherUi.title(this,f.getName()));ScrollView scroll=new ScrollView(this);TextView body=LauncherUi.text(this,text);body.setTextSize(12);body.setTextIsSelectable(true);scroll.addView(body);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));page.addView(LauncherUi.button(this,"Share log",v->{Intent i=new Intent(Intent.ACTION_SEND);i.setType("text/plain");i.putExtra(Intent.EXTRA_TEXT,shown);startActivity(Intent.createChooser(i,"Share log"));},false));page.addView(LauncherUi.button(this,"Back to logs",v->showList(),true));setContentView(page);}
    @Override public void onBackPressed(){if(showingLog){showList();return;}super.onBackPressed();}
}
