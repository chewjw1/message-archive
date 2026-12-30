// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static sms.backup.plus.service.ArchiveUi.num;

/** An offline browser over the coverage catalog. A network check requires an explicit action. */
public class InventoryActivity extends LocalScreen {
    private static final String[] TYPES={"All","SMS","MMS","Other"};
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("MMM d, yyyy",Locale.US);
    private final Button[] formats=new Button[TYPES.length];
    private final Handler main=new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private String account,login,query="",kind="All";
    private int year,month,page;
    private volatile int revision;
    static final String BROWSE_SCAN="browseScan";
    static String binding(SharedPreferences p){return Match.sha(p.getString("account","")+"/"+Backfill.login(p));}
    private boolean fromBrowse,estimateOnce,returnWhenDone;
    private boolean resumed,working,expanded,seenBusy,seenBlocked,connected;
    private LinearLayout tools,commands,content;
    private TextView progress,heading;
    private EditText input;
    private Catalog.Model snapshot;
    private ZoneId zone=ZoneId.systemDefault();
    private final Runnable debounce=()->load(true);
    private final Runnable watch=new Runnable(){
        @Override public void run(){
            if(!resumed||!valid())return;
            boolean busy=InventoryRun.busy(),blocked=InventoryRun.blocked(InventoryActivity.this);
            if(!working&&(seenBusy!=busy||seenBlocked!=blocked)){
                boolean reload=seenBusy&&!busy;
                seenBusy=busy;seenBlocked=blocked;
                controls();
                if(reload)load(false);
            }
            if(busy&&progress!=null)progress.setText(InventoryRun.status(InventoryActivity.this));
            main.postDelayed(this,busy?900:1800);
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        root.setBackgroundColor(WHITE);
        prefs=Vault.prefs(this);account=prefs.getString("account","");login=Backfill.login(prefs);
        fromBrowse=getIntent().hasExtra(BROWSE_SCAN);
        if(fromBrowse&&!binding(prefs).equals(getIntent().getStringExtra(BROWSE_SCAN))){finish();return;}
        estimateOnce=fromBrowse&&state==null&&!InventoryRun.busy();
        returnWhenDone=fromBrowse&&(InventoryRun.busy()||state!=null&&state.getBoolean("returnAfterScan"));
        connected=!account.isEmpty()&&prefs.contains("sealed");
        LinearLayout bar=ui.box(root,true);ui.pad(bar,0,3,0,8);
        Button up=ui.iconButton(bar,"Back","back",this::up);
        ((LinearLayout.LayoutParams)up.getLayoutParams()).setMarginStart(-px(10));
        heading=ui.text(bar,"By year",23,NAVY,600);
        heading.setAccessibilityHeading(true);ui.weight(heading);ui.pad(heading,3,9,0,9);
        if(!connected){
            label(root,"Connect Gmail in Settings to see your backups.",16,MUTED,false);
            action(root,"Back to Details",true,this::finish);
            return;
        }
        if(state!=null){
            year=state.getInt("y");month=state.getInt("m");page=state.getInt("p");
            kind=state.getString("k","All");
        }
        commands=ui.box(root,false);
        tools=ui.box(root,false);tools.setVisibility(View.GONE);
        filters();
        content=ui.box(root,false);
        label(content,"Opening history…",15,MUTED,false);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        // The search field may contain a private phone number. Keep it out of saved state.
        if(query.isEmpty()){out.putInt("y",year);out.putInt("m",month);out.putInt("p",page);}
        out.putBoolean("returnAfterScan",returnWhenDone);out.putString("k",kind);super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){
        super.onResume();
        if(!connected||!valid())return;
        resumed=true;
        seenBusy=InventoryRun.busy();seenBlocked=InventoryRun.blocked(this);
        controls();load(false);main.removeCallbacks(watch);main.post(watch);
    }
    @Override protected void onPause(){
        resumed=false;main.removeCallbacks(watch);main.removeCallbacks(debounce);super.onPause();
    }
    @Override protected void onDestroy(){
        revision++;main.removeCallbacksAndMessages(null);super.onDestroy();
    }
    @Override public void onBackPressed(){up();}
    private void up(){
        if(month!=0)go(year,0,0);
        else if(year!=0)go(0,0,0);
        else finish();
    }
    private boolean same(){
        return account.equals(prefs.getString("account",""))&&login.equals(Backfill.login(prefs))&&prefs.contains("sealed");
    }
    private boolean valid(){
        if(isDestroyed()||isFinishing())return false;
        if(same())return true;
        root.removeAllViews();finish();return false;
    }
    private boolean hasSms(){
        return checkSelfPermission(Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED;
    }
    private void filters(){
        boolean stacked=ui.largeText();
        LinearLayout selector=ui.box(tools,false);selector.setBackground(bg(CANVAS,14));ui.pad(selector,3,3,3,3);
        LinearLayout pair=null;
        for(int i=0;i<TYPES.length;i++){
            if(i==0||stacked&&i==2)pair=ui.box(selector,true);
            String choice=TYPES[i];
            Button b=ui.button(pair,choice,false,()->{
                if(choice.equals(kind))return;
                kind=choice;styleTypes();go(0,0,0);
            });
            formats[i]=b;ui.weight(b);ui.pad(b,2,6,2,6);b.setTextSize(14);
            b.setMinHeight(px(48));b.setMinimumHeight(px(48));b.setContentDescription(choice+" messages");
        }
        styleTypes();
        ui.space(tools,9);
        LinearLayout field=ui.box(tools,true);field.setBackground(bg(CANVAS,12));
        input=new EditText(this);field.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        input.setTextColor(NAVY);input.setHintTextColor(MUTED);input.setTextSize(16);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setSaveEnabled(false);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(96)});
        input.setHint("Name or number");input.setContentDescription("Search by name or number");
        input.setBackground(null);input.setSingleLine(true);input.setMinHeight(px(50));
        input.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("search",MUTED,19),null,null,null);
        input.setCompoundDrawablePadding(px(9));ui.pad(input,12,9,6,9);
        Button clear=ui.iconButton(field,"Clear search","x",()->input.setText(""));
        clear.setVisibility(View.GONE);
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int i,int n,int a){}
            @Override public void onTextChanged(CharSequence s,int i,int n,int a){}
            @Override public void afterTextChanged(Editable s){
                clear.setVisibility(s.length()>0?View.VISIBLE:View.GONE);
                String next=s.toString().trim();if(next.equals(query))return;
                query=next;year=month=page=0;revision++;expanded=false;
                main.removeCallbacks(debounce);main.postDelayed(debounce,320);
            }
        });
        input.setOnEditorActionListener((v,a,e)->{if(a==EditorInfo.IME_ACTION_SEARCH)load(true);return false;});
        ui.space(tools,13);
    }
    private void styleTypes(){
        for(Button b:formats){
            boolean selected=b.getText().toString().equals(kind);
            b.setSelected(selected);b.setTextColor(selected?TEAL:MUTED);
            b.setBackground(ui.touch(selected?WHITE:Color.TRANSPARENT,11));
        }
    }
    private void go(int y,int m,int p){
        year=y;month=m;page=p;expanded=false;load(true);
    }
    Catalog.Model read(String type,String text,int y,int m,int p)throws Exception{
        try(Catalog c=new Catalog(this,account)){
            Catalog.Model result=c.read(type,text,y,m,p);
            if(result.completed==0&&!fromBrowse)result.history=SavedYears.read(this,account);
            return result;
        }
    }
    private void load(boolean scrollTop){
        main.removeCallbacks(debounce);if(!valid())return;
        final int token=++revision,y=year,m=month,p=page;
        String type=kind,text=query;
        if(scrollTop){scroll.scrollTo(0,0);content.removeAllViews();label(content,"Loading…",14,MUTED,false);}
        loader.submit(()->{
            if(token!=revision||!same())return;
            try{
                Catalog.Model result=read(type,text,y,m,p);
                runOnUiThread(()->{
                    if(token!=revision||!valid()||!resumed)return;
                    snapshot=result;
                    try{zone=ZoneId.of(result.zone);}catch(RuntimeException ignored){zone=ZoneId.systemDefault();}
                    if(returnWhenDone&&!InventoryRun.busy()){
                        returnWhenDone=false;
                        String status=InventoryRun.status(this);
                        if(result.completed>0&&!result.partial&&(status.startsWith("Coverage updated.")||status.startsWith("Gmail inventory ready."))){
                            finish();return;
                        }
                    }
                    controls();render();
                    if(estimateOnce){estimateOnce=false;if(available())estimate();}
                });
            }catch(Exception error){runOnUiThread(()->{
                if(token!=revision||!valid())return;
                snapshot=null;controls();tools.setVisibility(View.GONE);content.removeAllViews();
                label(content,"Can’t open history. Check free space on this phone.",16,MUTED,false);
                action(content,"Try again",false,()->load(false));
            });}
        });
    }
    private boolean available(){
        return !working&&valid()&&resumed&&!InventoryRun.busy()&&!InventoryRun.blocked(this);
    }
    private void controls(){
        commands.removeAllViews();progress=null;
        heading.setText(year==0?(fromBrowse?"Scan Gmail":"By year"):period(year,month));
        boolean current=snapshot!=null&&snapshot.completed>0;
        boolean draft=snapshot!=null&&snapshot.partial;
        String status=InventoryRun.status(this);
        if(working){
            label(commands,"Checking Gmail…",15,TEAL,true);
        }else if(InventoryRun.busy()){
            progress=label(commands,status,15,TEAL,true);
            action(commands,"Pause scan",false,InventoryRun::stop);
        }else if(InventoryRun.blocked(this)){
            label(commands,Backfill.exists(prefs)?"Finish your backup to refresh these counts.":"Showing saved counts while the app is busy.",14,MUTED,false);
        }else if(snapshot!=null){
            if(!current&&!draft){
                label(commands,"See which messages are in Gmail.",17,NAVY,true);
                label(commands,"Check how much mail there is before you start.",15,MUTED,false);
            }
            if(current&&year==0&&!draft){
                String stamp=WHEN.format(Instant.ofEpochMilli(snapshot.completed).atZone(zone));
                label(commands,(snapshot.stale?"Update needed":"Checked")+"  ·  "+stamp,14,MUTED,false);
            }
            if(draft)label(commands,"Paused  ·  "+num(snapshot.scanned)+" of "+num(snapshot.expected)+" checked",15,warning(),true);
            if(!status.isEmpty()&&!status.startsWith("Coverage updated.")&&!status.startsWith("Gmail inventory ready.")&&
                    !(draft&&status.startsWith("Paused.")))label(commands,status,14,MUTED,false);
            if(!current||draft)action(commands,draft?"Resume scan":"Check scan size",true,this::estimate);
        }
        if(current&&year==0){
            boolean jump=snapshot.years.size()>1;
            boolean refresh=!draft&&available();
            if(jump||refresh){
                boolean inline=jump&&refresh&&!ui.largeText();
                LinearLayout actions=ui.box(commands,inline);
                if(jump){
                    Button b=quick(actions,"Jump to year","calendar",this::chooseYear);
                    if(inline){ui.weight(b);actions.addView(new Space(this),new LinearLayout.LayoutParams(px(8),1));}
                }
                if(refresh){
                    Button b=quick(actions,"Refresh","history",this::estimate);
                    if(inline)ui.weight(b);
                }
            }
        }
        if(!fromBrowse&&year==0&&!hasSms()&&available()){
            ui.space(commands,8);
            label(commands,"Allow SMS to compare Gmail with this phone.",14,MUTED,false);
            ui.row(commands,"Allow SMS in Settings","gear",()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:"+getPackageName()))));
        }
        if(commands.getChildCount()>0)ui.space(commands,10);
    }
    private Button quick(LinearLayout row,String title,String shape,Runnable task){
        Button b=ui.button(row,title,false,task);
        b.setMinHeight(px(48));b.setMinimumHeight(px(48));b.setTextSize(15);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon(shape,TEAL,19),null,null,null);
        b.setCompoundDrawablePadding(px(6));ui.pad(b,6,8,6,8);
        ((LinearLayout.LayoutParams)b.getLayoutParams()).topMargin=px(3);
        return b;
    }
    private void chooseYear(){
        if(snapshot==null||snapshot.years.isEmpty())return;
        List<Integer> dates=new ArrayList<>(snapshot.years.descendingKeySet());
        String[] titles=new String[dates.size()];
        for(int i=0;i<dates.size();i++)titles[i]=period(dates.get(i),0);
        new AlertDialog.Builder(this).setTitle("Choose year").setItems(titles,(d,i)->go(dates.get(i),0,0)).show();
    }
    private int warning(){return ui.day(0xff96520a,ui.amber);}
    private void estimate(){
        if(!available())return;
        working=true;controls();
        loader.submit(()->{
            String description=null;
            try{
                if(same()&&!Backfill.exists(prefs))description=InventoryRun.estimate(this);
            }catch(Match.Stop stop){
                String detail=stop.getMessage();
                runOnUiThread(()->feedback(detail));return;
            }catch(Exception ignored){}
            String size=description;
            runOnUiThread(()->{
                working=false;
                if(!valid()||!resumed)return;
                controls();
                if(size==null){feedback("Check your connection and Gmail sign-in.");return;}
                if(!available())return;
                if(fromBrowse){
                    new AlertDialog.Builder(this).setTitle("Scan for conversations?")
                        .setMessage(size+"\n\nRead headers in All Mail, Spam and Trash, including unrelated email. Save archive names, numbers and dates on this phone. Nothing uploads.")
                        .setNegativeButton("Cancel",(d,i)->finish()).setPositiveButton("Start scan",(d,i)->begin(false)).show();
                    return;
                }
                boolean allowed=hasSms();
                String phone=allowed?"Compare also checks texts and media on this phone.":"SMS access is off. Only Gmail will be checked.";
                AlertDialog.Builder offer=new AlertDialog.Builder(this).setTitle("Check backups?")
                    .setMessage(size+"\n\nThe app reads email headers and saves names, numbers and dates privately on this phone. Mail stays unchanged.\n\n"+phone)
                    .setNegativeButton("Cancel",null).setPositiveButton(allowed?"Compare":"Scan Gmail",(d,i)->begin(allowed));
                if(allowed)offer.setNeutralButton("Gmail only",(d,i)->begin(false));
                offer.show();
            });
        });
    }
    private void feedback(String message){
        working=false;
        if(valid()&&resumed){controls();note(message==null?"Could not continue. Try again.":message);}
    }
    private void begin(boolean phone){
        if(!available()){note("Wait for the current task to finish.");return;}
        try{
            InventoryRun.start(this,phone);returnWhenDone=fromBrowse;seenBusy=true;controls();
            main.removeCallbacks(watch);main.postDelayed(watch,300);
        }catch(Exception e){feedback("Couldn’t start the scan. Try again later.");}
    }
    private void clear(){
        if(!available())return;
        new AlertDialog.Builder(this).setTitle("Clear saved counts?")
            .setMessage("This removes local names, numbers, counts and scan progress. Your backups and duplicate checks stay intact. You’ll need another scan to see conversations.")
            .setNegativeButton("Cancel",null).setPositiveButton("Clear data",(d,i)->{
                if(!available())return;
                working=true;controls();revision++;
                loader.submit(()->{
                    if(!Engine.running.compareAndSet(false,true)){runOnUiThread(()->feedback("Another task started."));return;}
                    boolean ok=false;
                    try(Catalog c=new Catalog(this,account)){
                        if(same()&&!Backfill.exists(prefs)){c.clear();ok=true;}
                    }catch(Exception ignored){}
                    finally{Engine.running.set(false);}
                    boolean success=ok;
                    runOnUiThread(()->{
                        working=false;
                        if(!valid()||!resumed)return;
                        if(!success){feedback("Couldn’t clear this history.");return;}
                        input.setText("");kind="All";styleTypes();go(0,0,0);
                    });
                });
            }).show();
    }
    private boolean measured(){
        return snapshot.completed>0&&!snapshot.partial&&!snapshot.stale&&snapshot.phone&&hasSms();
    }
    static String percentage(long n,long d){
        if(d<=0)return "—";
        if(n==0)return "0%";
        if(n==d)return "100%";
        double value=n*100d/d;
        if(value<.1)return "<0.1%";
        if(value>99.9)return ">99.9%";
        return String.format(Locale.US,"%.1f%%",value).replace(".0%","%");
    }
    private String summary(Catalog.Totals t){
        if(snapshot.partial)return snapshot.completed>0?"Previous":"Partial";
        if(snapshot.stale)return "Out of date";
        if(!measured())return "Unknown";
        if(t.eligible>0)return percentage(t.exact,t.eligible);
        if(t.gmail>0&&t.filtered==0&&t.held==0&&t.gmail==t.only+t.extra)return "Gmail only";
        return "Unknown";
    }
    private String period(int y,int m){
        if(y<0||m<0)return "Unknown date";
        return m>0?Month.of(m).getDisplayName(java.time.format.TextStyle.FULL,Locale.US)+" "+y:Integer.toString(y);
    }
    private void render(){
        content.removeAllViews();
        boolean data=snapshot.completed>0;
        tools.setVisibility(data?View.VISIBLE:View.GONE);
        if(!data){
            if(!snapshot.history.isEmpty()){
                label(content,"Saved history",20,NAVY,true);
                label(content,"Estimates from past backups. Messages in the same second count once.",14,MUTED,false);
                for(Map.Entry<Integer,Long> row:snapshot.history.entrySet())
                    count(content,String.valueOf(row.getKey()),row.getValue());
                ui.space(content,12);
            }
            if(snapshot.partial){
                ui.space(content,8);
                label(content,"First scan",18,NAVY,true);
                label(content,"Finish the scan to see conversations.",14,MUTED,false);
                if(available())ui.row(content,"Clear saved counts","exclude",this::clear);
            }
            return;
        }
        if(snapshot.partial||snapshot.stale||!measured()){
            String note=snapshot.partial?"Showing the last complete scan.":
                snapshot.stale?"Refresh to check this phone again.":
                "Gmail totals only.";
            label(content,note,14,warning(),true);
        }
        if(month!=0){messages();return;}
        Catalog.Totals t=year==0?snapshot.total:snapshot.years.get(year);
        if(t!=null)hero(t);
        if(year>0&&t!=null&&t.gmail>0)ui.row(content,"Conversations in "+year,"message",()->openThread(""));
        TreeMap<Integer,Catalog.Totals> rows=year==0?snapshot.years:snapshot.months;
        if(rows.isEmpty()){
            label(content,"No messages found.",16,MUTED,false);
            if(year!=0||!query.isEmpty()||!"All".equals(kind))action(content,"Clear filters",false,()->{
                input.setText("");kind="All";styleTypes();go(0,0,0);
            });
        }else{
            if(year!=0)ui.text(content,"By month",20,NAVY,600).setAccessibilityHeading(true);
            for(Map.Entry<Integer,Catalog.Totals> e:rows.descendingMap().entrySet())periodRow(e.getKey(),e.getValue());
        }
    }
    private String range(long from,long to){
        if(from<=0||to<=0)return "No visible records";
        return DATE.format(Instant.ofEpochMilli(from).atZone(zone))+" – "+DATE.format(Instant.ofEpochMilli(to).atZone(zone));
    }
    private void hero(Catalog.Totals t){
        boolean can=measured()&&t.eligible>0;
        boolean wide=!ui.largeText();
        LinearLayout pane=ui.box(content,wide);pane.setGravity(Gravity.CENTER_VERTICAL);
        pane.setBackground(bg(ui.day(0xff102847,0xff152c49),17));ui.pad(pane,15,16,14,16);
        if(can){
            FrameLayout disc=new FrameLayout(this);
            int size=px(wide?86:96);
            pane.addView(disc,new LinearLayout.LayoutParams(size,size));
            disc.addView(new Ring(this,t.exact/(float)t.eligible),new FrameLayout.LayoutParams(-1,-1));
            TextView pct=new TextView(this);
            pct.setTextColor(Color.WHITE);pct.setText(percentage(t.exact,t.eligible));pct.setGravity(Gravity.CENTER);
            ArchiveUi.type(pct,640);pct.setSingleLine(true);
            pct.setAutoSizeTextTypeUniformWithConfiguration(11,18,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            disc.addView(pct,new FrameLayout.LayoutParams(size-px(18),size,Gravity.CENTER));
        }
        LinearLayout words=ui.box(pane,false);
        if(wide)ui.weight(words);
        ui.pad(words,wide&&can?14:0,!wide&&can?10:0,0,0);
        String title=can?"Phone coverage":"Saved in Gmail";
        String amount=can?num(t.exact)+" of "+num(t.eligible):num(t.gmail)+" emails";
        String explanation=can?"Phone messages matched in Gmail":summary(t).equals("Gmail only")?"Gmail only · no phone comparison":"Phone comparison unavailable";
        ui.text(words,title,14,0xff64e6c5,565);ui.space(words,4);
        TextView pair=ui.text(words,amount,22,Color.WHITE,600);
        if(wide){pair.setSingleLine(true);pair.setAutoSizeTextTypeUniformWithConfiguration(15,23,1,android.util.TypedValue.COMPLEX_UNIT_SP);}
        ui.space(words,3);ui.text(words,explanation,13,0xffdbe6f6,420);
        pane.setContentDescription(title+", "+(can?percentage(t.exact,t.eligible)+", ":"")+amount+", "+explanation);
        pane.setScreenReaderFocusable(true);
        LinearLayout counts=ui.box(content,wide);
        ui.pad(counts,0,14,0,8);
        metric(counts,"In Gmail",t.gmail,wide);
        metric(counts,"SMS",t.sms,wide);metric(counts,"MMS",t.mms,wide);
        if(t.other>0)metric(counts,"Other",t.other,wide);
        ui.line(content);
        Button toggle=ui.row(content,expanded?"Hide details":"See details","review",()->{
            expanded=!expanded;render();
        });
        toggle.setTextColor(TEAL);
        toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("review",TEAL,21),null,ui.icon(expanded?"up":"down",TEAL,18),null);
        if(expanded){
            LinearLayout explanationBox=ui.box(content,false);explanationBox.setBackground(bg(CANVAS,12));ui.pad(explanationBox,13,11,13,8);
            count(explanationBox,"In Gmail",t.gmail);
            count(explanationBox,"Possible duplicates",t.extra);
            if(measured()){
                count(explanationBox,"Gmail only",t.only);
                ui.space(explanationBox,8);ui.line(explanationBox);ui.space(explanationBox,10);
                count(explanationBox,"Phone messages checked",t.eligible);
                count(explanationBox,"Exact matches",t.exact);
                count(explanationBox,"Time only",t.time);
                count(explanationBox,"Uncertain",t.ambiguous);
                count(explanationBox,"No match",t.gap);
                ui.space(explanationBox,5);
                count(explanationBox,"Filtered",t.filtered);
                count(explanationBox,"Needs review",t.held);
            }
            count(explanationBox,"Spam",t.spam);count(explanationBox,"Trash",t.trash);count(explanationBox,"Missing",t.missing);
            label(explanationBox,"Gmail includes duplicates. Only exact matches count toward phone coverage. Filters and messages held for review are excluded.",14,MUTED,false);
            if(snapshot.phone){
                ui.section(explanationBox,"Dates on this phone");
                label(explanationBox,"SMS  ·  "+range(snapshot.oldestSms,snapshot.newestSms)+"\nMMS  ·  "+range(snapshot.oldestMms,snapshot.newestMms),14,MUTED,false);
            }
            label(explanationBox,"Times use "+zone.getId()+". Some RCS chats appear as MMS. Attachments haven’t been checked.",14,MUTED,false);
            String report=InventoryRun.status(this);
            if(!report.isEmpty())label(explanationBox,report.replace("Gmail inventory ready. Phone comparison was skipped.","Gmail checked without comparing this phone."),14,MUTED,false);
            if(available())ui.row(explanationBox,"Clear saved counts","exclude",this::clear);
        }
        ui.space(content,16);
    }
    private void metric(LinearLayout pane,String caption,long n,boolean wide){
        if(!wide){count(pane,caption,n);return;}
        LinearLayout b=ui.box(pane,false);ui.weight(b);ui.pad(b,2,1,2,1);
        b.setScreenReaderFocusable(true);
        TextView value=ui.center(b,num(n),19,NAVY,600);
        value.setSingleLine(true);value.setAutoSizeTextTypeUniformWithConfiguration(11,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        ui.space(b,3);ui.center(b,caption,13,MUTED,450);
    }
    private void count(LinearLayout box,String name,long n){
        LinearLayout line=ui.box(box,true);
        TextView text=label(line,name,14,MUTED,false);ui.weight(text);
        TextView value=label(line,num(n),15,NAVY,true);value.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        ui.pad(value,8,0,0,6);line.setScreenReaderFocusable(true);
    }
    private static final class Ring extends View {
        final float fraction;
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Ring(Context c,float value){
            super(c);fraction=value;pen.setStyle(Paint.Style.STROKE);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override public void onDraw(Canvas c){
            float d=getWidth(),inset=d*.044f;
            pen.setStrokeWidth(inset*2);pen.setColor(0xff39526d);c.drawCircle(d/2,d/2,d/2-inset,pen);
            pen.setColor(0xff5de3c3);c.drawArc(inset,inset,d-inset,d-inset,-90f,360*fraction,false,pen);
        }
    }
    private void periodRow(int key,Catalog.Totals stats){
        boolean first=year==0;
        String period=first?period(key,0):key<1?"Undated":Month.of(key).getDisplayName(java.time.format.TextStyle.FULL,Locale.US);
        boolean can=measured()&&stats.eligible>0;
        String caption=summary(stats);
        String figures=num(stats.gmail)+" in Gmail"+(can?"   ·   "+num(stats.exact)+" / "+num(stats.eligible)+" matched":"");
        ui.line(content);
        LinearLayout row=ui.box(content,false);row.setBackground(ui.touch(Color.TRANSPARENT,10));
        ui.pad(row,0,12,0,12);row.setMinimumHeight(px(56));row.setFocusable(true);row.setScreenReaderFocusable(true);
        row.setContentDescription(period+", "+figures+", "+caption);
        row.setOnClickListener(v->go(first?key:year,first?0:key,0));
        boolean wide=!ui.largeText();
        LinearLayout top=ui.box(row,wide);
        TextView name=ui.text(top,period,17,NAVY,565);if(wide)ui.weight(name);
        TextView badge=ui.text(top,caption,15,can?ui.day(0xff007569,ui.green):MUTED,555);
        if(wide)badge.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        badge.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,ui.icon("next",MUTED,16),null);
        badge.setCompoundDrawablePadding(px(5));
        ui.space(row,4);ui.text(row,figures,13,MUTED,420);
        if(can){
            ui.space(row,8);
            LinearLayout bar=ui.box(row,true);bar.setWeightSum(1f);bar.setBackground(bg(ui.track,2));
            View fraction=new View(this);fraction.setBackground(bg(ui.green,2));
            bar.addView(fraction,new LinearLayout.LayoutParams(0,px(4),(float)stats.exact/stats.eligible));
        }
    }
    static String stateText(String state){
        switch(state==null?"":state){
            case "exact":return "Matched";
            case "time":return "Time only";
            case "ambiguous":return "Uncertain";
            case "gap":return "No match";
            case "spam":return "In Spam";
            case "trash":return "In Trash";
            case "missing":return "Missing";
            case "filtered":return "Filtered";
            case "held":return "Needs review";
            case "only":return "Gmail only";
            case "extra":return "Possible duplicate";
            default:return "Unknown";
        }
    }
    private void openThread(String id){
        if(valid())startActivity(new Intent(this,ConversationActivity.class).putExtra("year",year)
            .putExtra("anchor",id).putExtra("scope",Match.sha(account)));
    }
    private void messages(){
        Catalog.Totals t=snapshot.months.get(month);
        if(t!=null)label(content,num(t.sms)+" SMS  ·  "+num(t.mms)+" MMS"+(t.other>0?"  ·  "+num(t.other)+" other":"")+" in Gmail",14,MUTED,false);
        label(content,"Page "+num(page+1)+"  ·  "+(snapshot.items.isEmpty()?"No records":num(snapshot.items.size())+" shown"),14,MUTED,false);
        if(page>0)action(content,"Previous page",false,()->go(year,month,page-1));
        ui.space(content,8);
        for(Catalog.Item row:snapshot.items){
            ui.line(content);
            LinearLayout entry=ui.box(content,false);entry.setScreenReaderFocusable(true);ui.pad(entry,0,12,0,7);
            String address=NameBook.clean(row.address),person=NameBook.clean(row.title);
            if(!person.isEmpty()&&!address.isEmpty()&&!person.contains(address))person+="  ·  "+address;
            if(person.isEmpty())person=address.isEmpty()?"Unknown number":address;
            label(entry,person,16,NAVY,true);
            label(entry,(row.ms>0?WHEN.format(Instant.ofEpochMilli(row.ms).atZone(zone)):"Undated")+"  ·  "+row.kind,14,MUTED,false);
            String status=stateText(row.state);
            boolean current=measured();
            if(snapshot.partial||snapshot.stale)status="Last check  ·  "+status;
            else if(!current&&"only".equals(row.state))status="In Gmail";
            int color=current&&"exact".equals(row.state)?ui.day(0xff017466,ui.green):
                current&&!"only".equals(row.state)?warning():TEAL;
            boolean compact=!ui.largeText()&&!TextUtils.isEmpty(row.detail)&&row.detail.length()<=24;
            LinearLayout notes=ui.box(entry,compact);
            TextView state=label(notes,status,14,color,true);
            if(compact){state.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));ui.pad(state,0,0,10,6);}
            if(!TextUtils.isEmpty(row.detail)){
                TextView caption=label(notes,row.detail,14,MUTED,false);if(compact)ui.weight(caption);
            }
            if(!TextUtils.isEmpty(row.id)){
                entry.setBackground(ui.touch(Color.TRANSPARENT,10));entry.setFocusable(true);
                entry.setOnClickListener(v->openThread(row.id));
                entry.setContentDescription(person+", "+row.kind+", "+(row.ms>0?WHEN.format(Instant.ofEpochMilli(row.ms).atZone(zone)):"Undated")+", "+status+". Open conversation");
                ((TextView)entry.getChildAt(0)).setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,ui.icon("next",MUTED,18),null);
            }
        }
        if(snapshot.more)action(content,"Next page",true,()->go(year,month,page+1));
    }
}
