package com.deltapatch.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.File;

/** Dedicated full-screen view for one installed mod. */
public final class ModDetailsActivity extends Activity {
    private static final int REQ_MUSIC=31;
    private Mod mod;
    @Override protected void onCreate(Bundle b){super.onCreate(b);LauncherUi.applyWindow(this);mod=Mod.byId(this,getIntent().getStringExtra("id"));if(mod==null){new AlertDialog.Builder(this).setMessage("This mod is no longer installed.").setPositiveButton("OK",(d,w)->finish()).show();return;}render();}
    private void render(){
        LinearLayout page=LauncherUi.page(this);page.addView(LauncherUi.title(this,mod.name));page.addView(LauncherUi.muted(this,"MOD DETAILS  ·  "+(mod.chapter==0?"CHAPTER SELECT":"CHAPTER "+mod.chapter)));
        ScrollView scroll=new ScrollView(this);LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(0,LauncherUi.dp(this,14),0,LauncherUi.dp(this,12));scroll.addView(content);
        LinearLayout info=LauncherUi.card(this);info.addView(LauncherUi.heading(this,"About this mod"));StringBuilder s=new StringBuilder();s.append("Chapter: ").append(mod.chapter==0?"menu":mod.chapter).append('\n');if(!mod.version.isEmpty())s.append("Version: ").append(mod.version).append('\n');if(!mod.author.isEmpty())s.append("Author: ").append(mod.author).append('\n');if(!mod.source.isEmpty())s.append("Patch: ").append(mod.source).append('\n');s.append("Patch size: ").append(Store.human(mod.patch().length())).append('\n').append("Music files: ").append(mod.oggs().size()).append('\n');String fit=mod.fit(this);s.append("Game file fit: ").append(fit.isEmpty()?"not checked yet":fit.equals("none")?"no matching game file":"fits "+fit);info.addView(LauncherUi.text(this,s.toString()));content.addView(info);
        if(!mod.description.isEmpty()){LinearLayout desc=LauncherUi.card(this);LinearLayout.LayoutParams lp=LauncherUi.row();lp.topMargin=LauncherUi.dp(this,10);desc.setLayoutParams(lp);desc.addView(LauncherUi.heading(this,"Description"));String text=mod.description.length()>4000?mod.description.substring(0,4000)+"…":mod.description;desc.addView(LauncherUi.text(this,text));content.addView(desc);}
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        page.addView(LauncherUi.button(this,"Check against game files",v->action("check"),false));
        page.addView(LauncherUi.button(this,"Import game file for this chapter",v->action("game_file"),false));
        page.addView(LauncherUi.button(this,"Add music (.ogg)",v->pickMusic(),false));
        if(mod.url.startsWith("http"))page.addView(LauncherUi.button(this,"Open mod page",v->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(mod.url))),false));
        page.addView(LauncherUi.button(this,"Remove mod",v->new AlertDialog.Builder(this).setTitle("Remove this mod?").setMessage("Remove “"+mod.name+"” and its music files?").setPositiveButton("Remove",(d,w)->{mod.delete(this);setResult(RESULT_OK);finish();}).setNegativeButton("Cancel",null).show(),false));
        page.addView(LauncherUi.button(this,"Back to mods",v->finish(),true));setContentView(page);
    }
    private void action(String value){Intent r=new Intent();r.putExtra("action",value);r.putExtra("id",mod.id);r.putExtra("chapter",mod.chapter);setResult(RESULT_OK,r);finish();}
    private void pickMusic(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("audio/ogg");i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,REQ_MUSIC);}
    @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req!=REQ_MUSIC||res!=RESULT_OK||data==null)return;int copied=0;try{if(data.getClipData()!=null){for(int i=0;i<data.getClipData().getItemCount();i++){Uri u=data.getClipData().getItemAt(i).getUri();Store.copyFromUri(this,u,mod.oggDir());copied++;}}else if(data.getData()!=null){Store.copyFromUri(this,data.getData(),mod.oggDir());copied++;}new AlertDialog.Builder(this).setMessage(copied+" music file(s) added.").setPositiveButton("OK",(d,w)->render()).show();}catch(Exception e){new AlertDialog.Builder(this).setMessage("Could not copy music: "+e.getMessage()).setPositiveButton("OK",null).show();}}
}
