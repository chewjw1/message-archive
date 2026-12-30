// SMS Archive. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executor;

/** One tap from a result. The saved preview contains skips, but it cannot tell
 * which approved uploads are still missing. Compare the plan with the same
 * receipt criteria as PlanPage.Totals. Never restore, release or retry a write. */
final class StatusDetails {
    static final int SIZE=8;
    private static final DateTimeFormatter WHEN=DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm:ss a",Locale.US);
    private static final String SLOT="(r.ms/1000)*2+CASE WHEN r.kind='CALLLOG' THEN 1 ELSE 0 END";
    static final class Item {
        final String title,reason,action;
        final boolean checkable;
        Item(String kind,long ms,String why){
            String label="CALLLOG".equals(kind)?"Call":"MMS".equals(kind)?"MMS / RCS":
                    "SMS".equals(kind)||"RCS".equals(kind)?kind:"Message";
            title=label+"  ·  "+(Match.millis(ms)<0?"Unknown date":WHEN.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())));
            checkable="pending".equals(why)||"Unconfirmed upload".equals(why)||"outside".equals(why)||
                "In Spam or Trash".equals(why)||"missing".equals(why)||"No current Gmail receipt".equals(why)||
                "conflict".equals(why)||"Conflicting Gmail records".equals(why);
            switch(why==null?"":why){
                case "updated":
                    reason="Gmail status changed";
                    action="Check for new items again to refresh this result.";break;
                case "pending":case "Unconfirmed upload":
                    reason="Waiting for Gmail";
                    action="Check Gmail to see if this arrived. The app won’t resend it while it’s unconfirmed.";break;
                case "outside":case "In Spam or Trash":
                    reason="In Spam or Trash";
                    action="Move the copy back to All Mail in Gmail, then check it again.";break;
                case "missing":case "No current Gmail receipt":
                    reason="Gmail copy missing";
                    action="Check Gmail, including Spam and Trash. Keep the original on your phone.";break;
                case "conflict":case "Conflicting Gmail records":case "Different content at this timestamp":
                    reason="Different copies found";
                    action="Compare this time in Gmail and on your phone. Keep both copies until you’re sure.";break;
                case "Larger than 24 MiB encoded":
                    reason="Attachment too large";
                    action="Save the original separately. The encoded message exceeds the 24 MiB limit.";break;
                case "Unsupported date":
                    reason="Date unavailable";action="Keep a separate copy. The app needs a valid message date.";break;
                case "Missing content or address":case "not sent":case "":
                    reason="Couldn’t confirm this item";
                    action="Make sure the original is still on your phone, then check for new items again.";break;
                case "Overlapping timestamp":case "Several phone items share a timestamp":
                case "Several items match one Gmail backup":case "Another candidate at this time":
                case "Sent time overlaps a backup":
                    reason="Messages share a time";
                    action="Compare the originals with Gmail by date. A second copy could be a duplicate.";break;
                case "remote":case "verified":case "Same record ID and address":
                case "Already indexed under another time":case "Previous private test • review before resending":
                    reason="Possible duplicate";action="Compare this item with Gmail by date before making another copy.";break;
                default:
                    reason="Couldn’t read or match this item";
                    action="Check phone access and the original, then check for new items again.";
            }
        }
    }

    static List<Item> read(Context app,String account,boolean finished,int page){
        List<Item> items=new ArrayList<>();
        File file=app.getDatabasePath("archive-"+Match.sha(account)+".db");
        if(!file.isFile())return items;
        // Review rows include uncertain phone items. The last branch includes
        // pending uploads outside this selection, counted by Engine separately.
        // Do not include an approved plan before it has run.
        String sql=(finished?
            "SELECT p.kind,p.ms,COALESCE(s.state,'not sent') FROM plan p LEFT JOIN seen s ON p.slot=s.slot "+
            "WHERE s.slot IS NULL OR NOT COALESCE((s.state='verified' OR (s.state='remote' AND s.token<>'')) "+
            "AND s.kind=p.kind AND s.ms=p.ms AND s.token=p.token,0) UNION ALL ":"")+
            "SELECT r.kind,r.ms,CASE WHEN r.reason IN ('Unconfirmed upload','In Spam or Trash',"+
            "'No current Gmail receipt','Conflicting Gmail records') AND s.state IN ('verified','remote') "+
            "THEN 'updated' ELSE r.reason END FROM review r LEFT JOIN seen s ON s.slot="+SLOT+" UNION ALL "+
            "SELECT s.kind,s.ms,s.state FROM seen s WHERE s.state='pending' "+
            "AND s.slot NOT IN (SELECT slot FROM plan) AND s.slot NOT IN "+
            "(SELECT "+SLOT+" FROM review r WHERE r.reason='Unconfirmed upload' AND r.ms IS NOT NULL) "+
            "LIMIT ? OFFSET ?";
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,
                SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS,ignored->{});
            Cursor rows=db.rawQuery(sql,new String[]{""+(SIZE+1),""+((long)page*SIZE)})){
            while(rows.moveToNext())items.add(new Item(rows.getString(0),rows.getLong(1),rows.getString(2)));
        }
        return items;
    }

    private final ArchiveUi u;
    private final Executor reader;
    private final StatusResult result;
    private final SharedPreferences prefs;
    private final String account,scope,login;
    private final AlertDialog dialog;
    private final TextView pageLabel;
    private final ScrollView scroll;
    private final LinearLayout list;
    private final Button next,prev,action;
    private boolean compare;
    private int page;

    static void show(ArchiveUi u,Executor reader,StatusResult result,Runnable verify,Runnable scan){
        new StatusDetails(u,reader,result,verify,scan).load(0);
    }
    private StatusDetails(ArchiveUi ui,Executor executor,StatusResult saved,Runnable verify,Runnable scan){
        u=ui;reader=executor;result=saved;prefs=Vault.prefs(u.a);
        account=prefs.getString("account","");scope=prefs.getString("ready","");login=Backfill.login(prefs);
        LinearLayout body=u.box(null,false);u.pad(body,21,7,21,0);
        scroll=new ScrollView(u.a);list=u.box(null,false);scroll.addView(list);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        LinearLayout nav=u.box(body,true);
        prev=u.iconButton(nav,"Previous","back",()->load(page-1));
        pageLabel=u.center(nav,"",14,u.soft,510);u.weight(pageLabel);
        pageLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        next=u.iconButton(nav,"Next","next",()->load(page+1));
        nav.setVisibility(View.GONE);
        dialog=new AlertDialog.Builder(u.a).setTitle("Unconfirmed items").setView(body)
            .setNegativeButton("Close",null).setPositiveButton("Check Gmail",(d,i)->{
                if(valid()){if(compare)verify.run();else scan.run();}
            }).create();
        Privacy315.safe(dialog);
        action=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
    }
    private boolean valid(){
        return !u.a.isDestroyed()&&!u.a.isFinishing()&&!Backfill.exists(prefs)&&!Engine.running.get()
            &&prefs.contains("sealed")&&login.equals(Backfill.login(prefs))&&!account.isEmpty()
            &&account.equals(prefs.getString("account",""))&&!scope.isEmpty()&&scope.equals(prefs.getString("ready",""))
            &&result.last.equals(prefs.getString("last",""));
    }
    private void load(int n){
        if(!valid()){dialog.dismiss();return;}
        page=n;prev.setEnabled(false);next.setEnabled(false);action.setEnabled(false);
        list.removeAllViews();
        u.text(list,"Finding items…",15,u.soft,450);
        reader.execute(()->{
            List<Item> items;
            try{items=read(u.a.getApplicationContext(),account,result.finished,n);}
            catch(RuntimeException e){items=null;}
            List<Item> answer=items;
            u.a.runOnUiThread(()->{
                if(!dialog.isShowing()||page!=n)return;
                if(!valid()){dialog.dismiss();return;}
                render(answer);
            });
        });
    }
    private void render(List<Item> rows){
        list.removeAllViews();
        compare=rows==null&&result.pending>0;
        if(rows!=null)for(int i=0;i<Math.min(SIZE,rows.size());i++)compare|=rows.get(i).checkable;
        action.setText(compare?"Check Gmail":"Check again");
        action.setEnabled(true);
        if(page==0){
            if(result.left()>0)u.text(list,ArchiveUi.num(result.held)+" skipped  ·  "+ArchiveUi.num(result.pending)+" awaiting Gmail",15,u.ink,570);
            if(result.skipped>0)u.text(list,ArchiveUi.num(result.skipped)+" skipped during the check",15,u.ink,570);
            u.pad(u.text(list,compare?"Check Gmail opens a list of copies you can verify. Nothing uploads.":
                "Check again refreshes the list without uploading. You’ll approve any new backup.",14,u.soft,430),0,6,0,12);
        }
        if(rows==null)u.text(list,"Couldn’t read the saved list. Close and try again.",15,u.soft,440);
        else if(rows.isEmpty())u.text(list,"The saved list has changed. Check for new items to refresh the totals.",15,u.soft,440);
        else for(int i=0;i<Math.min(SIZE,rows.size());i++){
            Item row=rows.get(i);
            u.line(list);
            TextView title=u.text(list,row.title,15,u.ink,600);title.setAccessibilityHeading(true);u.pad(title,0,12,0,3);
            u.text(list,row.reason,15,u.day(0xff8c4b08,u.amber),530);
            u.pad(u.text(list,row.action,14,u.soft,430),0,3,0,12);
        }
        boolean more=rows!=null&&rows.size()>SIZE;
        ((View)prev.getParent()).setVisibility(page==0&&!more?View.GONE:View.VISIBLE);
        prev.setEnabled(page>0);prev.setVisibility(page>0?View.VISIBLE:View.INVISIBLE);
        next.setEnabled(more);next.setVisibility(more?View.VISIBLE:View.INVISIBLE);
        pageLabel.setText(u.a.getString(sms.backup.plus.R.string.result_page,ArchiveUi.num(page+1L)));
        scroll.scrollTo(0,0);
    }
}
