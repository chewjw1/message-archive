// SMS Backup+ Private 3, Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import static sms.backup.plus.service.FilterRules.Reason;

public final class FilterActivity extends LocalScreen {
    private final EnumMap<Reason,Switch> toggles=new EnumMap<>(Reason.class);
    private EditText trusted,blocked,words;
    private int page,generation;
    private Reason category;
    private String lane=MessageFilter.MANUAL;
    private boolean review;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        review=getIntent().getBooleanExtra("review",false);
        if(review)renderReview();
        else{
            try{renderSettings();}
            catch(IllegalStateException unavailable){note("Couldn’t unlock your filters. Your saved rules are unchanged.");finish();return;}
            int expanded=state==null?-1:state.getInt("filterGroup",-1);
            if(expanded>=0&&expanded<groups.size())showGroup(groups.get(expanded));
        }
    }
    private final ArrayList<Group> groups=new ArrayList<>();
    private Group custom,open;
    private final class Group {
        final LinearLayout body;
        final Button heading;
        final String title;
        final ArrayList<Switch> switches=new ArrayList<>();
        Group(String name){
            title=name;
            groups.add(this);
            ui.line(root);
            heading=ui.row(root,title,"filter",()->showGroup(open==this?null:this));
            body=ui.box(root,false);
            ui.pad(body,2,0,0,12);
            refresh();
        }
        void refresh(){
            boolean expanded=open==this;
            int enabled=0;
            for(Switch s:switches)if(s.isChecked())enabled++;
            String text=title+(switches.isEmpty()?"":"   ·   "+enabled+" of "+switches.size());
            heading.setText(text);
            heading.setContentDescription(text+(expanded?", expanded":", collapsed"));
            heading.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,ui.icon(expanded?"up":"down",MUTED,18),null);
            body.setVisibility(expanded?View.VISIBLE:View.GONE);
        }
        void add(Reason r,int mask,ColorStateList active){
            LinearLayout line=ui.box(body,true);
            Switch toggle=new Switch(FilterActivity.this);
            toggle.setText(r.label);toggle.setTextColor(NAVY);toggle.setTextSize(16);
            toggle.setMinHeight(px(52));toggle.setSwitchPadding(px(8));toggle.setThumbTintList(active);toggle.setChecked((mask&r.bit())!=0);
            toggle.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{ui.day(0xffb4c8ff,0xff425684),ui.track}));
            toggle.setId(0x423001+r.ordinal());line.addView(toggle,new LinearLayout.LayoutParams(0,-2,1));toggles.put(r,toggle);
            switches.add(toggle);toggle.setOnCheckedChangeListener((v,on)->{refresh();showPreset();});
            ui.iconButton(line,"About "+r.label,"help",()->new AlertDialog.Builder(FilterActivity.this)
                .setTitle(r.label).setMessage(r.detail).setPositiveButton("Done",null).show());
            if(r==Reason.STRICT)label(body,"This can also skip useful alerts.",14,MUTED,false);
            refresh();
        }
    }
    private void showGroup(Group target){
        open=target;
        for(Group g:groups)g.refresh();
        if(target!=custom){
            root.requestFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(),0);
        }
    }
    private Button preset;
    private int draftMask(){
        int mask=0;
        for(Map.Entry<Reason,Switch> e:toggles.entrySet())if(e.getValue().isChecked())mask|=e.getKey().bit();
        return mask;
    }
    private void showPreset(){
        if(preset!=null)preset.setText(getString(sms.backup.plus.R.string.private_filter_profile,Profiles316.label(draftMask())));
    }
    void selectPreset(int mask){
        for(Map.Entry<Reason,Switch> e:toggles.entrySet())e.getValue().setChecked((mask&e.getKey().bit())!=0);
        showPreset();
    }
    private void choosePreset(){
        Privacy315.safe(new AlertDialog.Builder(this).setTitle("Automatic filters")
            .setItems(new String[]{"Complete — skip nothing automatically","Balanced — skip common spam and codes","Custom — choose individual filters"},
                (dialog,which)->{
                    if(which==2){showGroup(groups.get(0));return;}
                    selectPreset(which==0?0:FilterRules.DEFAULT);
                }).setNegativeButton("Cancel",null).create());
    }
    private void renderSettings(){
        SharedPreferences prefs=MessageFilter.settings(this);
        banner("Message filters","Choose what to skip in future backups. Your messages stay on the phone.");
        int mask=MessageFilter.mask(prefs);
        ColorStateList active=new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{TEAL,0xff758792});
        preset=ui.row(root,"Automatic filters","filter",this::choosePreset);
        label(root,"Changing a preset keeps your number and phrase rules. Tap Save filters to apply.",14,MUTED,false);
        ui.section(root,"Skip these messages");
        Group group=new Group("Codes & bulk texts");
        for(Reason r:new Reason[]{Reason.LOGIN,Reason.CAMPAIGN,Reason.REPLY,Reason.BLANK,Reason.BULLETIN,Reason.REPEAT})
            group.add(r,mask,active);
        group=new Group("Ads & offers");
        for(Reason r:new Reason[]{Reason.PROMO,Reason.DISCOUNT,Reason.SAVE_REPLY,Reason.ACTIVITY,Reason.RETURN_OFFER,Reason.REAL_ESTATE})
            group.add(r,mask,active);
        group=new Group("Orders & travel");
        for(Reason r:new Reason[]{Reason.DELIVERY,Reason.PICKUP,Reason.TRAVEL})group.add(r,mask,active);
        group=new Group("Other alerts");
        for(Reason r:new Reason[]{Reason.FINANCE,Reason.STRICT})group.add(r,mask,active);
        showPreset();
        ui.section(root,"Your rules");
        custom=new Group("Numbers & phrases");
        LinearLayout allow=custom.body;
        ui.space(allow,8);
        trusted=field(allow,"Always keep","These numbers override every filter.",Privacy315.option(this,prefs,"trusted"),0x423040);
        ui.row(allow,"Choose a contact","contact",this::pick);
        blocked=field(allow,"Skip these senders","Matches both directions. Outgoing groups are skipped only if every recipient is listed.",Privacy315.option(this,prefs,"blocked"),0x423041);
        ui.space(allow,16);
        words=field(allow,"Skip words or phrases","Matches whole words in messages, replies and captions, regardless of case.",Privacy315.option(this,prefs,"phrases"),0x423042);
        LinearLayout saveBox=card(WHITE);
        int exceptions=MessageFilter.exceptions(this).size();
        if(exceptions>0)ui.row(saveBox,"Reset exceptions ("+exceptions+")","history",this::resetExceptions);
        label(saveBox,"Saved filters apply to automatic backups.",14,MUTED,false);
        action(saveBox,"Save filters",true,this::save);
        action(saveBox,"Cancel",false,this::finish);
        root.requestFocus();
    }
    @Override public void onSaveInstanceState(Bundle out){
        out.putInt("filterGroup",groups.indexOf(open));
        super.onSaveInstanceState(out);
    }
    private void wordError(String reason){
        showGroup(custom);words.setError(reason);words.requestFocus();
    }
    private void pick(){
        try{startActivityForResult(new Intent(Intent.ACTION_PICK,Phone.CONTENT_URI),48);}
        catch(ActivityNotFoundException ex){note("Paste a number into Always keep instead.");}
    }
    @Override public void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        if(code!=48||result!=RESULT_OK||intent==null||intent.getData()==null)return;
        try(Cursor c=getContentResolver().query(intent.getData(),new String[]{Phone.NUMBER},null,null,null)){
            if(c!=null&&c.moveToFirst()&&c.getString(0)!=null){
                String number=c.getString(0).replace('\n',' ').trim();
                if(!FilterRules.inputs(trusted.getText().toString(),true).contains(FilterRules.who(number))){
                    if(trusted.length()>0)trusted.append("\n");trusted.append(number);
                }
                return;
            }
        }catch(RuntimeException denied){/* A permission grant may apply only to the Contacts app. */}
        note("Could not read the selection. Paste the number instead.");
    }
    private void save(){
        int mask=draftMask();
        String trust=trusted.getText().toString().trim(), deny=blocked.getText().toString().trim(), keywords=words.getText().toString().trim();
        if(FilterRules.inputs(keywords,false).size()>200){wordError("Use up to 200 phrases.");return;}
        for(String term:FilterRules.inputs(keywords,false))if(term.length()<2||term.length()>100){
            wordError("Use 2 to 100 characters per phrase.");return;
        }
        SharedPreferences.Editor edit=MessageFilter.settings(this).edit().putInt("mask",mask).putInt("maskVersion",MessageFilter.VERSION);
        try{
            Privacy315.protect(this,edit,"trusted",trust);
            Privacy315.protect(this,edit,"blocked",deny);
            Privacy315.protect(this,edit,"phrases",keywords);
        }catch(IllegalStateException unavailable){note("Couldn’t protect these settings. No changes saved.");return;}
        if(!MessageFilter.save(this,edit)){
            note("Finish the backup or scan before changing filters.");return;
        }
        note("Filters saved to this phone.");finish();
    }
    private void resetExceptions(){
        new AlertDialog.Builder(this).setTitle("Reset exceptions?")
            .setMessage("Messages you kept will follow the filters again. Nothing will be deleted.")
            .setNegativeButton("Cancel",null).setPositiveButton("Reset now",(d,i)->{
                if(MessageFilter.save(this,MessageFilter.settings(this).edit().remove("exceptions")))note("Individual exceptions cleared.");
                else note("Wait for the current scan to finish.");
            }).show();
    }
    private void renderReview(){
        generation++;root.removeAllViews();scroll.scrollTo(0,0);
        boolean manual=lane.equals(MessageFilter.MANUAL);
        banner("Skipped messages","Tap a message to keep it in the next check.");
        LinearLayout select=card(WHITE);
        action(select,manual?"Show automatic backups":"Show last check",false,()->{
            lane=manual?MessageFilter.BACKGROUND:MessageFilter.MANUAL;category=null;page=0;renderReview();
        });
        try(FilterLog log=new FilterLog(this,lane)){
            String state=log.state(MessageFilter.revision(this));
            label(select,"\n"+state,16,NAVY,true);
            if(!manual)label(select,"To include a skipped message, choose its date in the next check.",14,MUTED,false);
            EnumMap<Reason,Integer> totals=log.totals();
            if(totals.isEmpty()){label(select,"No skipped messages.",15,MUTED,false);return;}
            int all=0;for(int n:totals.values())all+=n;
            ArrayList<Reason> options=new ArrayList<>(totals.keySet());options.add(0,null);
            if(!options.contains(category))category=null;
            String[] choices=new String[options.size()];
            choices[0]="All reasons  ·  "+all;
            for(int i=1;i<choices.length;i++)choices[i]=options.get(i).label+"  ·  "+totals.get(options.get(i));
            action(select,choices[options.indexOf(category)]+"    ▾",false,()->new AlertDialog.Builder(this).setTitle("Filter by reason")
                .setItems(choices,(d,i)->{category=options.get(i);page=0;renderReview();}).show());
            int count=category==null?all:totals.get(category);
            int pages=(count+FilterLog.PAGE-1)/FilterLog.PAGE;
            page=Math.min(page,pages-1);
            LinearLayout list=card(WHITE);
            label(list,"Page "+(page+1)+" of "+pages,16,NAVY,true);
            if(page>0)action(list,"Previous",false,()->{page--;renderReview();});
            Set<String> keep=MessageFilter.exceptions(this);
            for(FilterLog.Entry e:log.list(page,category)){
                String mark=keep.contains(e.fingerprint)?"Keep on next check":e.reason.label;
                String time=Instant.ofEpochMilli(e.ms).atZone(ZoneId.systemDefault()).format(WHEN);
                Button entry=action(list,mark+"\n"+e.type+"  ·  "+time,false,()->detail(e));
                entry.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            }
            if(page+1<pages)action(list,"Next page",true,()->{page++;renderReview();});
        }catch(RuntimeException ex){note("Review unavailable. Check again.");}
    }
    private void detail(FilterLog.Entry e){
        final int current=++generation;
        loader.execute(()->{
            MessageFilter.Row row=MessageFilter.reopen(this,e);
            runOnUiThread(()->{
                if(current!=generation||isFinishing()||isDestroyed())return;
                if(row==null){note("The message changed or is unavailable. Check again.");return;}
                boolean saved=MessageFilter.exceptions(this).contains(e.fingerprint);
                String body=row.body.length()>1600?row.body.substring(0,1600)+"…":row.body;
                if(e.reason==Reason.REPEAT)body="An identical notice from this sender appeared within five minutes.\n\n"+body;
                if(e.reason==Reason.BLANK)body="This text contains only spaces or invisible characters.";
                if(e.reason==Reason.LOGIN||e.reason==Reason.PICKUP||FilterRules.sensitive(row.body))body="Sensitive code hidden. Check the original in Messages.";
                String summary=(row.sent?"To  ":"From  ")+String.join(", ",row.peers)+"\n"+
                    Instant.ofEpochMilli(row.ms).atZone(ZoneId.systemDefault()).format(WHEN)+"\n\n"+body+
                    (row.media?"\n\nIncludes media":"")+"\n\n"+(saved?"You chose to keep this message.":"We still check for duplicates.");
                AlertDialog dialog=new AlertDialog.Builder(this).setTitle(e.reason.label).setMessage(summary)
                    .setNegativeButton("Close",null).setPositiveButton(saved?"Remove exception":"Keep this message",(d,i)->{
                        Set<String> ex=MessageFilter.exceptions(this);
                        if(saved)ex.remove(e.fingerprint);else ex.add(e.fingerprint);
                        if(!MessageFilter.save(this,MessageFilter.settings(this).edit().putStringSet("exceptions",ex))){
                            note("Wait for the current backup to finish.");return;
                        }
                        note("Saved. Run a new check.");renderReview();
                    }).create();
                dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                dialog.show();
            });
        });
    }
    @Override public void onDestroy(){generation++;super.onDestroy();}
}
