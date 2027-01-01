// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import java.util.concurrent.*;
import com.sun.mail.imap.protocol.FetchResponse;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static sms.backup.plus.service.ArchiveUi.num;
import static sms.backup.plus.service.History.*;

/** Private, cancellable archive readers. Global searches display only published IDs. */
public class HistoryActivity extends LocalScreen {
    private String email,login,person,mode,name,term="";
    private int year,selected=PHOTO,chartYear;
    private Direction direction=Direction.ALL;
    // A stalled IMAP read must never hold up a local frame.
    final ExecutorService frames=Executors.newSingleThreadExecutor();
    final ExecutorService primary=Executors.newSingleThreadExecutor();
    final ExecutorService secondary=Executors.newSingleThreadExecutor();
    final GalleryPreviews.Memory recent=new GalleryPreviews.Memory();
    final ExecutorService checks=Executors.newSingleThreadExecutor();
    RecyclerView gallery;
    private GridLayoutManager grid;
    private MediaFeed feed;
    private long anchor=-1;
    private int inset;
    private boolean manualPreviews,attempted;
    @Override protected void mount(){
        if(!"media".equals(getIntent().getStringExtra("mode"))){super.mount();return;}
        // Keep filters in reach. On small screens the header itself can scroll.
        scroll.setOnApplyWindowInsetsListener(null);scroll.setFillViewport(false);
        ui.pad(root,18,4,18,4);
        LinearLayout shell=ui.box(null,false);ui.insets(shell);shell.setBackgroundColor(WHITE);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        gallery=new RecyclerView(this);
        gallery.setBackgroundColor(WHITE);gallery.setItemAnimator(null);
        gallery.setClipToPadding(false);ui.pad(gallery,15,0,15,12);
        gallery.setVerticalScrollBarEnabled(true);
        shell.addView(gallery,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(shell);
    }
    @Override protected ScrollView makeScroll(){
        if(!"media".equals(getIntent().getStringExtra("mode")))return super.makeScroll();
        return new ScrollView(this){
            @Override protected void onMeasure(int w,int h){
                if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED)
                    h=MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(h)*3/5,MeasureSpec.AT_MOST);
                super.onMeasure(w,h);
            }
        };
    }
    private volatile int ticket;
    private volatile boolean active;
    private SharedPreferences prefs;
    private Catalog catalog;
    private History h;
    private SavedText offline;
    private ZoneId zone;
    private volatile LetterReader reader;
    private LinearLayout content;
    private TextView feedback;
    private AlertDialog popup;
    private boolean local,returnToSearch,submitted;
    // Matching IDs exist only for this screen, scoped to one connection.
    private static final class SearchPage {
        final List<String> hits=new ArrayList<>();
        HistoryMail mail;
        long[] ids;
        int end;
    }
    private SearchPage stream;
    private final SharedPreferences.OnSharedPreferenceChangeListener change=(p,k)->{if(!same()){cancel();recent.evictAll();root.removeAllViews();finish();}};
    private boolean same(){
        return email!=null&&!email.isEmpty()&&email.equals(prefs.getString("account",""))&&prefs.contains("sealed")&&login.equals(Backfill.login(prefs));
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=Vault.prefs(this);email=prefs.getString("account","");login=Backfill.login(prefs);
        if(!same()||!Match.sha(email).equals(getIntent().getStringExtra("scope"))){finish();return;}
        mode=getIntent().getStringExtra("mode");person=getIntent().getStringExtra("key");
        name=getIntent().getStringExtra("title");year=getIntent().getIntExtra("year",0);
        // A task restored across an update can reference a retired screen.
        if(person==null||name==null||!("stats".equals(mode)||"search".equals(mode)||"media".equals(mode))){
            finish();return;
        }
        if(state!=null&&mode.equals("media")){
            for(Direction d:Direction.values())if(d.name().equals(state.getString("media.direction")))direction=d;
            int type=state.getInt("media.type",PHOTO);
            if(type==PHOTO||type==VIDEO||type==AUDIO||type==TEXT||type==FILE)selected=type;
        }
        protectMessages(mode.equals("media"));
        if(mode.equals("search")&&person.isEmpty()){
            BrowseSearch query=BrowseSearch.take(getIntent().getStringExtra("searchTicket"),GroupWorker.session(prefs),year);
            if(query!=null){term=query.text;local=query.local;submitted=true;}
        }
        prefs.registerOnSharedPreferenceChangeListener(change);
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if("media".equals(mode)){
            state.putString("media.direction",direction.name());
            state.putInt("media.type",selected);
        }
    }
    @Override protected void onResume(){
        super.onResume();if(isFinishing()||!same())return;
        active=true;
        if(returnToSearch){returnToSearch=false;return;}
        reload();
    }
    @Override protected void onPause(){remember();active=false;cancel();recent.evictAll();dismiss();super.onPause();}
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW)recent.evictAll();
    }
    @Override protected void onDestroy(){
        active=false;cancel();recent.evictAll();dismiss();prefs.unregisterOnSharedPreferenceChangeListener(change);
        loader.execute(()->{if(h!=null)h.close();if(catalog!=null)catalog.close();});
        checks.shutdownNow();frames.shutdownNow();primary.shutdownNow();secondary.shutdownNow();loader.shutdown();super.onDestroy();
    }
    private void dismiss(){if(popup!=null)popup.dismiss();popup=null;}
    private void cancel(){
        stream=null;ticket++;LetterReader old=reader;reader=null;if(old!=null)old.close();
        if(feed!=null){feed.close();feed=null;gallery.setAdapter(null);}
    }
    boolean alive(int id){return id==ticket&&active&&same()&&!Thread.currentThread().isInterrupted();}
    private void guard(int id)throws Match.Stop{if(!alive(id))throw new Match.Stop("Stopped.");}
    void post(int id,Runnable task){runOnUiThread(()->{if(alive(id)&&!isFinishing())task.run();});}
    private interface Work {void run(int id)throws Exception;}
    private void start(Work task){start(false,task);}
    private void start(boolean page,Work task){
        if(page&&reader!=null)ticket++;
        else{cancel();reader=new LetterReader(getApplicationContext(),email);}
        int id=ticket;
        loader.execute(()->{
            try{guard(id);task.run(id);}
            catch(Exception e){
                post(id,()->{
                    String msg=e instanceof Match.Stop?e.getMessage():"Couldn’t load this view. Check the connection and try again.";
                    feedback.setVisibility(View.VISIBLE);feedback.setText(msg);
                    if(mode.equals("media")){
                        content.removeAllViews();
                        action(content,"Back to saved results",false,this::reload);
                    }else if(mode.equals("search"))content.removeAllViews();
                });
            }
        });
    }
    private void busy(String text){
        content.removeAllViews();feedback.setVisibility(View.VISIBLE);feedback.setText(text);
        action(content,"Stop",false,()->{cancel();content.removeAllViews();feedback.setText(getString(sms.backup.plus.R.string.ui_sync_button_label_canceling));reload();});
    }
    private void ready(){
        feedback.setVisibility(View.GONE);content.removeAllViews();
    }
    private void reload(){
        if(!active||!same())return;
        protectMessages(mode.equals("media"));
        root.removeAllViews();scroll.scrollTo(0,0);
        String heading=mode.equals("stats")?"Conversation stats":mode.equals("media")?"Media & texts":"Search messages";
        ui.subhead(root,heading,this::finish);
        String range=mode.equals("stats")?"All years":ConversationActivity.period(year);
        TextView sub=label(root,name+"  ·  "+range,15,MUTED,false);
        if(gallery!=null){sub.setMaxLines(1);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);}
        LinearLayout controls=ui.box(root,false);
        feedback=label(root,"Opening history…",15,MUTED,false);
        content=ui.box(root,false);
        start(id->{
            if(catalog==null){catalog=new Catalog(getApplicationContext(),email);h=new History(catalog);offline=new SavedText(h);}
            if(catalog.number("active")==0)throw new Match.Stop("Open By year to finish setting up your archive.");
            h.prepare(n->{if(!alive(id))throw new IllegalStateException();});
            try{zone=ZoneId.of(catalog.value("zone"));}catch(Exception e){zone=ZoneId.systemDefault();}
            if(mode.equals("stats")){
                PeopleStats stats=PeopleStats.load(h,person,zone);post(id,()->stats(stats));
            }else if(mode.equals("media"))post(id,()->filters(controls));
            else post(id,()->search(controls));
        });
    }
    String stamp(long ms,boolean time){
        if(ms<=0)return "Undated";
        return (time?WHEN:DateTimeFormatter.ofPattern("MMM d, yyyy",Locale.US)).format(Instant.ofEpochMilli(ms).atZone(zone));
    }
    void jump(String id){
        if(!active||!same())return;
        returnToSearch=mode.equals("search");
        startActivity(new Intent(this,ConversationActivity.class).putExtra("scope",Match.sha(email)).putExtra("anchor",id));
    }
    private void day(long epoch){
        start(id->{String target=h.jump(person,epoch);post(id,()->{if(!target.isEmpty())jump(target);});});
    }
    private void dialog(AlertDialog.Builder b){
        dismiss();popup=b.create();if((getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0)ConversationActivity.secure(popup);popup.show();
    }
    private EditText input(String hint){
        EditText e=new EditText(this);e.setHint(hint);e.setTextSize(16);e.setTextColor(NAVY);e.setHintTextColor(MUTED);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        e.setBackground(bg(CANVAS,12));e.setSingleLine();e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);ui.pad(e,13,12,12,12);return e;
    }
    private void fact(String title,String value){
        LinearLayout line=ui.box(content,true);ui.pad(line,0,8,0,8);
        TextView text=ui.text(line,title,15,MUTED,460);ui.weight(text);
        TextView figure=ui.text(line,value,16,NAVY,580);figure.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
    }
    private void stats(PeopleStats s){
        ready();
        LinearLayout top=ui.box(content,false);top.setBackground(bg(CANVAS,17));ui.pad(top,16,16,16,16);
        ui.text(top,num(s.total)+" messages",25,NAVY,620);
        String from=stamp(s.first,false),to=stamp(s.last,false);
        ui.space(top,5);ui.text(top,from.equals(to)?from:from+"  –  "+to,14,MUTED,450);
        LinearLayout strip=ui.box(top,true);ui.space(top,7);
        strip.setWeightSum(Math.max(1,s.total));ui.pad(strip,0,14,0,0);
        int[] values={s.sent,s.received,s.total-s.sent-s.received},colors={TEAL,ui.green,ui.grey};
        for(int j=0;j<3;j++)if(values[j]>0){
            View bar=new View(this);bar.setBackgroundColor(colors[j]);strip.addView(bar,new LinearLayout.LayoutParams(0,px(8),values[j]));
        }
        ui.text(top,num(s.sent)+" sent   ·   "+num(s.received)+" received",15,NAVY,530);
        if(values[2]>0)ui.text(top,num(values[2])+" direction unknown",14,MUTED,430);
        ui.section(content,"Activity");
        LinearLayout chart=ui.box(content,false);chart(s,chart);
        ui.space(content,10);ui.line(content);
        fact("Days in touch",num(s.days));fact("Longest streak",num(s.streak)+(s.streak==1?" day":" days"));
        if(s.peak>0)ui.row(content,"Busiest day  ·  "+stamp(s.peak,false)+"  ("+num(s.peakCount)+")","calendar",()->day(s.peak));
        fact("Average reply time",s.replyTime());
        label(content,"Both directions, counting replies within 24 hours.",13,MUTED,false);
        ui.section(content,"Messages and files");
        fact("SMS",num(s.sms));fact("MMS",num(s.mms));if(s.rcs>0)fact("RCS",num(s.rcs));
        fact("Photos",num(s.photos));fact("Videos",num(s.videos));
        if(s.unknown>0)label(content,num(s.unknown)+(s.unknown==1?" message needs a media check.":" messages still need a media check."),14,MUTED,false);
        ui.row(content,"Browse media","photo",()->startActivity(new Intent(this,HistoryActivity.class).putExtra("scope",Match.sha(email))
            .putExtra("key",person).putExtra("title",name).putExtra("mode","media")));
        if(s.legacy>0)label(content,num(s.legacy)+(s.legacy==1?" older message may be a group reply.":" older messages may include group replies."),14,MUTED,false);
        if(person.matches("d/\\+?[0-9]{7,15}")){
            ui.section(content,"Numbers in this view");label(content,person.substring(2),16,NAVY,true);
            for(String other:s.linked)ui.row(content,other+"   ·   Unlink","x",()->dialog(new AlertDialog.Builder(this)
                .setTitle("Separate this number?").setMessage(other).setNegativeButton("Cancel",null)
                .setPositiveButton("Unlink",(d,i)->link(other,false))));
            ui.row(content,"Link another number","contact",()->{
                EditText number=input("Other archived number");number.setInputType(InputType.TYPE_CLASS_PHONE);
                dialog(new AlertDialog.Builder(this).setTitle("Link to "+name+"?").setMessage("Combines direct conversations on this phone. You can unlink them later.")
                    .setView(number).setNegativeButton("Cancel",null).setPositiveButton("Link",(d,i)->link(number.getText().toString(),true)));
            });
        }
    }
    private void link(String number,boolean add){
        start(id->{
            try{h.link(person,number,add);}
            catch(IllegalArgumentException e){post(id,()->note("Choose a different saved number that isn’t already linked."));return;}
            post(id,()->{setResult(RESULT_OK);reload();});
        });
    }
    private void chart(PeopleStats s,LinearLayout box){
        box.removeAllViews();
        if(chartYear!=0)ui.row(box,chartYear+"   ·   All years","back",()->{chartYear=0;chart(s,box);});
        Map<Integer,Integer> data=chartYear==0?s.years.descendingMap():s.months.subMap(chartYear*100+1,true,chartYear*100+12,true);
        if(data.isEmpty())return;
        int max=Collections.max(data.values());
        for(Map.Entry<Integer,Integer> e:data.entrySet()){
            int key=e.getKey(),n=e.getValue();
            boolean monthly=key>9999;
            String caption=monthly?Month.of(key%100).getDisplayName(java.time.format.TextStyle.SHORT,Locale.US):""+key;
            LinearLayout row=ui.box(box,true);row.setMinimumHeight(px(46));row.setBackground(ui.touch(Color.TRANSPARENT,8));
            row.setContentDescription(caption+", "+num(n)+" messages");row.setFocusable(true);
            ui.text(row,caption,15,NAVY,550).setLayoutParams(new LinearLayout.LayoutParams(px(52),-2));
            LinearLayout line=ui.box(row,true);ui.weight(line);line.setWeightSum(max);line.setBackground(bg(CANVAS,8));
            View bar=new View(this);bar.setBackground(bg(TEAL,8));line.addView(bar,new LinearLayout.LayoutParams(0,px(11),n));
            TextView count=ui.text(row,num(n),15,MUTED,530);count.setGravity(Gravity.END);count.setLayoutParams(new LinearLayout.LayoutParams(px(77),-2));
            row.setOnClickListener(v->{
                if(monthly)day(LocalDate.of(key/100,key%100,1).atStartOfDay(zone).toInstant().toEpochMilli());
                else{chartYear=key;chart(s,box);}
            });
        }
    }
    private void search(LinearLayout controls){
        ready();
        EditText edit=input("Words in a message");edit.setText(term);controls.addView(edit,new LinearLayout.LayoutParams(-1,-2));
        Button submit=action(controls,local&&offline.enabled()?"Search saved texts":"Search Gmail",true,()->{
            String typed=edit.getText().toString().trim();
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(edit.getWindowToken(),0);
            if(typed.length()<2){note("Enter at least two characters.");return;}
            term=typed;stream=null;runSearch(0);
        });
        edit.setOnEditorActionListener((v,k,e)->{if(k!=EditorInfo.IME_ACTION_SEARCH)return false;submit.performClick();return true;});
        boolean enabled=offline.enabled();
        // An offline-only search must never fall through to the network.
        if(local&&!enabled){submitted=false;local=false;}
        if(enabled){
            CheckBox device=new CheckBox(this);device.setChecked(local);device.setTextColor(NAVY);
            String label="Only search saved texts on this phone";device.setText(label);
            device.setOnCheckedChangeListener((b,on)->{cancel();local=on;String s=on?"Search saved texts":"Search Gmail";submit.setText(s);ready();});
            controls.addView(device);
        }
        ui.row(controls,enabled?"Offline texts  ·  On":"Offline texts  ·  Off","gear",()->dialog(new AlertDialog.Builder(this)
            .setTitle(enabled?"Clear saved texts?":"Save viewed texts offline?")
            .setMessage(enabled?"Turn off offline reading and delete the saved text copies. Gmail and backup records stay in place.":
                "Keep up to 2,000 recent, short text messages you open on this phone. Copies are encrypted. Attachments stay in Gmail.")
            .setNegativeButton("Cancel",null).setPositiveButton(enabled?"Clear and turn off":"Turn on",(d,i)->start(id->{
                if(enabled)offline.erase();else offline.enable();
                post(id,this::reload);
            }))));
        if(submitted){
            submitted=false;
            if(!local||offline.enabled())runSearch(0);
        }else label(content,"Search a phrase, then tap a match to see the conversation.",15,MUTED,false);
    }
    private LetterReader connection(int id)throws Exception{
        LetterReader r=reader;guard(id);if(r==null)throw new Match.Stop("Stopped.");return r;
    }
    HistoryMail browse(int id)throws Exception{return connection(id).browse();}
    Letter preview(LetterReader client,String id)throws Exception{return client.read(id);}
    private void runSearch(int skip){
        final String q=term;final boolean saved=local;
        busy(saved?"Searching this phone…":"Searching Gmail…");protectMessages(false);
        boolean again=stream!=null&&reader!=null;
        SearchPage page=again?stream:new SearchPage();
        start(again,id->{
            LetterReader client=connection(id);
            if(!again){
                if(saved)page.hits.addAll(offline.find(q,person,year,()->guard(id)));
                else{
                    String phrase=HistoryMail.phrase(q);
                    page.mail=browse(id);page.ids=page.mail.raw(phrase);page.end=page.ids.length;
                }
            }
            while(page.end>0&&page.hits.size()<=skip+12){
                guard(id);
                List<String> block=new ArrayList<>();
                for(FetchResponse r:page.mail.page(page.ids,page.end,200,""))block.add(HistoryMail.id(r));
                guard(id);page.hits.addAll(h.matches(block,person,year));page.end=Math.max(0,page.end-200);
                String line=num(page.ids.length-page.end)+" of "+num(page.ids.length)+" Gmail matches checked";
                post(id,()->feedback.setText(line));
            }
            List<Threads.Item> out=new ArrayList<>();
            for(int i=skip;i<Math.min(page.hits.size(),skip+12);i++){
                Threads.Item item=h.item(page.hits.get(i),person,year);
                if(item!=null)out.add(item);
            }
            h.check();
            boolean more=page.hits.size()>skip+12;
            Map<String,TextView> previews=new HashMap<>();
            post(id,()->{
                ready();stream=page;scroll.scrollTo(0,0);
                if(skip>0)ui.row(content,"Previous matches","back",()->runSearch(Math.max(0,skip-12)));
                if(out.isEmpty())label(content,saved?"No matches in saved texts.":"No matches in this archive view.",16,NAVY,true);
                for(Threads.Item row:out)previews.put(row.id,result(row));
                if(more)action(content,"More matches",false,()->runSearch(skip+12));
            });
            // Show cached hits immediately. Resolve only the missing texts in
            // Gmail, even when the page mixes cached and uncached results.
            List<Threads.Item> pending=new ArrayList<>();
            for(Threads.Item row:out){
                guard(id);
                String cached=offline.get(row.id);
                if(cached!=null)showSnippet(id,previews,row,cached,q);
                else if(!saved&&(row.bits==TEXT||row.kind.equals("SMS")))pending.add(row);
            }
            if(pending.isEmpty())return;
            client.messages(pending);
            for(Threads.Item row:pending){
                guard(id);
                try{
                    Letter l=preview(client,row.id);
                    if(ConversationActivity.corresponds(row,l)&&l.complete)showSnippet(id,previews,row,l.text,q);
                }catch(Exception unavailable){ /* A failed snippet leaves the matching row available. */ }
            }
        });
    }
    private void showSnippet(int id,Map<String,TextView> previews,Threads.Item row,String text,String query){
        if(text==null||text.isEmpty())return;
        String value=snippet(text,query);
        post(id,()->{
            TextView t=previews.get(row.id);
            if(t!=null){protectMessages(true);t.setText(value);t.setVisibility(View.VISIBLE);}
        });
    }
    static String snippet(String text,String phrase){
        String clean=text.replaceAll("\\s+"," ");
        int where=clean.toLowerCase(Locale.ROOT).indexOf(phrase.toLowerCase(Locale.ROOT));
        int start=Math.min(clean.length(),Math.max(0,where-42)),end=Math.min(start+150,clean.length());
        return (start>0?"…":"")+clean.substring(start,end)+(end<clean.length()?"…":"");
    }
    private TextView result(Threads.Item row){
        ui.line(content);LinearLayout line=ui.box(content,false);ui.pad(line,1,12,1,12);line.setBackground(ui.touch(Color.TRANSPARENT,10));
        line.setFocusable(true);line.setOnClickListener(v->jump(row.id));
        String title=!row.title.isEmpty()?row.title:!row.address.isEmpty()?row.address:row.kind;
        ui.text(line,title,17,NAVY,575);ui.space(line,5);
        ui.text(line,History.caption(row)+"  ·  "+stamp(row.ms,true),14,MUTED,430);
        TextView label=ui.text(line,"",15,NAVY,430);label.setVisibility(View.GONE);
        ui.pad(label,0,5,0,0);label.setMaxLines(3);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return label;
    }
    private void select(LinearLayout controls,Direction side,int bit){
        if(direction==side&&selected==bit)return;
        direction=side;selected=bit;anchor=-1;inset=0;manualPreviews=false;attempted=false;
        controls.removeAllViews();filters(controls);
    }
    private void filters(LinearLayout controls){
        LinearLayout row=ui.box(controls,true);
        row.setBackground(ArchiveUi.fill(ui.surface,px(16)));ui.pad(row,3,3,3,3);
        for(Direction side:Direction.values()){
            boolean active=direction==side;
            Button b=ui.button(row,side.label,active,()->select(controls,side,selected));
            ui.weight(b);b.setSelected(active);b.setTextSize(14);b.setMinHeight(px(48));b.setMinimumHeight(px(48));
            ui.pad(b,2,5,2,5);
            if(!active){b.setBackground(ui.touch(Color.TRANSPARENT,13));b.setTextColor(ui.soft);}
        }
        ui.space(controls,8);
        HorizontalScrollView bar=new HorizontalScrollView(this);bar.setHorizontalScrollBarEnabled(false);
        controls.addView(bar);LinearLayout options=ui.box(null,true);bar.addView(options);
        String[] labels={"Photos","Videos","Text only","Audio","Files"};
        int[] bits={PHOTO,VIDEO,TEXT,AUDIO,FILE};
        for(int i=0;i<bits.length;i++){
            int bit=bits[i];Button b=ui.button(options,labels[i],selected==bit,()->select(controls,direction,bit));
            b.setSelected(selected==bit);
            b.setTextSize(14);b.setMinWidth(px(49));b.setMinimumWidth(px(49));b.setLayoutParams(new LinearLayout.LayoutParams(-2,px(48)));ui.pad(b,9,3,9,3);
            if(bit==selected)bar.post(()->bar.scrollTo(Math.max(0,b.getLeft()-px(60)),0));
            options.addView(new Space(this),new LinearLayout.LayoutParams(px(4),px(1)));
        }
        ui.space(controls,5);showFiles(false);
    }
    private void remember(){
        if(feed==null||grid==null)return;
        int first=grid.findFirstVisibleItemPosition();
        if(first>=0&&first<feed.order.length){
            View v=grid.findViewByPosition(first);
            anchor=feed.order[first];inset=v==null?0:grid.getDecoratedTop(v)-gallery.getPaddingTop();
        }
    }
    void mediaChanged(){
        feedback.setText(sms.backup.plus.R.string.media_updated);
        feedback.setVisibility(View.VISIBLE);
        content.removeAllViews();action(content,"Refresh",false,()->{remember();reload();});
    }
    // Also checked on the reader immediately before starting optional work.
    boolean canWarmPhotos(){
        if(GroupWorker.busy(prefs)||GroupWorker.REPAIRING.get())return false;
        try{
            android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
            return cm.getActiveNetwork()!=null&&!cm.isActiveNetworkMetered()
                &&!getSystemService(ActivityManager.class).isLowRamDevice()
                &&!getSystemService(PowerManager.class).isPowerSaveMode();
        }catch(RuntimeException unavailable){return false;}
    }
    boolean autoMedia(){
        if(person.isEmpty()||GroupWorker.busy(prefs))return false;
        try{
            android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
            return cm.getActiveNetwork()!=null&&!cm.isActiveNetworkMetered();
        }catch(RuntimeException unavailable){return false;}
    }
    private void showFiles(boolean force){
        final int bit=selected;
        final Direction side=direction;
        final long previous=anchor;
        final int top=inset;
        ready();
        start(id->{
            int missing=h.unknown(person,year,side);
            long[] order=h.mediaRows(person,year,bit,side);
            int where=0;
            if(previous!=-1)for(int i=0;i<order.length;i++)if(order[i]==previous){where=i;break;}
            int first=where/MediaFeed.PAGE,position=where;
            List<Threads.Item> rows=h.mediaPage(person,year,bit,order,first*MediaFeed.PAGE,MediaFeed.PAGE,side);
            post(id,()->{
                boolean check=missing>0&&(force||(!attempted&&autoMedia()));
                ready();
                boolean pictures=bit==PHOTO||bit==VIDEO;
                grid=new GridLayoutManager(this,pictures?(ui.largeText()?2:3):1);
                gallery.setLayoutManager(grid);
                feed=new MediaFeed(this,id,h,person,year,email,bit,side,order,first,rows,manualPreviews);
                gallery.setAdapter(feed);
                if(order.length>0)grid.scrollToPositionWithOffset(position,previous==order[position]?top:0);
                if(check){
                    attempted=true;feedback.setVisibility(View.VISIBLE);feedback.setText(sms.backup.plus.R.string.media_checking);
                    new MediaCheck(id,force,order.length==0,bit,side).next();
                }else if(missing>0){
                    action(content,"Check media types",true,()->{remember();showFiles(true);});
                }
                if(order.length==0&&!check)label(content,missing>0?"No matches yet.":"No matches in this view.",15,MUTED,false);
                if(order.length>0&&pictures&&!manualPreviews&&(bit==VIDEO||!PreviewCache.automatic(this))){
                    Button load=action(content,bit==VIDEO?"Load video previews":"Load previews",false,()->{});
                    load.setOnClickListener(v->{
                        if(!alive(id)||feed==null)return;
                        manualPreviews=true;load.setVisibility(View.GONE);
                        feed.allowPreviews();
                    });
                }
            });
        });
    }
    // Only the selected conversation is checked automatically. The DB queue
    // remains available while Gmail returns metadata. No body or video fetch.
    private final class MediaCheck {
        final int id;
        final boolean force,empty;
        final int bit;
        final Direction side;
        long before=Long.MAX_VALUE;
        HistoryMail mail;
        MediaCheck(int token,boolean force,boolean empty,int bit,Direction side){
            id=token;this.force=force;this.empty=empty;this.bit=bit;this.side=side;
        }
        void next(){
            if(!alive(id))return;
            loader.execute(()->{
                try{
                    guard(id);
                    List<String> ids=h.pending(person,year,before,HistoryMail.BATCH,side);
                    if(ids.isEmpty()||(!force&&!autoMedia())){finishCheck();return;}
                    before=h.row(ids.get(ids.size()-1));
                    checks.execute(()->{
                        try{
                            guard(id);
                            if(mail==null)mail=browse(id);
                            Map<String,MediaInfo> result=mail.media(ids);
                            guard(id);loader.execute(()->save(result));
                        }catch(Exception stopped){finishCheck();}
                    });
                }catch(Exception stopped){finishCheck();}
            });
        }
        void save(Map<String,MediaInfo> facts){
            try{
                guard(id);h.save(facts);guard(id);
                if(!facts.isEmpty())post(id,()->setResult(RESULT_OK));
                // Display the first available batch promptly in a new gallery.
                if(empty&&facts.values().stream().anyMatch(info->(info.bits&bit)!=0)){
                    post(id,()->{attempted=false;showFiles(force);});return;
                }
                next();
            }catch(Exception stopped){finishCheck();}
        }
        void finishCheck(){post(id,()->{remember();attempted=true;showFiles(false);});}
    }
}
