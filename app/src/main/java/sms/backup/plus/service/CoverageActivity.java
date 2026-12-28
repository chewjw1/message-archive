// SMS Backup+ Private 3.8, Apache-2.0.
package sms.backup.plus.service;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Targeted Gmail checks, no writes to Gmail or to the phone's messages. */
public final class CoverageActivity extends LocalScreen {
    private SharedPreferences prefs;
    private String account,login;
    private int mode,page;
    private volatile boolean stopped;
    private GmailCheck current;
    GmailCheck.Login connect=group->Mailbox.connect(account,Vault.open(this,account),group);
    private LocalDate date=LocalDate.now();
    private final ZoneId zone=ZoneId.systemDefault();
    private String status="";
    private boolean busy;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);root.setBackgroundColor(WHITE);
        prefs=Vault.prefs(this);account=prefs.getString("account","");login=Backfill.login(prefs);
        if(account.isEmpty()||!prefs.contains("sealed")){
            banner("Check backups","Connect Gmail in Settings first.");
            action(root,"Back to Details",true,this::finish);
        }else load();
    }
    private void guard()throws Match.Stop{
        if(stopped||Thread.currentThread().isInterrupted()||Backfill.exists(prefs)||
                !account.equals(prefs.getString("account",""))||!login.equals(Backfill.login(prefs)))
            throw new Match.Stop("Check stopped. Your results are saved.");
    }
    private void reset(){root.removeAllViews();scroll.scrollTo(0,0);}
    private void load(){
        if(busy||isDestroyed()||isFinishing())return;
        reset();ui.subhead(root,"Check backups",this::finish);
        if(Backfill.exists(prefs)){
            label(root,"Finish your backup before checking messages.",16,MUTED,false);
            action(root,"Back to Details",false,this::finish);return;
        }
        label(root,"Loading…",16,MUTED,false);
        long low=date.atStartOfDay(zone).toInstant().toEpochMilli();
        long high=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()-1;
        loader.submit(()->{
            try(Index idx=new Index(this,account)){
                guard();
                List<Coverage.Record> rows=Coverage.list(idx,mode,low,high,page);
                long held=android.database.DatabaseUtils.longForQuery(idx.db(),
                    "SELECT COUNT(*) FROM seen WHERE state IN ('pending','outside','conflict','missing')",null);
                runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())render(rows,held);});
            }catch(Exception e){runOnUiThread(()->{if(!isDestroyed())label(root,Transfer.reason(e),16,MUTED,false);});}
        });
    }
    private void show(int category,int num){mode=category;page=num;status="";load();}
    private void datePicker(){
        DatePickerDialog dialog=new DatePickerDialog(this,(v,y,m,d)->{date=LocalDate.of(y,m+1,d);show(2,0);},
            date.getYear(),date.getMonthValue()-1,date.getDayOfMonth());
        dialog.getDatePicker().setMaxDate(System.currentTimeMillis());dialog.show();
    }
    private void categories(){
        boolean inline=!ui.largeText();
        LinearLayout choices=ui.box(root,inline);choices.setBackground(bg(CANVAS,14));ui.pad(choices,3,3,3,3);
        String[] options={"To check","Recent","By date"};
        for(int i=0;i<options.length;i++){
            final int category=i;
            Button b=ui.button(choices,options[i],false,()->{
                if(category==2)datePicker();else if(mode!=category)show(category,0);
            });
            if(inline)ui.weight(b);
            else ((LinearLayout.LayoutParams)b.getLayoutParams()).topMargin=0;
            b.setSelected(i==mode);b.setTextColor(i==mode?TEAL:MUTED);
            b.setTextSize(15);ui.pad(b,4,7,4,7);b.setMinimumHeight(px(48));b.setMinHeight(px(48));
            b.setBackground(ui.touch(i==mode?WHITE:Color.TRANSPARENT,11));
        }
    }
    private static String friendly(String text){
        if(text==null)return "";
        return text.replace("No current Gmail receipt","Unconfirmed in Gmail")
            .replace("No receipt found • held","Not found in Gmail • skipped")
            .replace("Unconfirmed upload","Waiting for confirmation")
            .replace("Conflicting Gmail records","Possible duplicate");
    }
    private void render(List<Coverage.Record> rows,long held){
        reset();ui.subhead(root,"Check backups",this::finish);categories();
        ui.space(root,20);
        if(!status.isEmpty()){
            TextView result=label(root,status,16,NAVY,true);result.setBackground(bg(PALE,12));
            ui.pad(result,14,12,14,12);ui.space(root,14);
        }
        String title=mode==2?date.format(DateTimeFormatter.ofPattern("MMM d, yyyy",Locale.US)):
            mode==1?"Recent backups":held==0?"Nothing pending":ArchiveUi.num(held)+" to check";
        ui.text(root,title,23,NAVY,620).setAccessibilityHeading(true);
        ui.space(root,6);
        boolean more=rows.size()>Coverage.PAGE;
        if(more)rows.remove(rows.size()-1);
        if(rows.isEmpty()){
            label(root,mode==0&&held==0?"No pending checks for your saved backups.":"No saved messages here.",15,MUTED,false);
            if(mode==2)ui.row(root,"Change date","calendar",this::datePicker);
        }else{
            label(root,mode==0?"See if these messages reached Gmail.":"Check messages in Gmail or pick one to compare.",15,MUTED,false);
            action(root,rows.size()==1?"Check message":"Check "+rows.size()+" messages",true,()->confirm(rows,false));
            ui.space(root,12);
            ui.section(root,page==0?"Individual messages":"Page "+ArchiveUi.num(page+1));
        }
        for(Coverage.Record r:rows){
            String when=WHEN.format(Instant.ofEpochMilli(r.stamp.ms).atZone(zone));
            String name="CALLLOG".equals(r.stamp.kind)?"Call":"?".equals(r.stamp.kind)?"Message":r.stamp.kind;
            ui.line(root);
            LinearLayout row=ui.box(root,true);
            row.setFocusable(true);row.setScreenReaderFocusable(true);row.setBackground(ui.touch(Color.TRANSPARENT,10));
            row.setOnClickListener(v->confirm(Collections.singletonList(r),r.keyed()));
            ui.pad(row,0,17,0,17);
            LinearLayout words=ui.box(row,false);ui.weight(words);
            TextView kind=ui.text(words,name,17,NAVY,575);
            kind.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("message",TEAL,19),null,null,null);
            kind.setCompoundDrawablePadding(px(8));
            ui.space(words,5);
            ui.text(words,when,14,MUTED,415);ui.space(words,5);
            ui.text(words,friendly(r.label()),15,TEAL,530);
            if(r.when>0){
                ui.space(words,4);
                ui.text(words,friendly(r.last)+"  ·  "+WHEN.format(Instant.ofEpochMilli(r.when).atZone(zone)),14,MUTED,420);
            }
            ImageView next=new ImageView(this);next.setImageDrawable(ui.icon("next",MUTED,18));
            next.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(next,new LinearLayout.LayoutParams(px(22),px(22)));
            row.setContentDescription(name+", "+when+", "+friendly(r.label())+(r.when>0?", "+friendly(r.last):"")+". Check in Gmail");
        }
        if(more)action(root,"Next page",false,()->show(mode,page+1));
        if(page>0)action(root,"Previous page",false,()->show(mode,page-1));
        ui.line(root);
        ui.row(root,"How checks work","help",()->new AlertDialog.Builder(this).setTitle("How checks work")
            .setMessage("Checks look in All Mail, Spam and Trash and update results on this phone. Matching dates alone can’t confirm a message. Uncertain messages stay on hold to prevent duplicates.")
            .setPositiveButton("Done",null).show());
    }
    private void confirm(List<Coverage.Record> records,boolean body){
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Check in Gmail?")
            .setMessage("Check email headers and save the results on this phone. Gmail stays unchanged."+
                (body?"\n\nCompare also reads this phone’s copy and downloads up to 24 MB from Gmail, including media.":""))
            .setNegativeButton("Cancel",null).setPositiveButton("Check",(d,i)->run(records,false));
        if(body)b.setNeutralButton("Compare",(d,i)->run(records,true));
        b.show();
    }
    private void run(List<Coverage.Record> records,boolean body){
        if(busy||!Engine.running.compareAndSet(false,true)){note("Wait for the current task to finish.");return;}
        busy=true;stopped=false;
        GmailCheck check=new GmailCheck(this::guard);
        current=check;
        int count=records.size();
        reset();banner(count==1?"Checking one message":"Checking "+count+" messages","Keep this screen open. Gmail stays unchanged.");
        TextView progress=label(root,"Connecting to Gmail…",18,NAVY,true);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);root.addView(bar);ui.space(root,18);
        Button cancel=action(root,"Stop checking",false,this::stop);
        cancel.setOnClickListener(v->{cancel.setEnabled(false);stop();progress.setText(sms.backup.plus.R.string.ui_sync_button_label_canceling);});
        long start=android.os.SystemClock.elapsedRealtime();
        Runnable tick=new Runnable(){
            @Override public void run(){
                if(current!=check||stopped||isDestroyed()||isFinishing())return;
                progress.setText(check.display((android.os.SystemClock.elapsedRealtime()-start)/1000));
                progress.postDelayed(this,1000);
            }
        };
        progress.post(tick);
        new Thread(()->{
            try(Index idx=new Index(this,account)){
                guard();
                Device phone=body?new Device(this,account):null;
                if(phone!=null)phone.names.bind(idx);
                status=check.run(idx,records,phone,connect);
            }catch(Exception e){
                status=(stopped?"Check stopped.":Transfer.reason(e))+"\n"+check.checked+(check.checked==1?" result saved.":" results saved.");
            }finally{
                check.stop();Engine.running.set(false);
                runOnUiThread(()->{
                    progress.removeCallbacks(tick);current=null;busy=false;
                    if(isDestroyed()||isFinishing())return;
                    stopped=false;
                    if(mode==0)page=0;
                    load();
                });
            }
        },"receipt-check").start();
    }
    private void stop(){stopped=true;if(current!=null)current.stop();}
    @Override protected void onDestroy(){
        stop();
        super.onDestroy();
    }
}
