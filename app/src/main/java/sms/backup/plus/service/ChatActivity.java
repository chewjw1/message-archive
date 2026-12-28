// Private 3.1 on-device review. Each message is reopened and fingerprint-checked before display.
package sms.backup.plus.service;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import sms.backup.plus.service.ChatMeta.*;

public final class ChatActivity extends LocalScreen {
    private int generation,year=-1,offset;
    private Format format;
    private Chat size;
    private boolean edit;
    private SharedPreferences prefs;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=MessageFilter.settings(this);
        edit=getIntent().getBooleanExtra("edit",false);
        if(edit){
            try{settings();}catch(IllegalStateException unavailable){note("Couldn’t unlock saved names. No changes made.");finish();}
        }else {year=getIntent().getIntExtra("year",-1);load();}
    }
    private void settings(){
        banner("Names and numbers","Names appear in new Gmail backups. These settings stay on this phone.");
        EditText me=field(card(WHITE),"My numbers","Add current and past numbers to leave them out of group names.",Privacy315.option(this,prefs,"self"),0x423050);
        me.setHint("+1 202 555 0134");
        EditText aliases=field(card(WHITE),"Custom names","These override Contacts for all years. Add one name per line.",Privacy315.option(this,prefs,"aliases"),0x423051);
        aliases.setHint("2025550198 = Alex\n2025550123 = Sam at work");
        LinearLayout b=card(WHITE);

        Switch prior=new Switch(this);prior.setChecked(prefs.getBoolean("history",true));prior.setText(sms.backup.plus.R.string.use_prior_names);
        prior.setTextColor(NAVY);prior.setTextSize(16);prior.setMinHeight(px(52));prior.setSwitchPadding(px(8));b.addView(prior,new LinearLayout.LayoutParams(-1,-2));
        label(b,"When on, Gmail scans save names and coded phone numbers on this device. Turn off before scanning to skip this.",14,MUTED,false);
        ui.row(b,"How names are chosen","help",()->new AlertDialog.Builder(this)
            .setTitle("How names are chosen")
            .setMessage("Custom names come first, then exact matches in Contacts if allowed. An older name needs two matching texts and no conflicting names. Check numbers that changed owners.")
            .setPositiveButton("Done",null).show());
        action(b,"Save names",true,()->{
            String mine=me.getText().toString().trim(),labels=aliases.getText().toString().trim();
            try{
                Map<String,String> rows=NameBook.aliases(labels);
                for(String v:mine.split("[\n,;]")){
                    if(v.trim().isEmpty())continue;
                    String key=NameBook.number(v);
                    if(!key.matches("[+]?[0-9]{7,15}")){me.setError("Enter one complete phone number per line.");return;}
                    if(rows.containsKey(key)){me.setError("Remove your own number from the name list.");return;}
                }
            }catch(IllegalArgumentException ex){aliases.setError(ex.getMessage());return;}
            SharedPreferences.Editor edit=prefs.edit().putBoolean("history",prior.isChecked());
            try{Privacy315.protect(this,edit,"self",mine);Privacy315.protect(this,edit,"aliases",labels);}
            catch(IllegalStateException unavailable){note("Couldn’t protect names. No changes saved.");return;}
            if(!MessageFilter.save(this,edit)){
                note("Wait for the current job to finish.");return;
            }
            Vault.prefs(this).edit().putString("last","Names saved. Check for new items to see them.").apply();
            GroupWorker.schedule(this);
            finish();
        });
        action(b,"Cancel",false,this::finish);
        root.requestFocus();
    }
    private void load(){
        int g=++generation;
        root.removeAllViews();
        banner("Phone messages","Loading…");
        final int y=year,pg=offset;final Format f=format;final Chat z=size;
        String email=Vault.prefs(this).getString("account","");
        loader.execute(()->{
            try(GapBook book=new GapBook(this)){
                GapBook.Page result=book.load(y,f,z,pg,MessageFilter.revision(this),email);
                if(result.valid&&!result.records.isEmpty()){
                    Device device=new Device(this,"");
                    try(Index i=result.local||email.isEmpty()?null:new Index(this,email)){
                        device.names.bind(i);
                        for(GapBook.Entry e:result.records){
                            if(Thread.currentThread().isInterrupted())return;
                            e.resolve(device);
                        }
                    }
                }
                runOnUiThread(()->{if(!isDestroyed()&&g==generation)render(result);});
            }catch(RuntimeException ex){
                runOnUiThread(()->{if(g==generation&&!isDestroyed()){
                    root.removeAllViews();banner("Can’t load messages","Check phone permissions and run a new check.");
                }});
            }
        });
    }
    private static String n(int i){return String.format(Locale.US,"%,d",i);}
    private static String yearTitle(int y){return y<0?"All years":y==0?"No date":String.valueOf(y);}
    private void picker(String title,List<String> labels,java.util.function.IntConsumer pick){
        new AlertDialog.Builder(this).setTitle(title).setItems(labels.toArray(new String[0]),(d,i)->{
            pick.accept(i);offset=0;load();
        }).setNegativeButton("Cancel",null).show();
    }
    void render(GapBook.Page p){
        root.removeAllViews();
        scroll.scrollTo(0,0);
        if(!p.valid){
            banner("Phone messages","Tap Check for new items on Backup first.");return;
        }
        banner(p.local?"Phone messages":"Ready to back up",p.local?"Messages on this phone before checking Gmail.":
            "Yearly counts include selected calls.");
        LinearLayout years=card(WHITE);
        if(p.changed)label(years,"Settings changed. Check again before backing up.",15,TEAL,true);
        label(years,"By year",19,NAVY,true);
        for(Map.Entry<Integer,int[]> record:p.years.entrySet()){
            int y=record.getKey();if(year>=0&&year!=y)continue;int[] a=record.getValue();
            String summary=yearTitle(y)+"    ·    "+n(a[0])+(p.local?" kept":" to back up")+"\n"+
                (p.local?"":n(a[1])+" in Gmail   ·   ")+n(a[2])+" skipped   ·   "+n(a[3])+" to check";
            action(years,summary,year==y,()->{year=year==y?-1:y;offset=0;format=null;size=null;load();}).setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        }
        if(year>=0)action(years,"Show all years",false,()->{year=-1;offset=0;format=null;size=null;load();});
        LinearLayout filters=card(WHITE);
        label(filters,"Conversations   ·   "+yearTitle(year),19,NAVY,true);
        List<String> transports=new ArrayList<>(),groups=new ArrayList<>();
        List<Format> ff=new ArrayList<>();List<Chat> zz=new ArrayList<>();
        transports.add("All formats");ff.add(null);groups.add("All chat sizes");zz.add(null);
        for(Format f:Format.values())if(p.formats.containsKey(f)){ff.add(f);transports.add(f.title+"   ·   "+n(p.formats.get(f)));}
        for(Chat z:Chat.values())if(p.sizes.containsKey(z)){zz.add(z);groups.add(z.title+"   ·   "+n(p.sizes.get(z)));}
        action(filters,(format==null?"All formats":format.title)+"     ▾",false,()->picker("Message format",transports,i->format=ff.get(i)));
        action(filters,(size==null?"All chat sizes":size.title)+"     ▾",false,()->picker("Conversation size",groups,i->size=zz.get(i)));
        label(filters,"\nRCS and MMS labels can be estimates. Tap a message to check its format.",14,MUTED,false);
        LinearLayout list=card(WHITE);
        int pages=Math.max(1,(p.count+GapBook.PAGE-1)/GapBook.PAGE);
        label(list,n(p.count)+" messages   ·   "+n(offset+1)+" / "+n(pages),16,NAVY,true);
        if(pages>1)action(list,"Jump to page",false,()->jump(pages));
        if(offset>0)action(list,"Previous page",false,()->{offset--;load();});
        for(GapBook.Entry e:p.records){
            String date=WHEN.format(Instant.ofEpochMilli(e.ms).atZone(ZoneId.systemDefault()));
            if(e.meta==null){label(list,date+"\nRecord changed or unavailable",14,MUTED,false);continue;}
            String caption=e.meta.title+"\n"+e.meta.tag.format.title+"   ·   "+e.meta.chat.title+"\n"+(e.row.sent?"Sent":"Received")+"   ·   "+date;
            action(list,caption,false,()->details(e,date)).setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        }
        if(offset+1<pages)action(list,"Next page",true,()->{offset++;load();});
    }
    private void jump(int pages){
        EditText number=new EditText(this);number.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        number.setHint("1 to "+pages);
        new AlertDialog.Builder(this).setTitle("Jump to page").setView(number).setNegativeButton("Cancel",null)
            .setPositiveButton("Go",(d,i)->{
                int page=0;
                try{page=Integer.parseInt(number.getText().toString());}catch(NumberFormatException ignored){}
                if(page>=1&&page<=pages){offset=page-1;load();}else note("Enter a page between 1 and "+pages+".");
            }).show();
    }
    private void details(GapBook.Entry e,String date){
        ChatMeta m=e.meta;
        String info=date+"   ·   "+(e.row.sent?"Sent":"Received")+"\n\n"+m.chat.title+"   ·   "+m.tag.basis+
            "\nSource on phone   ·   "+e.src.name()+(e.row.media?"   ·   Includes media":"")+"\n\n"+m.detail+
            "\n\nCheck the original chat first. Only the backup label changes.";
        AlertDialog d=new AlertDialog.Builder(this).setTitle(m.subject()).setMessage(info)
            .setNegativeButton("Close",null).setPositiveButton("Set format",(dialog,i)->mark(e)).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }
    private void mark(GapBook.Entry e){
        new AlertDialog.Builder(this).setTitle("Format for this message").setItems(new String[]{"Use automatic detection","SMS","MMS","RCS"},(d,i)->{
            SharedPreferences.Editor changes=prefs.edit();String key="format."+e.digest;
            if(i==0)changes.remove(key);else changes.putString(key,new String[]{"","SMS","MMS","RCS"}[i]);
            if(MessageFilter.save(this,changes)){
                Vault.prefs(this).edit().putString("last","Label saved. Check for new items before backup.").apply();
                note("Saved. Check for new items to update counts.");load();
            }else note("Wait for the current job to finish.");
        }).setNegativeButton("Cancel",null).show();
    }
    @Override public void onDestroy(){generation++;super.onDestroy();}
}
