// SMS Backup+ Private. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import static android.Manifest.permission.*;
import static sms.backup.plus.service.ArchiveUi.num;
import static sms.backup.plus.service.ArchiveArt.*;

public final class ArchiveActivity extends Activity {
    private static final int HOME=0,REVIEW=1,SETTINGS=2,GMAIL=3,SOURCES=4,AUTOMATIC=5;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService reader=Executors.newSingleThreadExecutor();
    private final List<View> controls=new ArrayList<>();
    private final CheckBox[] source=new CheckBox[3];
    private final ScrollView[] pages=new ScrollView[6];
    private final LinearLayout[] content=new LinearLayout[6];
    private final Button[] tabs=new Button[3];
    private final TextView[] metrics=new TextView[3],keys=new TextView[3];
    private static final int BROWSE_REQUEST=314;
    private final String[] symbols={"cloud","message","gear"};
    private final String[] tabTitles={"Backup","Browse","Settings"};
    private final String[] options={"Text messages","Media messages and RCS","Call history"};
    private ArchiveUi u;
    private int page=-1,returnPage=SETTINGS,sequence;
    private TextView status,subtitle,autoInfo,summary,lockNote,accountHint,phase;
    private LinearLayout dashboard,rail,values,links;
    private Button pilot,apply,auto,stop,forget,held,names,preview,full,detailsButton,interruptions,connect,checkAll;
    private Button pauseQueue,resumeQueue,cancelQueue,recent,
        loginPreview,viewGaps,viewSkips;
    private final Map<Button,TextView> ends=new HashMap<>();
    private Button accountRow,sourcesRow,datesRow,automaticRow,filtersRow,homeRow,homeSchedule;
    private Dial dial;
    private PreviewLedger snapshot;
    private String startScope="",resumeId="",pending="",report="",reviewKey;
    private boolean unmetered=true,built,optionsForQueue;
    private Object backCallback;
    private EditText address,password;
    private SharedPreferences prefs;
    String reviewedReport;
    private static final String START_PREF="ui.start";
    private long from,preferredFrom,starting,pendingStart;
    private boolean foreground,resettingSources;
    private TextView pilotHint,rangeHint,reviewHint;
    private Button coverage,attention,createLabels,recheckLabels;
    private Fold checks,phonePreview,more;
    private LinearLayout panel,backupOptions,quickActions;
    private TextView activityTitle,activityNote;
    private Button autoReport,frequency,startTime,detailsHome;
    private Destination years;
    private int dialHeight;
    private BackupSteps steps;
    private final AutoTiming timing=new AutoTiming();
    private LinearLayout legend,clockCard;
    private TextView nextTime,lastRun,scheduleHint;
    private Button restoreIndex,indexRow,autoSetup,checkPhone,checkRcs;
    private final SharedPreferences.OnSharedPreferenceChangeListener observer=(p,key)->{
        if(!foreground)return;
        // Progress checkpoints can arrive faster than the screen refresh rate.
        if(key!=null&&Engine.running.get()&&(Backfill.DISPLAY.equals(key)||Backfill.VERIFIED.equals(key)||Backfill.LAST.equals(key)))return;
        handler.removeCallbacks(this.tick);handler.post(this.tick);
    };
    private int px(int v){return u.dp(v);}
    private <T extends View> T control(T v){controls.add(v);return v;}
    private Button primary(LinearLayout p,String s,Runnable run){return control(u.button(p,s,true,run));}
    private Button second(LinearLayout p,String s,Runnable run){
        Button b=control(u.button(p,s,false,run));b.setBackground(u.touch(0,13));return b;
    }
    private Button row(LinearLayout p,String title,String symbol,Runnable run){return control(u.row(p,title,symbol,run));}
    private Button pref(LinearLayout p,String name,String symbol,Runnable run){
        LinearLayout r=u.box(p,true);r.setBackground(u.touch(0,10));
        Button b=row(r,name,symbol,run);u.weight(b);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon(symbol,u.soft,22),null,null,null);b.setBackground(null);
        b.setPaddingRelative(px(1),px(10),px(4),px(10));
        TextView more=u.text(r,"",14,u.soft,420);more.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        more.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,u.icon("next",u.soft,17),null);
        more.setCompoundDrawablePadding(px(6));more.setMaxWidth(px(132));more.setMaxLines(2);more.setEllipsize(android.text.TextUtils.TruncateAt.END);
        more.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));more.setMinimumHeight(px(50));
        if(u.largeText()){
            r.setOrientation(LinearLayout.VERTICAL);r.setGravity(Gravity.START);u.pad(r,0,3,0,6);
            b.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));u.pad(b,1,8,0,2);
            more.setGravity(Gravity.START);more.setMinHeight(px(32));more.setMinimumHeight(px(32));more.setMaxWidth(Integer.MAX_VALUE);
            more.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));u.pad(more,37,0,0,3);
            more.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,null,null);
            b.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon(symbol,u.soft,22),null,u.icon("next",u.soft,17),null);
        }
        more.setOnClickListener(v->{if(b.isEnabled())b.performClick();});more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ends.put(b,more);return b;
    }
    private void value(Button b,String s){
        if(!s.contentEquals(ends.get(b).getText())){set(ends.get(b),s);b.setContentDescription(b.getText()+", "+s);}
        ends.get(b).setAlpha(b.getAlpha());
    }
    private EditText field(LinearLayout b,String label,int type){
        EditText e=new EditText(this);e.setSingleLine();e.setHint(label);e.setTextSize(16);
        e.setContentDescription(label);e.setTextColor(u.ink);e.setHintTextColor(u.soft);
        e.setInputType(type);e.setSaveEnabled(false);e.setBackground(ArchiveUi.fill(u.surface,px(12)));
        u.pad(e,15,15,15,15);e.setMinHeight(px(52));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=px(12);b.addView(e,p);return control(e);
    }
    @Override public void onCreate(Bundle state){
        u=new ArchiveUi(this);if(u.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);
        Profiles316.initialize(this);
        reader.execute(()->{
            PreviewCache.maintain(getApplicationContext());
            WarmWorker.schedule(getApplicationContext());
            try{Privacy315.migrateOptions(getApplicationContext());}
            catch(RuntimeException error){runOnUiThread(()->{if(!isDestroyed())note("Couldn’t protect local settings. Check device storage.");});}
        });
        MessageFilter.retireOldPreview(this);
        prefs=Vault.prefs(this);
        // Existing profiles retain their source selection and any previously approved scope.
        if(!prefs.contains("mask")&&!prefs.contains("sealed")&&!prefs.contains("account")&&!prefs.contains("ready")&&
            !prefs.contains("autoMask")&&!Backfill.exists(prefs))prefs.edit().putInt("mask",3).apply();
        ArchiveWorker.narrow(this,prefs.getInt("mask",7));
        AutoSchedule.reconcile(this);
        from=prefs.getLong("from",Match.FIRST);preferredFrom=prefs.getLong(START_PREF,from);
        u.systemBars();
        LinearLayout shell=u.box(null,false);shell.setBackgroundColor(u.paper);u.insets(shell);
        FrameLayout host=new FrameLayout(this);shell.addView(host,new LinearLayout.LayoutParams(-1,0,1));
        int width=getResources().getConfiguration().screenWidthDp;
        for(int i=0;i<pages.length;i++){
            ScrollView s=pages[i]=new ScrollView(this);s.setFillViewport(true);s.setVerticalScrollBarEnabled(false);
            LinearLayout v=content[i]=u.box(null,false);v.setFocusableInTouchMode(true);
            int pad=width>=600?32:width<355?18:23;
            u.pad(v,pad,6,pad,18);s.addView(v,new ScrollView.LayoutParams(-1,-2));host.addView(s,new FrameLayout.LayoutParams(width>620?px(620):-1,-1,Gravity.CENTER_HORIZONTAL));
            s.setVisibility(View.GONE);
        }
        home(content[HOME]);review(content[REVIEW]);settings(content[SETTINGS]);signIn(content[GMAIL]);
        sources(content[SOURCES]);automatic(content[AUTOMATIC]);
        u.line(shell);rail=u.box(shell,true);
        for(int i=0;i<tabs.length;i++){
            final int j=i;
            Button t=tabs[i]=u.button(rail,tabTitles[i],false,()->selectTab(j));
            u.weight(t);t.setTextSize(12);t.setBackground(u.touch(0,12));t.setCompoundDrawablePadding(px(5));
            t.setMinimumHeight(px(68));t.setMinHeight(px(68));u.pad(t,2,10,2,9);
            t.setMaxLines(1);
            t.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        setContentView(shell);built=true;
        if(state!=null)returnPage=state.getInt("parent",SETTINGS);
        go(state==null?HOME:state.getInt("page",HOME));update();
    }
    private void selectTab(int tab){
        if(tab!=1){go(tab);return;}
        if(!prefs.contains("sealed")||prefs.getString("account","").isEmpty()){
            note("Connect Gmail to browse saved messages.");return;
        }
        startActivityForResult(new Intent(this,ConversationActivity.class).putExtra("browseTab",true)
            .putExtra("scope",Match.sha(prefs.getString("account",""))),BROWSE_REQUEST);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==Privacy315.REPORT){
            String approved=reviewedReport;reviewedReport=null;
            if(result==RESULT_OK&&approved!=null)reader.execute(()->{
                boolean ok=Privacy315.write(getApplicationContext(),data,approved);
                runOnUiThread(()->{if(!isDestroyed())note(ok?"Diagnostic report saved.":"Couldn’t save the report.");});
            });
            return;
        }
        if(request==BROWSE_REQUEST&&result==RESULT_OK&&data!=null)go(data.getBooleanExtra("settings",false)?SETTINGS:HOME);
    }
    private void home(LinearLayout p){
        LinearLayout header=u.box(p,true);
        u.heading(header,"Backup");u.weight(header.getChildAt(0));
        header.addView(new Mark(u),new LinearLayout.LayoutParams(px(33),px(33)));
        boolean small=getResources().getConfiguration().screenHeightDp<725||u.largeText();
        u.space(p,small?5:13);
        steps=new BackupSteps(u,p);dialHeight=px(small?148:199);
        dial=new Dial(u);p.addView(dial,new LinearLayout.LayoutParams(-1,dialHeight));
        u.space(p,small?9:14);status=u.center(p,"",27,u.ink,640);u.pad(status,0,0,0,5);
        status.setAccessibilityHeading(true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        subtitle=u.center(p,"",15,u.soft,420);
        rangeHint=u.center(p,"",13,u.blue,480);u.pad(rangeHint,0,4,0,0);
        values=u.box(p,!u.largeText());u.pad(values,0,small?12:19,0,small?5:10);
        for(int i=0;i<3;i++){
            if(i>0&&!u.largeText()){View line=new View(this);line.setBackgroundColor(u.rule);values.addView(line,new LinearLayout.LayoutParams(Math.max(1,px(1)/2),px(36)));}
            LinearLayout cell=u.box(values,u.largeText());if(!u.largeText())u.weight(cell);
            metrics[i]=u.center(cell,"",22,u.ink,620);metrics[i].setMaxLines(1);
            metrics[i].setAutoSizeTextTypeUniformWithConfiguration(12,22,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            keys[i]=u.center(cell,"",13,u.soft,440);u.pad(keys[i],0,4,0,0);
            if(u.largeText()){
                u.weight(metrics[i]);u.weight(keys[i]);
                keys[i].setGravity(Gravity.START);metrics[i].setGravity(Gravity.END);u.pad(metrics[i],0,4,12,4);
            }
        }
        phase=u.center(p,"",14,u.soft,430);u.pad(phase,0,9,0,0);
        legend=u.box(p,!u.largeText());u.pad(legend,0,10,0,0);
        String[] names={"Matched","To save","Filtered","Skipped"};
        for(int i=0;i<4;i++){
            LinearLayout key=u.box(legend,true);if(!u.largeText())u.weight(key);
            key.setGravity(Gravity.CENTER);
            View dot=new View(this);dot.setBackground(ArchiveUi.fill(dial.colors[i],px(6)));
            key.addView(dot,new LinearLayout.LayoutParams(px(7),px(7)));
            u.pad(u.text(key,names[i],11,u.soft,460),4,4,0,4);
        }
        LinearLayout actions=u.box(p,true);u.pad(actions,0,small?8:18,0,0);
        pauseQueue=u.button(actions,"Pause backup",true,()->{
            Backfill.stop(this,prefs.getString(Backfill.TOKEN,""),false);update();
        });
        resumeQueue=u.button(actions,"Resume backup",true,()->{
            resumeId=prefs.getString(Backfill.TOKEN,"");startScope=scope();unmetered=prefs.getBoolean(Backfill.UNMETERED,true);begin("resume");
        });
        for(Button b:new Button[]{pauseQueue,resumeQueue})u.weight(b);
        pauseQueue.setCompoundDrawablesWithIntrinsicBounds(u.icon("pause",Color.WHITE,18),null,null,null);
        resumeQueue.setCompoundDrawablesWithIntrinsicBounds(u.icon("play",Color.WHITE,18),null,null,null);
        stop=u.button(p,"Stop",false,()->{if(InventoryRun.busy())InventoryRun.stop();Engine.stop=true;Engine.status="Finishing this step…";});
        links=u.box(p,false);u.pad(links,0,4,0,0);
        connect=primary(links,"Connect Gmail",()->go(mask()==0?SOURCES:GMAIL));
        apply=primary(links,"Back up now",()->confirm(Engine.APPLY));
        recent=primary(links,"Check for new items",this::recent);
        full=primary(links,"Scan Gmail",this::fullScan);
        restoreIndex=second(links,"Restore saved index",this::openIndex);
        createLabels=primary(links,"Set up Gmail labels",this::setupLabels);
        createLabels.setFilterTouchesWhenObscured(true);
        recheckLabels=second(links,"Check labels again",()->begin(Engine.PREVIEW));
        quickActions=u.box(links,false);
        preview=primary(quickActions,"Check for new items",()->begin(Engine.PREVIEW));
        attention=row(links,"See unconfirmed items","search",this::details);
        attention.setTextColor(u.blue);
        u.space(p,small?10:18);
        detailsHome=u.row(p,"Details","review",()->go(REVIEW));
        more=new Fold(p,"More options","sources");
        backupOptions=more.body;
        pilot=row(backupOptions,"Try up to 10 items","mail",()->confirm(Engine.PILOT));
        pilotHint=u.text(backupOptions,"Saves a small batch to Gmail.",14,u.soft,430);u.pad(pilotHint,37,0,0,6);
        checkAll=row(backupOptions,"Check again","history",()->begin(Engine.PREVIEW));
        cancelQueue=u.row(backupOptions,"Cancel backup","x",this::cancelBackfill);
        cancelQueue.setTextColor(u.day(0xffb93229,0xffffaca4));
        homeRow=pref(p,"What to back up","sources",()->go(SOURCES));
        homeSchedule=pref(p,"Automatic backups","history",()->go(AUTOMATIC));
        scheduleHint=u.text(p,"",14,u.soft,430);scheduleHint.setOnClickListener(v->go(AUTOMATIC));
    }
    /** Local disclosure. Expanding a section never grants access or starts a job. */
    private final class Fold {
        final Button header;
        final LinearLayout body;
        final String label,shape;
        boolean touched;
        Fold(LinearLayout parent,String label,String shape){
            this.label=label;this.shape=shape;
            header=u.row(parent,label,shape,()->toggle());
            body=u.box(parent,false);
            setOpen(false);
        }
        void toggle(){touched=true;setOpen(body.getVisibility()!=View.VISIBLE);}
        void setOpen(boolean open){
            show(body,open);
            header.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon(shape,u.soft,22),null,
                u.icon(open?"up":"down",u.soft,18),null);
            header.setContentDescription(label+(open?", expanded":", collapsed"));
            if(open&&this==phonePreview)renderPreview();
            if(open&&touched)header.post(()->{
                if(!header.isShown()||page<0)return;
                int bottom=body.getBottom();
                ScrollView sc=pages[page];
                if(body.getParent()==content[page]&&bottom>sc.getScrollY()+sc.getHeight()-px(8))
                    sc.smoothScrollTo(0,Math.min(header.getTop(),bottom-sc.getHeight()+px(16)));
            });
        }
    }
    private final class Destination {
        final Button button;
        final TextView detail;
        Destination(LinearLayout group,String title,String symbol,String hint,Runnable open){
            LinearLayout box=u.box(group,false);
            box.setBackground(u.touch(0,13));u.pad(box,0,0,0,9);
            button=u.row(box,title,symbol,open);button.setBackground(null);
            u.pad(button,0,10,0,2);button.setMinHeight(px(48));button.setMinimumHeight(px(48));
            button.setTextSize(17);ArchiveUi.type(button,550);
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon(symbol,u.blue,23),null,u.icon("next",u.soft,18),null);
            detail=u.text(box,hint,14,u.soft,420);u.pad(detail,37,1,3,4);
            box.setOnClickListener(v->button.performClick());box.setFocusable(false);
            box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            // The whole row is actionable by touch. Accessibility sees one focus target.
            detail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            caption(hint);
        }
        void caption(String hint){
            set(detail,hint);button.setContentDescription(button.getText()+", "+hint);
        }
    }
    private void review(LinearLayout p){
        u.subhead(p,"Details",this::back);
        panel=u.box(p,false);
        u.section(panel,"Backup activity");
        activityTitle=u.text(panel,"",20,u.ink,590);u.pad(activityTitle,0,4,0,4);
        activityNote=u.text(panel,"",14,u.soft,430);
        detailsButton=u.row(panel,"View activity","report",this::report);
        interruptions=u.row(panel,"Interruption history","history",()->
            ReportView.show(u,"Interruption history",Interruptions.display(prefs)));
        u.line(panel);
        u.section(p,"In Gmail");
        LinearLayout group=u.box(p,false);
        new Destination(group,"Conversations","message","Search names, numbers and messages",
            ()->startActivity(new Intent(this,ConversationActivity.class)));
        years=new Destination(group,"By year","calendar",ArchiveHomeSummary.FALLBACK,
            ()->startActivity(new Intent(this,InventoryActivity.class)));
        u.space(p,6);u.line(p);u.section(p,"On this phone");
        phonePreview=new Fold(p,"Last check","review");
        dashboard=u.box(phonePreview.body,false);
        viewGaps=row(phonePreview.body,"Phone conversations","message",()->chats(-1));
        checks=new Fold(p,"Backup checks","search");
        LinearLayout tools=checks.body;
        reviewHint=u.text(tools,"",14,u.soft,470);u.pad(reviewHint,0,6,0,6);
        coverage=row(tools,"Check backups","search",()->{
            if(Engine.running.get()||Backfill.exists(prefs)){note("Finish the current backup first.");return;}
            startActivity(new Intent(this,CoverageActivity.class));
        });
        u.row(tools,"Backup health","review",this::health);
        held=row(tools,"See unconfirmed items","clock",this::details);
        viewSkips=row(tools,"Skipped by filters","exclude",()->startActivity(new Intent(this,FilterActivity.class).putExtra("review",true)));
        row(tools,"Test filters","filter",()->begin(Engine.FILTER));
    }
    private LinearLayout group(LinearLayout p){
        LinearLayout card=u.box(p,false);card.setBackground(ArchiveUi.fill(u.surface,px(18)));
        u.pad(card,14,2,12,2);return card;
    }
    private void openIndex(){
        if(Engine.running.get()||Backfill.exists(prefs)||!prefs.contains("sealed"))return;
        startActivity(new Intent(this,IndexActivity.class));
    }
    private void settings(LinearLayout p){
        u.heading(p,"Settings");
        lockNote=u.text(p,"Finish or cancel the backup to change these settings.",14,u.soft,430);u.pad(lockNote,0,0,0,3);
        u.section(p,"Backup preferences");
        LinearLayout backup=group(p);
        accountRow=pref(backup,"Gmail account","mail",()->go(GMAIL));
        sourcesRow=pref(backup,"What to back up","sources",()->go(SOURCES));
        automaticRow=pref(backup,"Automatic backups","history",()->go(AUTOMATIC));
        u.section(p,"Browsing");LinearLayout browse=group(p);
        u.row(browse,"Offline access & photos","photo",()->PreviewCache.options(this,reader));
        row(browse,"Names and numbers","contact",()->startActivity(new Intent(this,ChatActivity.class).putExtra("edit",true)));
        u.space(p,10);
        Fold tools=new Fold(p,"Data & privacy","index");
        indexRow=row(tools.body,"Backup index","index",this::openIndex);
        u.row(tools.body,"Delete all local data","alert",()->Privacy315.clear(this)).setTextColor(u.day(0xffb93229,0xffffaca4));
        u.row(p,"Help","help",this::help);
        Button tip=u.row(p,"Buy me a coffee on Ko-fi","coffee",()->helpTopic(topics.length-1));
        tip.setTextColor(u.blue);
        tip.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon("coffee",u.blue,22),null,u.icon("outside",u.soft,17),null);
        String version=sms.backup.plus.BuildConfig.VERSION_NAME;
        TextView footer=u.center(p,"SMS Archive  "+version,12,u.soft,430);u.pad(footer,0,16,0,8);
    }
    private void signIn(LinearLayout p){
        u.subhead(p,"Gmail account",this::back);
        accountHint=u.text(p,"",16,u.soft,430);u.pad(accountHint,0,10,0,5);
        u.text(p,"New and existing archives work. Turn off Gmail’s IMAP folder size limits. If SMS or Call log is missing, you can set it up after connecting.",14,u.soft,410);
        address=field(p,"Gmail address",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        address.setText(prefs.getString("account",""));
        password=field(p,"Google app password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE|
            android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        password.setFilterTouchesWhenObscured(true);
        u.space(p,10);
        u.text(p,"A Google app password gives broad access to Gmail. It stays encrypted on this phone.",14,u.soft,410);
        u.text(p,"Pause any other SMS backup app using this account to avoid duplicates.",14,u.soft,410);
        row(p,"Create an app password","mail",this::appPasswords);
        u.line(p);u.space(p,14);
        u.text(p,"We’ll check for earlier backups first. Nothing uploads until you approve it.",15,u.ink,475);
        loginPreview=primary(p,"Connect and check",()->begin(Engine.PREVIEW));
        loginPreview.setFilterTouchesWhenObscured(true);
        u.row(p,"Sign-in help","help",()->helpTopic(0));
        forget=second(p,"Disconnect Gmail",this::forget);forget.setTextColor(u.day(0xffbc352d,0xffff9691));
    }
    private void sources(LinearLayout p){
        u.subhead(p,"What to back up",this::back);u.space(p,12);

        for(int i=0;i<3;i++){
            CheckBox cb=new CheckBox(this);cb.setText(options[i]);cb.setButtonTintList(ColorStateList.valueOf(u.blue));
            cb.setTextColor(u.ink);cb.setTextSize(16);cb.setMinHeight(px(56));u.pad(cb,10,0,0,0);
            cb.setChecked((prefs.getInt("mask",7)&(1<<i))!=0);control(cb);source[i]=cb;
            p.addView(cb,new LinearLayout.LayoutParams(-1,-2));cb.setOnCheckedChangeListener((v,on)->{if(!resettingSources){saveSelection();update();}});
        }
        u.line(p);u.space(p,8);
        datesRow=pref(p,"Date range","calendar",this::chooseDate);
        filtersRow=pref(p,"Message filters","filter",()->startActivity(new Intent(this,FilterActivity.class)));
        u.line(p);u.space(p,14);u.text(p,"Only messages Android shares can be saved. Some RCS chats appear as MMS. Contact names are optional.",14,u.soft,410);
        if(prefs.getLong("auto",0)>0){u.space(p,12);u.text(p,"To include newly selected items, check for new items and restart automatic backups.",14,u.soft,410);}
        u.space(p,16);checkPhone=primary(p,"Check phone",()->begin(Engine.CHECK));
        names=row(p,"Allow contact names","contact",()->requestPermissions(new String[]{READ_CONTACTS},72));
        checkRcs=row(p,"RCS diagnostics","signal",()->startActivity(new Intent(this,RcsActivity.class)));
        row(p,"Android app permissions","gear",()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:"+getPackageName()))));
    }
    private void automatic(LinearLayout p){
        u.subhead(p,"Automatic backups",this::back);u.space(p,15);
        autoInfo=u.text(p,"",17,u.ink,510);
        u.space(p,8);
        clockCard=group(p);u.pad(clockCard,16,14,16,14);
        nextTime=clockLine("Next attempt","clock");u.space(clockCard,12);u.line(clockCard);u.space(clockCard,12);
        lastRun=clockLine("Last run","history");
        frequency=pref(p,"Frequency","calendar",this::chooseFrequency);
        startTime=pref(p,"Start time","clock",this::chooseTime);
        u.line(p);u.space(p,12);
        u.text(p,"New items back up on an unmetered connection when the battery isn’t low. Android sets the exact time.",15,u.soft,420);
        u.space(p,16);autoSetup=primary(p,"Go to Backup",()->go(HOME));
        auto=primary(p,"Enable automatic backups",this::schedule);
        summary=u.text(p,"",14,u.soft,430);u.pad(summary,0,15,0,0);
        autoReport=u.row(p,"Recent activity","history",()->ReportView.show(u,"Automatic backup",AutoRuns.recent(prefs,System.currentTimeMillis())+"\n\n"+ArchiveWorker.summary(prefs)+AutoRuns.display(prefs)));
    }

    private TextView clockLine(String title,String icon){
        TextView label=u.text(clockCard,title,14,u.blue,540);
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(u.icon(icon,u.blue,17),null,null,null);
        label.setCompoundDrawablePadding(px(8));
        TextView detail=u.text(clockCard,"",17,u.ink,500);u.pad(detail,25,6,0,0);return detail;
    }
    private void chats(int year){
        if(Engine.running.get()||Backfill.exists(prefs)){note("Conversations are available when the backup finishes.");return;}
        startActivity(new Intent(this,ChatActivity.class).putExtra("year",year));
    }
    private void go(int next){
        if(next<0||next>=pages.length)return;
        if(next>=GMAIL&&page>=0&&page<GMAIL)returnPage=page;
        if(page==GMAIL&&next!=GMAIL){
            password.setText("");
            address.setText(prefs.getString("account",""));
        }
        if(next==HOME&&page!=HOME){more.touched=false;more.setOpen(false);}
        if(page>=0)getSystemService(InputMethodManager.class).hideSoftInputFromWindow(pages[page].getWindowToken(),0);
        page=next;
        for(int i=0;i<pages.length;i++)show(pages[i],page==i);
        show(rail,page<GMAIL);
        for(int i=0;i<tabs.length;i++){
            boolean on=(page==REVIEW?HOME:page)==i;int ink=on?u.blue:u.soft;
            Button t=tabs[i];t.setSelected(on);t.setTextColor(ink);ArchiveUi.type(t,on?640:470);
            t.setCompoundDrawablesWithIntrinsicBounds(null,u.icon(symbols[i],ink,24),null,null);
        }
        content[page].requestFocus();pages[page].scrollTo(0,0);
        if(Build.VERSION.SDK_INT>=33)updateBackCallback();
        if(next==REVIEW)reviewKey=null;
        update();
    }
    private void renderPreview(){
        if(snapshot!=null&&dashboard.getChildCount()==0)snapshot.render(u,dashboard,this::chats);
    }
    private void loadPreview(){
        final int current=++sequence;dashboard.removeAllViews();
        final boolean reviewing=page==REVIEW;
        String account=prefs.getString("account","");
        if(reviewing){
            show(viewGaps,false);u.text(dashboard,"Reading the last check…",15,u.soft,430);
            years.caption(ArchiveHomeSummary.FALLBACK);
        }
        reader.execute(()->{
            Context app=getApplicationContext();
            ArchiveHomeSummary info=reviewing?ArchiveHomeSummary.read(app,account):null;
            PreviewLedger l=PreviewLedger.read(app);
            runOnUiThread(()->{
                if(!isDestroyed()&&sequence==current&&account.equals(prefs.getString("account",""))){
                    snapshot=l;
                    if(reviewing){
                        years.caption(info.caption);dashboard.removeAllViews();
                        if(phonePreview.body.getVisibility()==View.VISIBLE)renderPreview();
                        show(viewGaps,l.complete);show(viewSkips,l.complete||prefs.getLong("auto",0)>0);
                    }
                    update();
                }
            });
        });
    }
    @android.annotation.TargetApi(33)
    private void updateBackCallback(){
        if(backCallback!=null&&page==HOME){
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback)backCallback);
            backCallback=null;
        }else if(backCallback==null&&page!=HOME){
            android.window.OnBackInvokedCallback cb=this::back;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cb);
            backCallback=cb;
        }
    }
    private void back(){go(page>=GMAIL?returnPage:HOME);}
    @Override public void onBackPressed(){if(page==HOME)super.onBackPressed();else back();}
    @Override public void onNewIntent(Intent i){super.onNewIntent(i);go(HOME);}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putInt("page",page);out.putInt("parent",returnPage);
    }
    private final Runnable tick=this::update;
    @Override protected void onResume(){
        super.onResume();foreground=true;
        GroupWorker.schedule(this);
        prefs.registerOnSharedPreferenceChangeListener(observer);
        if(page==REVIEW)reviewKey=null;
        update();
    }
    @Override protected void onPause(){
        foreground=false;timing.stop();prefs.unregisterOnSharedPreferenceChangeListener(observer);
        handler.removeCallbacks(tick);super.onPause();
    }
    @Override protected void onDestroy(){sequence++;reader.shutdownNow();super.onDestroy();}
    private int mask(){int n=0;for(int i=0;i<3;i++)if(source[i].isChecked())n|=1<<i;return n;}
    private String email(){return address.getText().toString().trim().toLowerCase(Locale.US);}
    private String scope(){return MessageFilter.scope(email(),mask(),from,prefs.getLong("until",0),MessageFilter.revision(this));}
    private boolean allowed(String perm){return checkSelfPermission(perm)==PackageManager.PERMISSION_GRANTED;}
    private void show(View v,boolean on){v.setVisibility(on?View.VISIBLE:View.GONE);}
    private void saveSelection(){
        if(!built)return;
        if(Engine.running.get()||Backfill.exists(prefs)){
            int prior=prefs.getInt("mask",7),selected=mask();
            if(prior==selected)return;
            if(ArchiveWorker.inProgress&&!Backfill.exists(prefs)&&(selected&prior)==selected){
                // Revocation wins at the next write boundary, even if a job
                // started between drawing the checkbox and its click.
                ArchiveWorker.narrow(this,selected);
                prefs.edit().putInt("mask",selected).apply();
            }else{
                resettingSources=true;
                try{for(int i=0;i<3;i++)source[i].setChecked((prior&(1<<i))!=0);}
                finally{resettingSources=false;}
                note("Backup started. Your previous selections are still in use.");
            }
            return;
        }
        ArchiveWorker.narrow(this,mask());
        prefs.edit().putInt("mask",mask()).putLong("from",from).putLong(START_PREF,preferredFrom).apply();
    }
    private static void set(TextView v,String s){if(!s.contentEquals(v.getText()))v.setText(s);}
    private void report(){
        boolean queue=Backfill.exists(prefs);
        TransferMeter meter=Transfer.live;
        if(!queue||meter==null||!Engine.running.get()||!prefs.getBoolean(Backfill.RUN,false)){
            ReportView.show(u,queue?"Backup progress":"Backup activity",report);return;
        }
        // A fixed snapshot stays readable when a screen reader is moving through the rows.
        TransferMeter.Snapshot data=meter.snapshot();
        ScrollView scroll=new ScrollView(this);
        LinearLayout body=u.box(null,false);u.pad(body,22,12,22,14);scroll.addView(body);
        LinearLayout speed=u.box(body,false);speed.setBackground(ArchiveUi.fill(u.tint,px(14)));u.pad(speed,14,12,14,12);
        u.text(speed,data.period,14,u.blue,520).setAccessibilityHeading(true);
        u.text(speed,data.rate+" saved per minute",22,u.ink,640);
        u.space(speed,8);
        timingRow(speed,"All uploads",data.payload);
        timingRow(speed,"With media",data.media);
        u.space(speed,5);
        u.text(speed,data.connections,14,data.limited?u.ink:u.blue,550);
        u.section(body,"Time per step");
        u.text(body,data.largest,16,u.ink,580);
        u.space(body,6);
        for(int i=0;i<data.averages.length;i++){
            timingRow(body,data.stage(i),data.averages[i]);
            LinearLayout bar=u.box(body,true);bar.setBackgroundColor(u.rule);
            bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            bar.setWeightSum(1);
            View fill=new View(this);fill.setBackgroundColor(i==data.longest?u.blue:u.soft);
            bar.addView(fill,new LinearLayout.LayoutParams(0,px(3),data.weights[i]));
            u.space(body,6);
        }
        for(String line:report.split("\n")){
            if(line.contains(" uploads/min")){timingRow(body,"Average",line.split("  ·")[0]);break;}
        }
        String saved=report;
        Privacy315.safe(new AlertDialog.Builder(this).setTitle("Upload speed").setView(scroll).setPositiveButton("Done",null)
            .setNeutralButton("Activity",(d,i)->ReportView.show(u,"Backup progress",saved)).create());
    }
    private void timingRow(LinearLayout parent,String label,String value){
        boolean wide=!u.largeText()&&getResources().getConfiguration().screenWidthDp>=380;
        LinearLayout row=u.box(parent,wide);u.pad(row,0,3,0,3);
        TextView title=u.text(row,label,14,u.soft,420);
        TextView amount=u.text(row,value,14,u.ink,580);
        if(wide){
            u.weight(title);u.pad(title,0,0,7,0);
            amount.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        }
        row.setScreenReaderFocusable(true);
    }
    private void stat(int i,String value,String key){set(metrics[i],value);set(keys[i],key);}
    private void rowVisible(Button b,boolean visible){show((View)b.getParent(),visible);}
    private void hero(int art,String title,String sub,String note,long done,long total,String middle,String legend){
        int height=(art==ERROR||art==COMPLETE)?Math.min(dialHeight,px(140)):dialHeight;
        if(dial.getLayoutParams().height!=height){
            ViewGroup.LayoutParams size=dial.getLayoutParams();size.height=height;dial.setLayoutParams(size);
        }
        show(this.legend,art==BREAKDOWN&&total>0);
        show(dial,art!=START);
        dial.set(art,done,total,middle,legend);set(status,ReportView.brief(title));set(subtitle,ReportView.brief(sub));show(subtitle,!sub.isEmpty());
        String message=ReportView.brief(note);
        set(phase,message);show(phase,!message.isEmpty()&&!message.equals(ReportView.brief(sub)));
        set(activityTitle,ReportView.brief(title));
        String caption=ReportView.brief(!sub.isEmpty()?sub:message);
        set(activityNote,caption);show(activityNote,!caption.isEmpty());
    }
    private void queueView(boolean working,boolean scheduled,boolean running){
        long total=prefs.getLong(Backfill.TOTAL,0),done=prefs.getLong(Backfill.DISPLAY,0);
        long verified=prefs.getLong(Backfill.VERIFIED,0);
        report=Backfill.summary(prefs,working,scheduled);
        String speed="—",eta="";
        if(scheduled&&working){
            for(String line:Engine.status.split("\n")){
                int speedEnd=line.indexOf(" uploads/min");
                if(speedEnd>0){
                    speed=line.substring(0,speedEnd);
                    int est=line.indexOf('~');if(est>=0)eta=line.substring(est+1);
                }
            }
        }
        TransferMeter meter=scheduled&&working?Transfer.live:null;
        if(meter!=null)speed=meter.rate();
        stat(0,num(verified),"Saved");stat(1,num(Math.max(0,total-done)),"Remaining");stat(2,speed,"Per minute");
        String title=!scheduled?"Backup paused":working?"Backing up":"Waiting to back up";
        String desc=num(done)+" of "+num(total)+" checked";
        String note;
        if(!scheduled)note=running?"Android stopped the backup. Your place is saved.":prefs.getString(Backfill.NOTE,"Your place is saved.");
        else if(!working)note=prefs.getString(Backfill.WAIT,"Waiting for Android.");
        else note=Engine.status.startsWith("Reconnecting in ")||Engine.status.startsWith("Checking confirmations")?Engine.status:"";
        String percent=total>0?Math.min(100,Math.max(0,done*100/total))+"%":"—";
        hero(!scheduled?PAUSED:working?LIVE:WAIT,title,desc,note,done,total,percent,eta.isEmpty()?"checked":eta);
    }
    private void scanView(){
        report=Engine.status.isEmpty()?"Starting…":Engine.status;
        String first=report.split("\n")[0];long n=0,total=0;
        java.util.regex.Matcher part=java.util.regex.Pattern.compile("([0-9,]+) of ([0-9,]+)").matcher(first);
        if(part.find())try{
            n=Long.parseLong(part.group(1).replace(",",""));total=Long.parseLong(part.group(2).replace(",",""));
        }catch(NumberFormatException ignored){}
        String stage=first.contains("  ·  ")?first.substring(0,first.indexOf("  ·  ")):"";
        String title=stage.isEmpty()?"Checking…":stage;
        String detail=stage.isEmpty()?first:first.substring(first.indexOf("  ·  ")+5).trim();
        hero(SCAN,title,detail,"",n,total,total>0?Math.min(100,n*100/total)+"%":"…",total>0?"this step":"working");
    }
    private void available(Button button,boolean enabled){
        button.setEnabled(enabled);button.setAlpha(enabled?1f:.5f);
    }
    private void update(){
        if(!built||isDestroyed())return;
        boolean queue=Backfill.exists(prefs),working=Engine.running.get();
        boolean busy=queue||working||SystemClock.elapsedRealtime()<starting;
        // Job and report transitions come through preferences. Only active transfers have
        // transient in-memory updates requiring a clock. Paused/queued/idle states sleep.
        handler.removeCallbacks(tick);
        if(foreground&&(working||SystemClock.elapsedRealtime()<starting))handler.postDelayed(tick,850);
        boolean saved=prefs.contains("sealed");
        boolean same=saved&&email().equals(prefs.getString("account",""))&&password.length()==0;
        String scope=scope();
        boolean ready=same&&scope.equals(prefs.getString("ready",""));
        boolean approved=ready&&scope.equals(prefs.getString("approved",""));
        boolean enabled=prefs.getLong("auto",0)>0;
        boolean setup=same&&LabelSetup.offered(prefs)!=0;
        boolean awaiting=same&&!setup&&Match.sha(email()).equals(prefs.getString("missingCheckpoint",""));
        boolean plan=same&&!prefs.getString("last","").startsWith("Backfill finished")&&Backfill.ready(prefs,scope)&&!scope.equals(prefs.getString(PhoneWindow.FINISHED,""));
        boolean quick=same&&PhoneWindow.recent(prefs,scope,preferredFrom,System.currentTimeMillis())>0;
        boolean selected=mask()!=0;
        for(View v:controls){v.setEnabled(!busy);v.setAlpha(busy?.53f:1f);}
        if(enabled&&ArchiveWorker.inProgress&&!queue){
            automaticRow.setEnabled(true);automaticRow.setAlpha(1f);
            auto.setEnabled(true);auto.setAlpha(1f);
        }
        String id=prefs.getString(Backfill.TOKEN,"");
        boolean running=queue&&prefs.getBoolean(Backfill.RUN,false);
        boolean scheduled=running&&(working||Backfill.pending(this,id));
        show(lockNote,busy);show(stop,busy&&!queue);show(values,queue);
        show((View)pauseQueue.getParent(),queue);show(pauseQueue,scheduled);show(resumeQueue,queue&&!scheduled);show(cancelQueue,queue);
        resumeQueue.setEnabled(!working);resumeQueue.setAlpha(working?.54f:1);
        set(resumeQueue,working?"Finishing…":"Resume backup");
        show(links,!busy);show(connect,!busy&&(!saved||!selected));
        set(connect,selected?"Connect Gmail":"Choose what to back up");
        show(createLabels,!busy&&setup&&selected);
        boolean canUpload=!busy&&plan&&!awaiting&&!setup&&selected;
        boolean canCheck=!busy&&saved&&selected&&!awaiting;
        boolean quickOnly=canCheck&&quick&&!plan&&!setup;
        boolean test=canUpload&&approved;
        show(pilot,test);show(pilotHint,test);show(apply,canUpload);
        show(rangeHint,same&&from>preferredFrom&&(ready||queue||working));
        if(rangeHint.getVisibility()==View.VISIBLE)set(rangeHint,"Since "+formatDate(from));
        show(coverage,saved);
        set(apply,approved?"Back up now":"Continue backup");
        show(recent,quickOnly);show(full,!busy&&awaiting&&selected);
        show(recheckLabels,canCheck&&setup);
        show(preview,canCheck&&!plan&&!quickOnly&&!setup);show(quickActions,preview.getVisibility()==View.VISIBLE);
        show(checkAll,canUpload||quickOnly);set(checkAll,quickOnly?"Check full date range":"Check again");
        boolean extras=canUpload||quickOnly||queue;
        show(more.header,extras);
        if(!extras||queue!=optionsForQueue){more.setOpen(false);optionsForQueue=queue;}
        show(names,!allowed(READ_CONTACTS));show(forget,saved);show(auto,enabled||ready);
        available(indexRow,!busy&&same);available(restoreIndex,!busy&&same);
        available(checkPhone,!busy&&selected);available(checkRcs,!busy&&(mask()&2)!=0);
        available(filtersRow,!busy&&(mask()&3)!=0);
        available(frequency,!busy&&(enabled||ready));
        available(startTime,!busy&&(enabled||ready));
        rowVisible(startTime,AutoSchedule.hours(prefs)==AutoSchedule.DAILY);
        available(coverage,!busy&&same&&!awaiting&&!setup);
        show(autoSetup,!busy&&!enabled&&!ready);
        show(restoreIndex,!busy&&awaiting&&selected);
        timing.watch(this,foreground&&enabled,tick);
        show(clockCard,enabled);
        if(enabled){
            set(nextTime,timing.next(prefs));set(lastRun,AutoTiming.last(prefs));
            set(scheduleHint,"Next attempt  ·  "+nextTime.getText());
        }
        address.setEnabled(!busy&&!saved);
        password.setHint(saved?"Saved · enter to replace":"Google app password");
        set(accountHint,saved?"Connected. You can update your app password below.":
            "Use your Gmail address and a 16-character app password.");
        set(loginPreview,saved?"Update and check":"Connect and check");
        set(auto,enabled?"Turn off automatic backups":"Enable automatic backups");
        String schedule=ArchiveWorker.heading(prefs);
        value(frequency,AutoSchedule.label(prefs));
        value(startTime,AutoSchedule.timeLabel(this,prefs));
        if(schedule.equals("On"))schedule=AutoSchedule.label(prefs);
        set(autoInfo,enabled?schedule+"  ·  "+Engine.describeMask(ArchiveWorker.effective(prefs)):"Automatic backups are off");
        set(summary,enabled||ready?"":awaiting?"Scan Gmail or restore a saved index on Backup first.":"Check for new items on Backup first.");
        show(summary,!summary.getText().toString().isEmpty());
        show(autoReport,enabled);
        String count=Integer.bitCount(mask())+" selected";
        value(accountRow,saved?"Saved":"Connect");value(sourcesRow,count);value(homeRow,count);
        value(datesRow,preferredFrom==Match.FIRST?"All dates":Instant.ofEpochMilli(preferredFrom).atZone(ZoneId.systemDefault()).toLocalDate().toString());
        value(automaticRow,schedule);value(homeSchedule,schedule);
        value(filtersRow,Profiles316.description(this));
        String last=prefs.getString("last","");report=last;
        if(approved&&!report.equals(prefs.getString("summary","")))report+="\n\n"+prefs.getString("summary","");
        boolean hasHistory=Interruptions.available(prefs);
        show(panel,busy||!last.isEmpty()||hasHistory);
        show(interruptions,hasHistory);show(detailsButton,busy||!last.isEmpty());
        set(detailsButton,queue&&working?"Upload speed":"View activity");
        show(detailsHome,saved||busy||!last.isEmpty()||hasHistory);
        rowVisible(homeRow,!busy&&!saved&&selected);rowVisible(homeSchedule,saved&&!busy&&!plan&&!awaiting&&!setup);
        show(scheduleHint,enabled&&saved&&!busy&&!plan&&!awaiting&&!setup);
        steps.show(!busy&&(!saved||!selected||setup||awaiting||plan||!ready&&last.isEmpty())?(!saved||!selected?0:plan?2:1):-1);
        String first=last.isEmpty()?"":last.split("\n")[0];
        String key=prefs.getString("account","")+"|"+prefs.getString("ready","")+"|"+prefs.getLong("until",0)+"|"+last;
        if(!key.equals(reviewKey)){
            snapshot=null;reviewKey=null;
            if(page==REVIEW||(page==HOME&&ready&&!busy)){reviewKey=key;loadPreview();}
        }
        StatusResult result=new StatusResult(prefs,ready,snapshot);
        boolean inspect=ready&&!awaiting&&!setup&&result.exceptions();
        show(attention,!busy&&inspect);
        show(held,inspect);
        if(inspect){set(attention,plan&&result.skipped>0?num(result.skipped)+" skipped":result.link());set(held,result.link());}
        String notice=result.details();
        show(reviewHint,!notice.isEmpty());set(reviewHint,ReportView.plain(notice));
        reviewHint.setTextColor(result.exceptions()?u.day(0xff95500a,u.amber):u.soft);
        for(TextView t:keys)t.setTextColor(u.soft);
        if(queue)queueView(working,scheduled,running);
        else if(busy)scanView();
        else if(!selected)hero(START,"Choose what to save","Select messages or call history.","",0,0,"","Choose sources");
        else if(!saved)hero(START,"Back up to Gmail","Connect, review, then back up.",last.isEmpty()?"":first,0,0,"","Connect Gmail");
        else if(setup)hero(START,"Gmail labels needed","Make "+LabelSetup.names(LabelSetup.offered(prefs))+" visible in IMAP.",
            "Starting fresh? You can create the missing labels here.",0,0,"","Set up Gmail labels");
        else if(awaiting)hero(START,"Check Gmail first","This finds existing backups so you can skip duplicates. Nothing uploads until you approve.",
            last.contains("Tap Scan Gmail")?"":first,0,0,"","Check Gmail first");
        else if(plan){
            long n=prefs.getLong("proposed",0);
            String hint=last.equals(prefs.getString("summary",""))?"":first;
            String title=approved?"Ready to back up":"Ready to continue";
            if(snapshot!=null&&snapshot.complete&&!snapshot.stale&&!snapshot.local&&snapshot.sums[1]==n){
                long[] v=snapshot.sums;long total=v[0]+v[1]+v[2]+v[3];dial.breakdown(v);

                String date=Instant.ofEpochMilli(snapshot.when).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy",Locale.US));
                hero(BREAKDOWN,title,"Checked "+date,hint,0,total,num(n),"to save");
            }else hero(READY,title,"Up to "+num(n)+" items",hint,0,0,"","Ready");
        }else if(result.finished){
            String summary=result.typed?result.confirmed():result.legacySummary;
            String note=result.typed?result.summary():result.legacyNote;
            if(note.isEmpty()&&result.when>0)note=formatTime(result.when);
            hero(result.exceptions()?ERROR:COMPLETE,"Backup finished",summary,note,0,0,"","Last backup");
        }else if(ready&&prefs.getLong("proposed",-1)==0&&last.startsWith("Preview  ·  ")){
            if(result.exceptions())hero(ERROR,"Check finished",result.summary(),
                "No new items are ready to upload.",0,0,"","Last check");
            else if(result.historical>0)hero(READY,"No new items",num(result.historical)+" older "+
                (result.historical==1?"match uses":"matches use")+" the time only.",
                "Use Details to compare by date.",0,0,"","Last check");
            else hero(READY,"You’re up to date","No new items to back up.","",0,0,"","Last check");
        }else hero(READY,"Check your backup",first.isEmpty()?"Find items missing from Gmail.":first,"",0,0,"","Ready to preview");

    }

    private String formatTime(long time){
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, h:mm a"));
    }
    private String formatDate(long time){
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy"));
    }
    private void chooseDate(){
        new AlertDialog.Builder(this).setTitle("Back up from").setItems(new String[]{"All dates","Last 30 days","Last 6 months","Choose a date…"},(d,i)->{
            LocalDate now=LocalDate.now();
            if(i==0)from=Match.FIRST;
            else if(i==3){
                DatePickerDialog dp=new DatePickerDialog(this,(v,y,m,day)->{
                    from=LocalDate.of(y,m+1,day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();preferredFrom=from;saveSelection();update();
                },now.getYear(),now.getMonthValue()-1,now.getDayOfMonth());
                dp.getDatePicker().setMaxDate(System.currentTimeMillis());dp.getDatePicker().setMinDate(Match.FIRST);dp.show();
            }else from=(i==1?now.minusDays(30):now.minusMonths(6)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            preferredFrom=from;saveSelection();update();
        }).show();
    }
    private void note(String s){Toast.makeText(this,ReportView.plain(s),Toast.LENGTH_LONG).show();}
    private void setupLabels(){
        int labels=LabelSetup.offered(prefs);
        if(labels==0)return;
        String grant=LabelSetup.binding(prefs,labels);
        String account=email();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Create "+LabelSetup.names(labels)+"?")
            .setMessage(account+"\n\nOnly create these labels if you’re starting a new archive. For an existing backup, show its labels in IMAP instead.\n\nWe’ll check Gmail again. No messages will be uploaded.")
            .setNegativeButton("Cancel",null).setPositiveButton("Create and check",(d,i)->{
                if(Engine.running.get()||!account.equals(email())||!account.equals(prefs.getString("account",""))||
                        password.length()!=0||labels!=LabelSetup.offered(prefs)||!grant.equals(LabelSetup.binding(prefs,labels))||
                        mask()!=prefs.getInt("mask",0)||((mask()&3)!=0&&!allowed(READ_SMS))||
                        ((mask()&4)!=0&&!allowed(READ_CALL_LOG))){
                    note("Account, access or sources changed. Check for new items again.");return;
                }
                launchCheck(Engine.PREVIEW,preferredFrom,grant);
            }).create();
        Privacy315.safe(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
    private void fullScan(){
        Privacy315.safe(new AlertDialog.Builder(this).setTitle("Scan Gmail?")
            .setMessage(email()+"\n\nTurn off IMAP folder size limits in Gmail first. We’ll check headers in All Mail, Spam and Trash, including unrelated mail. You can stop and resume. Nothing uploads yet.")
            .setNegativeButton("Cancel",null).setPositiveButton("Start scan",(d,i)->begin(Engine.FULL)).create());
    }
    private void begin(String mode){
        begin(mode,Engine.PREVIEW.equals(mode)||Engine.FULL.equals(mode)?preferredFrom:from);
    }
    private void begin(String mode,long desiredFrom){
        if(mode.equals(Engine.FILTER)&&(mask()&3)==0){note("Select texts or media to test filters.");return;}
        if(mask()==0){note("Choose at least one phone source.");return;}
        if(Engine.running.get()||Backfill.exists(prefs)!=mode.equals("resume"))return;
        if(mode.equals(Engine.PREVIEW)||mode.equals(Engine.FULL)){
            String secret=password.getText().toString().replaceAll("\\s","");
            if(!email().matches("[a-z0-9._+%-]+@[a-z0-9.-]+\\.[a-z]{2,}")){address.setError("Enter your Gmail address");return;}
            if((!secret.isEmpty()||!prefs.contains("sealed"))&&!secret.matches("[a-zA-Z0-9]{16}")){
                password.setError("Use the 16 characters from Google App Passwords");return;
            }
        }
        List<String> needed=new ArrayList<>();
        if((mask()&3)!=0&&!allowed(READ_SMS))needed.add(READ_SMS);
        if(!mode.equals(Engine.FILTER)&&(mask()&4)!=0&&!allowed(READ_CALL_LOG))needed.add(READ_CALL_LOG);
        if(Build.VERSION.SDK_INT>=33&&!allowed(POST_NOTIFICATIONS)&&!prefs.getBoolean("asked",false)){
            prefs.edit().putBoolean("asked",true).apply();needed.add(POST_NOTIFICATIONS);
        }
        if(!needed.isEmpty()){
            pending=mode;pendingStart=desiredFrom;requestPermissions(needed.toArray(new String[0]),71);return;
        }
        if(mode.equals(Engine.FULL) && (password.length()!=0 || !email().equals(prefs.getString("account","")) ||
            !Match.sha(email()).equals(prefs.getString("missingCheckpoint","")))){note("Check for new items first.");return;}
        if(mode.equals(Engine.PREVIEW)||mode.equals(Engine.FULL)){
            String account=email(),secret=password.getText().toString().replaceAll("\\s","");
            if(!secret.isEmpty()||!prefs.contains("sealed")){
                try{
                    Vault.save(this,account,secret);
                    password.setText("");ArchiveWorker.set(this,false,0);
                }catch(Exception e){note("Could not store the app password. Check your Android screen lock.");return;}
            }
        }
        if(mode.equals(Engine.APPLY)||mode.equals("resume")){
            if(!startScope.equals(scope())||password.length()!=0||!email().equals(prefs.getString("account",""))){
                note("Your selection changed. Check for new items again.");return;
            }
            String error=Backfill.start(this,startScope,mode.equals("resume")?resumeId:null,unmetered);
            if(!error.isEmpty())note(error);
            go(HOME);return;
        }
        if(mode.equals(Engine.PILOT)){
            if(!scope().equals(prefs.getString("approved",""))||password.length()!=0){
                note("Check for new items before uploading.");return;
            }
        }
        // The scope's active lower bound must survive a restart while a recent preview
        // awaits approval. A regular preview always starts at the user's preferred date.
        launchCheck(mode,desiredFrom,null);
    }
    private void launchCheck(String mode,long desiredFrom,String labelGrant){
        from=desiredFrom;
        prefs.edit().putInt("mask",mask()).putLong("from",from).putLong(START_PREF,preferredFrom).apply();
        Engine.status="Starting…";starting=SystemClock.elapsedRealtime()+900;go(HOME);
        Intent service=new Intent(this,ArchiveService.class).setAction(mode);
        if(labelGrant!=null)service.putExtra(LabelSetup.EXTRA,labelGrant);
        try{startForegroundService(service);}
        catch(RuntimeException e){prefs.edit().putString("last","Android blocked foreground work. Check app permissions.").apply();}
        update();
    }
    @Override public void onRequestPermissionsResult(int id,String[] perms,int[] results){
        super.onRequestPermissionsResult(id,perms,results);
        if(id!=71||pending.isEmpty())return;
        String mode=pending;pending="";
        if(((mask()&3)!=0&&!allowed(READ_SMS))||(!mode.equals(Engine.FILTER)&&(mask()&4)!=0&&!allowed(READ_CALL_LOG))){
            new AlertDialog.Builder(this).setTitle("Permission needed")
                .setMessage(((mask()&3)!=0&&!allowed(READ_SMS)?"Android blocked texts and MMS. ":"")+
                  (!mode.equals(Engine.FILTER)&&(mask()&4)!=0&&!allowed(READ_CALL_LOG)?"Call history is unavailable. ":"")+
                  (Backfill.exists(prefs)?"The queue is safe. Restore access to resume.":"Allow access in App info or choose other sources."))
                .setPositiveButton("App info",(d,i)->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))))
                .setNeutralButton(Backfill.exists(prefs)?null:"Choose sources",(d,i)->go(SOURCES))
                .setNegativeButton("Close",null).show();
        }else begin(mode,pendingStart);
    }
    private void recent(){
        long low=PhoneWindow.recent(prefs,scope(),preferredFrom,System.currentTimeMillis());
        if(low<=0)return;
        String date=Instant.ofEpochMilli(low).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm a"));
        new AlertDialog.Builder(this).setTitle("Check recent items?")
            .setMessage("Check from "+date+". This includes two days of overlap and keeps your usual date range.")
            .setNegativeButton("Cancel",null).setPositiveButton("Check",(d,i)->begin(Engine.PREVIEW,low)).show();
    }
    private void cancelBackfill(){
        String id=prefs.getString(Backfill.TOKEN,"");
        new AlertDialog.Builder(this).setTitle("Cancel backup?")
            .setMessage("Your place in this backup will be lost. Saved messages stay in Gmail. Pause instead to keep your place.")
            .setNegativeButton("Keep backup",null).setPositiveButton("Cancel backup",(d,i)->{Backfill.stop(this,id,true);update();}).show();
    }
    private void confirm(String mode){
        boolean large=mode.equals(Engine.APPLY);
        long n=prefs.getLong("proposed",0);if(!large)n=Math.min(n,10);
        String selection=scope();
        CheckBox wifi=new CheckBox(this);wifi.setText(sms.backup.plus.R.string.unmetered_only);wifi.setChecked(true);
        String end=Instant.ofEpochMilli(prefs.getLong("until",0)).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm a"));
        String dates=from==Match.FIRST?"Through "+end:formatDate(from)+" – "+end;
        String msg=email()+"\n"+Engine.describeMask(mask())+"\n"+dates+
            "\n\nOnly missing items will be saved. Messages and files will be readable in Gmail. Pause other backup apps.";
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Back up "+(n==1?"1 item":"up to "+num(n)+" items")+"?").setMessage(msg);
        if(large)dialog.setView(wifi);
        Privacy315.safe(dialog.setNegativeButton("Cancel",null).setPositiveButton(large?"Back up":"Save to Gmail",(d,i)->{
            startScope=selection;unmetered=wifi.isChecked();begin(mode);
        }).create());
    }
    private void chooseFrequency(){
        int current=AutoSchedule.index(AutoSchedule.hours(prefs));
        new AlertDialog.Builder(this).setTitle("Backup frequency")
            .setSingleChoiceItems(AutoSchedule.LABELS,current,(dialog,which)->{
                AutoSchedule.change(this,AutoSchedule.VALUES[which]);
                dialog.dismiss();update();
            }).setNegativeButton("Cancel",null).show();
    }
    private void chooseTime(){
        int minute=AutoSchedule.minute(prefs);
        new TimePickerDialog(this,(view,h,m)->{
            AutoSchedule.changeTime(this,h*60+m);update();
        },minute/60,minute%60,android.text.format.DateFormat.is24HourFormat(this)).show();
    }
    private void schedule(){
        if(prefs.getLong("auto",0)>0){ArchiveWorker.set(this,false,0);update();return;}
        if(!scope().equals(prefs.getString("ready",""))){note("Check for new items first.");return;}
        String selection=scope(),login=Backfill.login(prefs);
        int sources=mask(),hours=AutoSchedule.hours(prefs),time=AutoSchedule.minute(prefs);
        String when=AutoSchedule.label(prefs)+(hours==AutoSchedule.DAILY?" at "+AutoSchedule.timeLabel(this,prefs):"");
        Privacy315.safe(new AlertDialog.Builder(this).setTitle("Turn on automatic backups?")
            .setMessage(email()+"\n"+when+"  ·  "+Engine.describeMask(sources)+
                "\n\nOnly new items from now on. Your filters apply. "+(hours==AutoSchedule.HOURLY?
                "Up to 100 items per run.":hours==AutoSchedule.DAILY?
                "Up to 1,000 items per batch. More batches run automatically.":"Larger backups continue in batches of 100.")+" Pause other backup apps.")
            .setNegativeButton("Cancel",null).setPositiveButton("Enable",(d,i)->{
                if(!selection.equals(scope())||!selection.equals(prefs.getString("ready",""))||
                    !login.equals(Backfill.login(prefs))||!email().equals(prefs.getString("account",""))||
                    sources!=mask()||hours!=AutoSchedule.hours(prefs)||time!=AutoSchedule.minute(prefs)||Backfill.exists(prefs)||Engine.running.get()){
                    note("Your selection changed. Check your settings again.");return;
                }
                ArchiveWorker.set(this,true,sources);update();
            }).create());
    }
    void clearPhotos(String account){
        reader.execute(()->{
            boolean ok=PreviewCache.clear(getApplicationContext(),account);
            runOnUiThread(()->{if(!isDestroyed())note(ok?"Preview cache cleared.":"Some previews could not be removed.");});
        });
    }
    private void health(){
        String account=prefs.getString("account",""),login=Backfill.login(prefs);
        if(account.isEmpty()||!prefs.contains("sealed")){note("Connect Gmail first.");return;}
        reader.execute(()->{
            String result;
            try{result=Audit317.summary(getApplicationContext(),account);}
            catch(RuntimeException e){result="The local index is busy or unavailable. Try again when the backup pauses.";}
            String text=result;
            runOnUiThread(()->{
                if(!foreground||isDestroyed()||isFinishing()||page!=REVIEW||
                    !account.equals(prefs.getString("account",""))||!login.equals(Backfill.login(prefs)))return;
                Privacy315.safe(new AlertDialog.Builder(this).setTitle("Backup health").setMessage(text)
                    .setPositiveButton("Done",null).create());
            });
        });
    }
    private void forget(){
        if(!Privacy315.canDisconnect(this)){note("Finish the backup and any scans before disconnecting.");return;}
        Privacy315.safe(new AlertDialog.Builder(this).setTitle("Disconnect Gmail?")
            .setMessage("Removes the app password from this phone, stops automatic backups and clears photo previews. Gmail, the index, saved conversations and filters stay. To erase this phone’s app data, use Advanced tools.")
            .setNegativeButton("Cancel",null).setPositiveButton("Disconnect",(d,i)->{
                if(!Privacy315.canDisconnect(this)){note("Your backup is still saved. Finish it before disconnecting.");return;}
                try{ArchiveWorker.set(this,false,0);String account=prefs.getString("account","");Vault.forget(this);reader.execute(()->PreviewCache.clear(getApplicationContext(),account));
                    from=preferredFrom;address.setText("");password.setText("");update();}
                catch(Exception e){note("Could not remove the key. Revoke the password at Google.");}
            }).create());
    }
    private void details(){
        if(!foreground||Engine.running.get()||Backfill.exists(prefs)||
                !scope().equals(prefs.getString("ready",""))||password.length()!=0||
                !email().equals(prefs.getString("account","")))return;
        StatusResult result=new StatusResult(prefs,true,snapshot);
        if(!result.exceptions()){update();return;}
        StatusDetails.show(u,reader,result,()->coverage.performClick(),()->{
            if(foreground&&scope().equals(prefs.getString("ready",""))&&password.length()==0)begin(Engine.PREVIEW);
        });
    }
    private static final String TIP_URL="https://ko-fi.com/chewjw",TIP_TITLE="Buy me a coffee";
    private static final String[] topics={"Connect Gmail","Find old messages","Resume a backup","Understand skipped items","Manage privacy",TIP_TITLE};
    private void help(){
        new AlertDialog.Builder(this).setTitle("Help").setItems(topics,(d,i)->helpTopic(i))
            .setNeutralButton("Diagnostics",(d,i)->diagnostics()).setNegativeButton("Close",null).show();
    }
    private void diagnostics(){
        new AlertDialog.Builder(this).setTitle("Diagnostics")
            .setItems(new String[]{"RCS diagnostics","Backup health","Diagnostic report"},(d,i)->{
                if(i==0)startActivity(new Intent(this,RcsActivity.class));
                else if(i==1)health();else Privacy315.diagnostics(this);
            }).setNegativeButton("Close",null).show();
    }
    private void appPasswords(){
        try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://myaccount.google.com/apppasswords")));}
        catch(ActivityNotFoundException noBrowser){note("Open myaccount.google.com/apppasswords in your browser.");}
    }
    private void helpTopic(int which){
        if(TIP_TITLE.equals(topics[which])){
            AlertDialog prompt=new AlertDialog.Builder(this).setTitle(topics[which])
                .setMessage("SMS Archive is free. If you’d like to leave a tip, open Ko-fi in your browser.\n\n"+TIP_URL)
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Open Ko-fi",(d,i)->{
                    try{
                        startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(TIP_URL))
                            .addCategory(Intent.CATEGORY_BROWSABLE));
                    }catch(ActivityNotFoundException|SecurityException unavailable){
                        note("Open "+TIP_URL+" in your browser.");
                    }
                }).create();
            Privacy315.safe(prompt);
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
            return;
        }
        String[] answers={
            "1. Turn on 2-Step Verification in Google.\n2. Create an app password for SMS Archive.\n3. Enter its 16 characters in Gmail account.\n\nGoogle must offer app passwords for your account.",
            "Open Browse and tap Scan Gmail to build your conversation list. You can back up without this scan. Use All years to narrow the dates. For coverage counts, open Backup → Details → By year.",
            "On Backup, tap Resume backup. If you stopped a check, tap Check for new items. Completed Gmail pages are saved.",
            "Tap the unconfirmed count on Backup to see the affected items and what to do next. For exclusions, open Details → Backup checks → Skipped by filters.",
            "Your app password gives broad access to Gmail. It’s encrypted on this phone. Messages and files you back up are readable in Gmail. Disconnect to remove the password."
        };
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(topics[which]).setMessage(answers[which]).setPositiveButton("Done",null);
        if(which==0){
            b.setNeutralButton("App passwords",(d,i)->appPasswords());
            b.setNegativeButton("IMAP setup",(d,i)->new AlertDialog.Builder(this).setTitle("Gmail folders")
                .setMessage("In Gmail on the web, open Settings → See all settings. Under Forwarding and POP/IMAP, remove folder size limits. Under Labels, show All Mail, Spam, Trash and your archive labels in IMAP.\n\nUse SMS for texts and media, and Call log for calls. Empty labels are fine. For a new archive, connect first and choose Set up Gmail labels if prompted.")
                .setPositiveButton("Done",null).show());
        }
        b.show();
    }
}
