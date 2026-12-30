// SMS Backup+ Private 3.10. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import static sms.backup.plus.service.ArchiveUi.num;

/** Search the published snapshot offline. Read only the selected conversation in Gmail. */
public class ConversationActivity extends LocalScreen {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable search=()->load();
    final ExecutorService io=Executors.newSingleThreadExecutor();
    private final SharedPreferences.OnSharedPreferenceChangeListener changed=(p,k)->{
        if(!same())exit();else if(GroupWorker.CHANGED.equals(k))groupChange();
    };
    private final Runnable repaintGroups=this::refreshGroups;
    private boolean pendingGroups;
    private void groupChange(){
        main.removeCallbacks(repaintGroups);main.postDelayed(repaintGroups,400);
    }
    private void refreshGroups(){
        if(!active||opened||leaving||!same())return;
        // A background batch can finish while the visible page is in flight.
        // Redrawing here would cancel that lookup and could also move the list
        // under a finger. Coalesce updates until both operations have finished.
        if(scroll.getScrollY()!=0||checkingGroups.getVisibility()==View.VISIBLE){
            pendingGroups=true;return;
        }
        load();
    }
    private SharedPreferences prefs;
    private String email,login;
    private volatile int ticket,offline=-1;
    private LinearLayout connectionHint;
    private volatile LetterReader reader;
    private volatile LetterReader groupReader;
    private String checkedGroups="";
    final ExecutorService photos=Executors.newSingleThreadExecutor();
    private LetterReader pictureReader;
    private final Set<String> scanned=new HashSet<>();
    private final Map<String,ImageView> pictures=new HashMap<>();
    private final android.util.LruCache<String,String> textMemory=new android.util.LruCache<String,String>(512*1024){
        @Override protected int sizeOf(String key,String value){return 64+2*(key.length()+value.length());}
    };
    private final GalleryPreviews.Memory photoMemory=new GalleryPreviews.Memory(6*1024*1024);
    private void releaseMemory(){textMemory.evictAll();photoMemory.evictAll();}
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=10)releaseMemory();}
    private Button earlier;
    private LinearLayout footer;
    private Catalog db;
    private History threads;
    private SavedText savedText;
    private LinearLayout timeline;
    private final TreeMap<Integer,LinearLayout> windows=new TreeMap<>();
    private final Map<Integer,List<String>> segments=new HashMap<>();
    private boolean touched,extending;
    private static final int EXPLORE=313;
    private LinearLayout body,tools,top,nav;
    private boolean tab;
    private TimelineScroll stable;
    private int listPosition;
    @Override protected ScrollView makeScroll(){return stable=new TimelineScroll(this);}
    @Override protected void mount(){
        tab=getIntent().getBooleanExtra("browseTab",false);
        LinearLayout holder=ui.box(null,false);holder.setBackgroundColor(WHITE);
        scroll.setOnApplyWindowInsetsListener(null);ui.insets(holder);
        top=ui.box(holder,false);ui.pad(top,22,6,22,0);
        holder.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav=ui.box(holder,false);
        if(tab){
            ui.line(nav);LinearLayout bar=ui.box(nav,true);
            String[] name={"Backup","Browse","Settings"},icon={"cloud","message","gear"};
            for(int i=0;i<3;i++){
                int index=i;
                Button b=ui.button(bar,name[i],false,()->{
                    if(index==1){if(opened)up();else scroll.smoothScrollTo(0,0);}
                    else{setResult(RESULT_OK,new Intent().putExtra("settings",index==2));finish();}
                });
                int color=i==1?TEAL:MUTED;
                ui.weight(b);b.setTextSize(12);b.setBackground(ui.touch(0,12));b.setCompoundDrawablePadding(px(5));
                b.setMinimumHeight(px(68));b.setMinHeight(px(68));ui.pad(b,2,10,2,9);
                b.setMaxLines(1);b.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                b.setSelected(i==1);b.setTextColor(color);ArchiveUi.type(b,i==1?640:470);
                b.setCompoundDrawablesWithIntrinsicBounds(null,ui.icon(icon[i],color,24),null,null);
            }
        }
        setContentView(holder);
    }
    private ProgressBar checkingGroups;
    private LinearLayout yearSlot;
    private void header(){
        top.removeAllViews();nav.setVisibility(tab&&!opened?View.VISIBLE:View.GONE);
        if(opened)return;
        LinearLayout row=ui.box(top,true);ui.pad(row,0,5,0,5);
        if(!tab){
            Button back=ui.iconButton(row,"Back","back",this::up);
            ((LinearLayout.LayoutParams)back.getLayoutParams()).setMarginStart(-px(10));
        }
        boolean narrow=ui.largeText()||getResources().getConfiguration().screenWidthDp<360;
        TextView heading=ui.text(row,"Conversations",narrow||!tab?23:27,NAVY,640);
        ui.weight(heading);heading.setAccessibilityHeading(true);ui.pad(heading,0,7,0,7);
        if(published==0)return;
        if(ui.largeText())row=ui.box(top,true);
        Button gallery=ui.iconButton(row,"Media","gallery",()->explore("media"));
        gallery.setTooltipText("Media");
        Button refresh=ui.iconButton(row,"Refresh","refresh",()->scanConversations(true));
        refresh.setTooltipText("Refresh · Last checked "+date(stamp,"MMM d, h:mm a"));
        ((LinearLayout.LayoutParams)refresh.getLayoutParams()).setMarginEnd(-px(10));
    }
    private EditText input;
    private int year,listYear,page,listPage;
    private String key="",anchor="",term="";
    private boolean active,opened,leaving;
    private Threads.View view;
    private ZoneId zone=ZoneId.systemDefault();
    private AttachmentViewer media;
    private final Map<String,LinearLayout> slots=new LinkedHashMap<>();
    private final Map<String,Threads.Item> links=new LinkedHashMap<>();
    private final Set<String> loaded=new HashSet<>(),requested=new HashSet<>();
    private AlertDialog dialog;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        root.setBackgroundColor(WHITE);
        prefs=Vault.prefs(this);email=prefs.getString("account","");login=Backfill.login(prefs);
        String scope=getIntent().getStringExtra("scope");
        if(scope!=null&&!scope.equals(Match.sha(email))){finish();return;}
        prefs.registerOnSharedPreferenceChangeListener(changed);
        media=new AttachmentViewer(this);
        header();
        if(!same()){label(root,"Connect Gmail to see your saved conversations.",16,MUTED,false);return;}

        year=listYear=getIntent().getIntExtra("year",0);
        anchor=getIntent().getStringExtra("anchor");
        if(anchor==null)anchor="";
        opened=!anchor.isEmpty();
        tools=ui.box(root,false);tools.setVisibility(View.GONE);
        LinearLayout field=ui.box(tools,true);field.setBackground(bg(CANVAS,14));
        input=new EditText(this);field.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        input.setTextColor(NAVY);input.setHintTextColor(MUTED);input.setTextSize(16);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);input.setSaveEnabled(false);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(96)});
        input.setHint("Search");input.setContentDescription("Search conversations and saved texts");
        input.setBackground(null);input.setSingleLine(true);input.setMinHeight(px(50));
        input.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("search",MUTED,19),null,null,null);
        input.setCompoundDrawablePadding(px(9));ui.pad(input,12,9,6,9);
        Button clear=ui.iconButton(field,"Clear search","x",()->input.setText(""));
        clear.setVisibility(View.GONE);
        yearSlot=ui.box(field,true);yearSlot.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        checkingGroups=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        checkingGroups.setIndeterminate(true);checkingGroups.setContentDescription("Updating group conversations");
        checkingGroups.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(TEAL));
        checkingGroups.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams indicator=new LinearLayout.LayoutParams(-1,px(3));
        indicator.topMargin=px(5);indicator.bottomMargin=px(2);tools.addView(checkingGroups,indicator);
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int i,int n,int a){}
            @Override public void onTextChanged(CharSequence s,int i,int n,int a){}
            @Override public void afterTextChanged(Editable s){
                clear.setVisibility(s.length()>0?View.VISIBLE:View.GONE);
                String next=s.toString().trim();if(next.equals(term))return;
                term=next;listPage=0;ticket++;main.removeCallbacks(search);
                main.postDelayed(search,275);
            }
        });
        input.setOnEditorActionListener((v,a,e)->{if(a!=EditorInfo.IME_ACTION_SEARCH)return false;hide();load();return true;});
        body=ui.box(root,false);
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{
            if(!opened&&y==0&&pendingGroups)groupChange();
            if(stable.adjusting()||!touched||!opened||!active||view==null||panel!=null||extending||windows.isEmpty())return;
            if(y<oy&&y<=px(140))extend(true);
            else if(y>oy&&root.getHeight()-y-scroll.getHeight()<=px(160))extend(false);
        });
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){stable.manual();touched=true;}
        return super.dispatchTouchEvent(event);
    }
    private void chip(LinearLayout row,String title,String icon,Runnable act){
        Button b=ui.button(row,title,false,act);
        b.setTextSize(14);b.setTextColor(TEAL);b.setBackground(ui.touch(Color.TRANSPARENT,10));ui.pad(b,3,8,3,8);
        b.setCompoundDrawablePadding(px(5));b.setGravity(Gravity.CENTER);
        if(!ui.largeText())b.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon(icon,TEAL,16),null,null,null);
        ui.weight(b);
    }
    private void searchMessages(boolean local){
        String phrase=input.getText().toString().trim();
        if(!active||opened||!same()||phrase.length()<2)return;
        if(!local)try{HistoryMail.phrase(phrase);}catch(Match.Stop e){note(e.getMessage());return;}
        hide();
        String request=BrowseSearch.give(phrase,local,GroupWorker.session(prefs),year);
        startActivityForResult(new Intent(this,HistoryActivity.class).putExtra("mode","search")
            .putExtra("scope",Match.sha(email)).putExtra("key","").putExtra("year",year)
            .putExtra("title","All conversations").putExtra("searchTicket",request),EXPLORE);
    }
    private void explore(String action){
        if(!active||!same())return;
        startActivityForResult(new Intent(this,HistoryActivity.class).putExtra("mode",action)
            .putExtra("scope",Match.sha(email)).putExtra("key",opened?key:"")
            .putExtra("year",year).putExtra("title",opened&&view!=null?title(view.row):"All conversations"),EXPLORE);
    }
    private void hide(){root.requestFocus();getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(),0);}
    private boolean same(){return !email.isEmpty()&&email.equals(prefs.getString("account",""))&&prefs.contains("sealed")&&login.equals(Backfill.login(prefs));}
    private void exit(){
        if(leaving)return;
        leaving=true;cancel();releaseMemory();if(media!=null)media.dismiss();root.removeAllViews();finish();
    }
    @Override public void onResume(){
        super.onResume();if(body==null)return;
        if(!same()){exit();return;}
        active=true;
        if(!opened)checkedGroups="";
        if(panel!=null)return;
        if(view==null)load();else readPage();
    }
    @Override public void onPause(){
        active=false;extending=false;cancel();releaseMemory();if(checking)pausedPreview();if(media!=null)media.pause();super.onPause();
    }
    @Override protected void onDestroy(){
        leaving=true;cancel();releaseMemory();if(dialog!=null)dialog.dismiss();
        if(media!=null)media.dismiss();prefs.unregisterOnSharedPreferenceChangeListener(changed);
        io.shutdownNow();photos.shutdownNow();
        // Local query and close share the same worker. Never close a cursor under a running query.
        loader.execute(()->{
            try{photos.awaitTermination(15,TimeUnit.SECONDS);io.awaitTermination(15,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            if(threads!=null)threads.close();if(db!=null)db.close();
        });
        loader.shutdown();main.removeCallbacksAndMessages(null);super.onDestroy();
    }
    @Override public void onBackPressed(){up();}
    private void up(){
        if(panel!=null){leavePreview();return;}
        if(opened&&getIntent().hasExtra("anchor")&&!getIntent().getStringExtra("anchor").isEmpty()){finish();return;}
        if(opened){opened=false;key="";anchor="";year=listYear;page=0;load();}
        else finish();
    }
    private void cancel(){
        // A paused foreground request cannot finish after its reader is closed.
        // Restore the action for any manual opens that were still waiting.
        if(!leaving)for(String id:requested){
            Threads.Item row=links.get(id);
            if(row!=null&&!autoText(row)&&!loaded.contains(id))mediaRow(row,slots.get(id));
        }
        requested.clear();scanned.clear();ticket++;main.removeCallbacks(search);
        if(signal!=null){signal.cancel();signal=null;}
        if(pictureReader!=null){pictureReader.close();pictureReader=null;}
        LetterReader task=groupReader;groupReader=null;if(task!=null)task.close();
        LetterReader old=reader;reader=null;if(old!=null)old.close();
    }
    private boolean live(int token){return token==ticket&&same()&&!Thread.currentThread().isInterrupted();}
    private void deliver(int token,Runnable task){
        main.post(()->{if(active&&!leaving&&live(token)&&!isFinishing())task.run();});
    }
    SavedText saved(History history){return new SavedText(history);}
    private void load(){
        if(!active||!same())return;
        cancel();int token=ticket;
        main.removeCallbacks(repaintGroups);pendingGroups=false;
        if(opened)hide();
        stable.reset();header();
        media.dismiss();touched=false;extending=false;windows.clear();segments.clear();view=null;loaded.clear();pictures.clear();slots.clear();links.clear();
        checkingGroups.setVisibility(View.INVISIBLE);
        scroll.scrollTo(0,0);body.removeAllViews();protectMessages(opened);tools.setVisibility(opened||published==0?View.GONE:View.VISIBLE);
        TextView progress=label(body,"Opening saved messages…",15,MUTED,false);
        final boolean inside=opened;
        final String q=term,k=key,id=anchor;final int y=year,p=inside?page:listPage;
        loader.execute(()->{
            if(!live(token))return;
            try{
                if(db==null){db=new Catalog(getApplicationContext(),email);threads=new History(db);savedText=saved(threads);}
                long gen=db.number("active"),saved=db.number("date");
                if(gen==0){boolean draft=db.number("draft")>0;deliver(token,()->noData(draft));return;}
                threads.prepare(n->{
                    if(!live(token))throw new IllegalStateException();
                    String line=n==0?"Organizing saved conversations…":num(n)+" messages organized on this phone";
                    deliver(token,()->progress.setText(line));
                });
                Threads.View v=inside?threads.read(k,y,p,id):null;
                Threads.Page result=inside?null:threads.list(q,y,p);
                if(!snapshot(gen,saved)){deliver(token,this::load);return;}
                deliver(token,()->{
                    try{zone=ZoneId.of(inside?v.zone:result.zone);}catch(RuntimeException ignored){zone=ZoneId.systemDefault();}
                    body.removeAllViews();
                    if(published!=gen||stamp!=saved)releaseMemory();
                    published=gen;stamp=saved;
                    if(inside)conversation(v,id);
                    else{
                        header();tools.setVisibility(View.VISIBLE);list(result);
                        if(listPosition>0){int pos=listPosition;listPosition=0;scroll.post(()->{if(!opened&&live(token))scroll.scrollTo(0,pos);});}
                    }
                });
            }catch(RuntimeException e){deliver(token,()->{
                body.removeAllViews();label(body,"Couldn’t open the saved archive.",16,NAVY,true);
                action(body,"Try again",false,this::load);
            });}
        });
    }
    private void scanConversations(boolean estimate){
        if(!active||!same())return;
        Intent intent=new Intent(this,InventoryActivity.class);
        if(estimate)intent.putExtra(InventoryActivity.BROWSE_SCAN,InventoryActivity.binding(prefs));
        startActivity(intent);
    }
    private void noData(boolean draft){
        published=0;header();releaseMemory();body.removeAllViews();protectMessages(false);tools.setVisibility(View.GONE);
        boolean scanning=InventoryRun.busy(),blocked=!scanning&&InventoryRun.blocked(this);
        LinearLayout card=ui.box(body,false);card.setBackground(bg(CANVAS,20));ui.pad(card,18,21,18,18);
        TextView title=ui.text(card,scanning?"Scanning Gmail":draft?"Continue your scan":"Find your conversations",22,NAVY,620);
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(null,ui.icon("message",TEAL,38),null,null);
        title.setCompoundDrawablePadding(px(15));title.setAccessibilityHeading(true);ui.space(card,9);
        String why=scanning?"See progress or pause this scan. Conversations will appear here when it finishes.":
            blocked?(Backfill.exists(prefs)?"Finish the queued backup first. A paused backup still holds your place.":"Finish the current check, then scan Gmail here."):
            "Scan Gmail to browse your messages. This won’t upload anything.";
        label(card,why,15,MUTED,false);ui.space(card,12);
        Button next=ui.button(card,scanning?"View scan progress":draft?"Resume scan":"Scan Gmail",true,()->scanConversations(true));
        next.setEnabled(!blocked);next.setAlpha(blocked?.48f:1f);
        if(!scanning&&!blocked){
            ui.space(body,14);
            LinearLayout previews=ui.box(body,!ui.largeText());
            for(String[] feature:new String[][]{{"Search messages","search"},{"Photos and videos","photo"}}){
                Button b=ui.button(previews,feature[0],false,()->{});
                if(!ui.largeText())ui.weight(b);
                b.setCompoundDrawablesRelativeWithIntrinsicBounds(null,ui.icon(feature[1],MUTED,23),null,null);
                b.setBackground(null);b.setEnabled(false);b.setTextColor(MUTED);b.setTextSize(14);
                ui.pad(b,4,10,4,10);
            }
        }
        if(blocked||scanning)watchScan(scanning,ticket);
    }
    private void watchScan(boolean scanning,int token){
        main.postDelayed(()->{
            if(!active||leaving||!live(token))return;
            if(scanning!=InventoryRun.busy()||!InventoryRun.blocked(this))load();
            else watchScan(scanning,token);
        },1200);
    }
    static String period(int year){return year==0?"All years":year<0?"Undated":Integer.toString(year);}
    private Button choose(List<Integer> years,LinearLayout parent){
        List<Integer> all=new ArrayList<>(years);all.remove(Integer.valueOf(0));all.add(0,0);
        String[] names=new String[all.size()];for(int i=0;i<names.length;i++)names[i]=period(all.get(i));
        Button b=ui.row(parent,period(year),"calendar",()->{
            dialog=new AlertDialog.Builder(this).setTitle("Choose year").setItems(names,(d,i)->{
                year=all.get(i);page=0;anchor="";if(!opened){listYear=year;listPage=0;}load();
            }).create();
            if((getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0)secure(dialog);dialog.show();
        });
        b.setTextColor(TEAL);b.setContentDescription("Choose year, "+period(year));
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("calendar",TEAL,20),null,ui.icon("down",TEAL,18),null);
        return b;
    }
    static void secure(AlertDialog d){if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
    private String date(long ms,String format){
        return ms<=0?"Undated":DateTimeFormatter.ofPattern(format,Locale.US).format(Instant.ofEpochMilli(ms).atZone(zone));
    }
    private String title(Threads.ThreadRow r){
        if(r.group)return r.title.isEmpty()?"Group conversation":r.title;
        return !r.title.isEmpty()?r.title:!r.address.isEmpty()?r.address:"Unknown sender";
    }
    Map<String,byte[]> recipientHeaders(LetterReader source,List<String> ids)throws Exception{
        return source.browse().groupHeaders(ids);
    }
    // Repair the visible page even if an earlier version marked its sweep
    // complete. A worker may be far back in history. Both writers recheck the
    // current route inside the same serialized transaction before moving it.
    private void groupProgress(Threads.Page data){
        if(!GroupRepair.relevant(data)||!term.isEmpty()||!same())return;
        int token=ticket;
        if(GroupWorker.busy(prefs)){
            main.postDelayed(()->{if(live(token)&&active&&!opened)groupProgress(data);},1800);
            return;
        }
        String owner=GroupWorker.owner(this);
        String scope=published+"/"+stamp+"/"+owner+"/"+year+"/"+listPage;
        if(scope.equals(checkedGroups))return;
        checkedGroups=scope;
        int y=year;
        LetterReader access=new LetterReader(this,email);
        groupReader=access;
        Mailbox.Guard guard=()->{
            if(!live(token)||groupReader!=access||GroupWorker.busy(prefs)||!owner.equals(GroupWorker.owner(this)))
                throw new Match.Stop("Grouping stopped.");
        };
        checkingGroups.setVisibility(View.VISIBLE);
        loader.execute(()->{
            boolean sent=false;
            try{
                guard.check();
                GroupRepair repair=new GroupRepair(threads);
                Map<String,Threads.Item> candidates=repair.candidates(data,"",y);
                guard.check();
                if(candidates.isEmpty())return;
                Set<String> self=NameBook.ownNumbers(getApplicationContext());
                Map<String,GroupRoster> cached=repair.cached(candidates,self);
                candidates.keySet().removeAll(cached.keySet());
                if(repair.apply(cached,guard)>0){
                    deliver(token,()->{checkedGroups="";pendingGroups=true;});
                    return;
                }
                if(candidates.isEmpty())return;
                io.execute(()->{
                    Map<String,GroupRoster> changes=new LinkedHashMap<>();
                    boolean interrupted=false;
                    try{
                        List<String> ids=new ArrayList<>(candidates.keySet());
                        for(int n=0;n<ids.size();n+=HistoryMail.BATCH){
                            guard.check();
                            List<String> part=ids.subList(n,Math.min(n+HistoryMail.BATCH,ids.size()));
                            Map<String,byte[]> response=recipientHeaders(access,part);
                            guard.check();
                            if(!part.containsAll(response.keySet()))throw new Match.Stop("Unexpected group message.");
                            changes.putAll(repair.verify(candidates,response,self));
                        }
                    }catch(Exception ignored){interrupted=true;}
                    finally{access.close();}
                    boolean retry=interrupted;
                    if(!live(token))return;
                    try{loader.execute(()->{
                        boolean committed=false;
                        try{
                            guard.check();
                            committed=repair.apply(changes,guard)>0;
                        }catch(Exception stopped){/* A new snapshot or login owns the next pass. */}
                        boolean refresh=committed;
                        deliver(token,()->{
                            checkingGroups.setVisibility(View.INVISIBLE);
                            if(refresh||pendingGroups)refreshGroups();
                            if(retry)checkedGroups="";
                        });
                    });}catch(RejectedExecutionException closed){/* Screen closed. */}
                });
                sent=true;
            }catch(Exception stopped){/* Background pass continues from its own cursor. */}
            finally{
                if(!sent){
                    access.close();
                    deliver(token,()->{
                        checkingGroups.setVisibility(View.INVISIBLE);
                        if(pendingGroups)refreshGroups();
                    });
                }
            }
        });
    }
    // Keep the full participant list for search and accessibility. Only shorten
    // the visible title when we can count the labeled recipients reliably.
    private String groupTitle(Threads.ThreadRow row){
        String name=title(row);
        if(!row.group||row.address.isEmpty()||row.title.isEmpty())return name;
        String[] labels=name.split(", ");
        if(labels.length<4||labels.length!=row.address.split(",").length)return name;
        // Keep the group count on narrow screens. Retain surnames for people
        // sharing a first name and keep the full set in the accessible label.
        String a=labels[0].split(" ",2)[0],b=labels[1].split(" ",2)[0];
        if(a.equalsIgnoreCase(b)){a=labels[0];b=labels[1];}
        return a+", "+b+"  +"+(labels.length-2);
    }
    private void list(Threads.Page data){
        boolean stacked=ui.largeText();
        yearSlot.removeAllViews();
        View rule=new View(this);rule.setBackgroundColor(ui.rule);
        yearSlot.addView(rule,new LinearLayout.LayoutParams(Math.max(1,px(1)),px(22)));
        Button range=choose(data.years,yearSlot);
        range.setBackground(ui.touch(Color.TRANSPARENT,14));range.setTextSize(14);
        range.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        range.setMinHeight(px(50));range.setMinimumHeight(px(50));range.setCompoundDrawablePadding(px(4));
        ui.pad(range,13,6,10,6);
        range.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,ui.icon("down",TEAL,16),null);
        if(ui.largeText()&&year==0){
            range.setText("");range.setTooltipText("All years");ui.pad(range,13,8,13,8);
            range.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("calendar",TEAL,22),null,null,null);
        }
        if(term.length()>=2){
            Button gmail=ui.row(body,"Search Gmail","search",()->searchMessages(false));
            gmail.setTextColor(TEAL);
            if(listPage==0&&savedText.enabled())savedHits(ui.box(body,false),ticket,term,year);
        }
        if(data.rows.isEmpty()){
            label(body,"No conversations found.",16,NAVY,true);
            if(!term.isEmpty()||year!=0||listPage!=0)action(body,"Show all",false,()->{input.setText("");year=listYear=listPage=0;load();});
            return;
        }
        if(!term.isEmpty())ui.section(body,"Conversations");
        groupProgress(data);
        if(listPage>0)ui.row(body,"Newer conversations","back",()->{listPage--;load();});
        int currentYear=LocalDate.now(zone).getYear();
        boolean first=true;
        for(Threads.ThreadRow r:data.rows){
            String name=title(r),time=date(r.last,r.last>0&&Instant.ofEpochMilli(r.last).atZone(zone).getYear()==currentYear?"MMM d":"MMM d, yyyy");
            if(!first){
                LinearLayout divider=ui.box(body,false);ui.pad(divider,stacked?0:61,0,0,0);ui.line(divider);
                divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            first=false;
            LinearLayout line=ui.box(body,true);ui.pad(line,0,13,0,13);
            line.setBackground(ui.touch(Color.TRANSPARENT,12));line.setFocusable(true);line.setScreenReaderFocusable(true);
            line.setOnClickListener(v->{
                listPosition=scroll.getScrollY();opened=true;page=0;
                // A single row may already belong to a repaired conversation.
                // Follow the immutable Gmail message ID to its current route.
                boolean split=GroupRepair.split(r);
                key=split?"":r.key;anchor=split?r.key.substring(3):"";load();
            });
            if(!stacked)BrowseAvatar.add(ui,line,r);
            LinearLayout box=ui.box(line,false);ui.weight(box);ui.pad(box,stacked?0:13,0,0,0);
            LinearLayout headline=ui.box(box,!stacked);
            TextView person=ui.text(headline,groupTitle(r),17,NAVY,590);
            if(!stacked){ui.weight(person);person.setMaxLines(1);person.setEllipsize(r.group?TextUtils.TruncateAt.MIDDLE:TextUtils.TruncateAt.END);}
            TextView when=ui.text(headline,time,13,MUTED,430);
            if(!stacked){when.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));ui.pad(when,8,0,0,0);}
            ui.space(box,5);
            String info=num(r.count)+(r.count==1?" message":" messages");
            LinearLayout meta=ui.box(box,!stacked);
            TextView count=ui.text(meta,info,14,MUTED,440);
            count.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            if(r.group&&r.address.contains(",")){
                int peers=r.address.split(",").length;
                TextView people=ui.text(meta,num(peers),14,MUTED,490);
                people.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("people",MUTED,16),null,null,null);
                people.setCompoundDrawablePadding(px(5));ui.pad(people,stacked?0:14,stacked?4:0,0,0);
                info+=", "+num(peers)+(r.key.startsWith("ga/")?" numbers":" others");
            }
            line.setContentDescription((r.group?"Group, ":"")+name+", "+info+", "+time);
        }
        if(data.more)action(body,"More conversations",false,()->{listPage++;load();});
    }
    private void savedHits(LinearLayout section,int token,String phrase,int y){
        // Local text matching runs after the contact list paints. Typing a
        // new query cancels the old search on the next encrypted record.
        loader.execute(()->{
            try{
                List<BrowseSearch.Hit> hits=BrowseSearch.saved(threads,savedText,phrase,y,()->{
                    if(!live(token))throw new Match.Stop("Search changed.");
                });
                deliver(token,()->{
                    if(!savedText.enabled()||hits.isEmpty()||opened||!term.equals(phrase)||year!=y)return;
                    protectMessages(true);ui.section(section,"Saved texts");
                    for(int i=0;i<Math.min(3,hits.size());i++){
                        BrowseSearch.Hit hit=hits.get(i);Threads.Item r=hit.item;
                        LinearLayout line=ui.box(section,false);line.setBackground(ui.touch(Color.TRANSPARENT,8));
                        ui.pad(line,0,8,0,8);line.setFocusable(true);
                        String sender=r.title.isEmpty()?r.address:r.title;
                        ui.text(line,sender+"  ·  "+date(r.ms,"MMM d, yyyy"),14,NAVY,560);
                        TextView snippet=ui.text(line,hit.snippet,14,MUTED,420);
                        snippet.setMaxLines(2);snippet.setEllipsize(TextUtils.TruncateAt.END);
                        line.setOnClickListener(v->{
                            if(!live(token)||!savedText.enabled())return;
                            listPosition=scroll.getScrollY();opened=true;anchor=r.id;key="";page=0;load();
                        });
                    }
                    if(hits.size()>3)ui.row(section,"All saved matches","next",()->searchMessages(true));
                });
            }catch(Exception ignored){/* Keep contact search available if the optional cache is locked. */}
        });
    }
    private void page(int position){anchor="";page=position;load();}
    private void conversation(Threads.View v,String highlight){
        if(v.row==null||v.items.isEmpty()){
            label(body,"This message is unavailable.",16,NAVY,true);
            action(body,"All conversations",false,()->{opened=false;key=anchor="";year=listYear=page=listPage=0;load();});return;
        }
        view=v;key=v.row.key;page=v.page;
        String title=title(v.row);
        top.removeAllViews();
        LinearLayout head=ui.box(top,true);
        Button back=ui.iconButton(head,"Back","back",this::up);
        ((LinearLayout.LayoutParams)back.getLayoutParams()).setMarginStart(-px(10));
        LinearLayout who=ui.box(head,false);ui.weight(who);
        TextView person=ui.text(who,groupTitle(v.row),21,NAVY,620);person.setMaxLines(1);person.setEllipsize(TextUtils.TruncateAt.END);
        person.setAccessibilityHeading(true);person.setFocusable(true);
        person.setContentDescription(title+", conversation statistics");
        person.setOnClickListener(vv->explore("stats"));
        String suffix=v.row.group&&v.row.address.contains(",")?"  ·  "+v.row.address.split(",").length+(v.row.key.startsWith("ga/")?" numbers":" others"):
            v.row.address.isEmpty()||title.equals(v.row.address)?"":"  ·  "+v.row.address;
        TextView label=ui.text(who,num(v.total)+(v.total==1?" message":" messages")+suffix,13,MUTED,450);
        label.setMaxLines(1);label.setEllipsize(TextUtils.TruncateAt.END);
        Button dates=choose(v.years,head);dates.setTextSize(14);dates.setMinHeight(px(48));
        dates.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));ui.pad(dates,8,8,4,8);
        dates.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,ui.icon("down",TEAL,16),null);dates.setCompoundDrawablePadding(px(4));
        if(v.row.uncertain&&!v.row.group)label(body,"Older sender details may be incomplete.",14,MUTED,false);
        LinearLayout quick=ui.box(top,true);
        chip(quick,"Search","search",()->explore("search"));
        chip(quick,"Media","photo",()->explore("media"));
        chip(quick,"Date","calendar",this::chooseDay);
        chip(quick,"Stats","review",()->explore("stats"));
        ui.line(top);
        connectionHint=ui.box(body,false);
        earlier=ui.row(body,"Earlier messages","up",()->{if(!extending&&!windows.isEmpty())page(windows.lastKey()+1);});
        timeline=ui.box(body,false);
        renderPage(v,highlight,false);
        footer=ui.box(body,false);movement();
        LinearLayout selected=slots.get(highlight);
        stable.bind(slots.values(),selected==null?null:(View)selected.getParent(),false);
        readPage();
    }
    private void movement(){
        boolean more=(windows.lastKey()+1)*Threads.PAGE<view.total;
        earlier.setVisibility(more?View.VISIBLE:View.GONE);
        footer.removeAllViews();
        if(more||windows.firstKey()>0){
            LinearLayout shortcuts=ui.box(footer,!ui.largeText());
            if(more){Button b=ui.row(shortcuts,"Oldest","history",()->page(-1));if(!ui.largeText())ui.weight(b);}
            if(windows.firstKey()>0){Button b=ui.row(shortcuts,"Latest","clock",()->page(0));if(!ui.largeText())ui.weight(b);}
        }
        previewButton(view,footer);
    }
    private void chooseDay(){
        if(view==null)return;
        LocalDate start=Instant.ofEpochMilli(view.row.last).atZone(zone).toLocalDate();
        android.app.DatePickerDialog pick=new android.app.DatePickerDialog(this,(v,y,m,d)->{
            long time=LocalDate.of(y,m+1,d).atStartOfDay(zone).toInstant().toEpochMilli();
            int token=ticket;String target=key;
            loader.execute(()->{
                try{String id=threads.jump(target,time);deliver(token,()->{year=0;anchor=id;load();});}
                catch(Exception e){deliver(token,()->note("Try opening this conversation again."));}
            });
        },start.getYear(),start.getMonthValue()-1,start.getDayOfMonth());
        secure(pick);pick.show();
    }
    private void extend(boolean older){
        int next=older?windows.lastKey()+1:windows.firstKey()-1;
        if(next<0||next*Threads.PAGE>=view.total)return;
        extending=true;final int token=ticket,y=year;final String who=key;
        loader.execute(()->{
            try{
                if(!live(token))return;
                Threads.View v=threads.read(who,y,next,"");
                deliver(token,()->{
                    if(v.row==null||v.page!=next){extending=false;return;}
                    renderPage(v,"",older);
                    if(windows.size()>3){
                        int old=older?windows.firstKey():windows.lastKey();
                        timeline.removeView(windows.remove(old));
                        for(String id:segments.remove(old)){slots.remove(id);links.remove(id);loaded.remove(id);requested.remove(id);scanned.remove(id);pictures.remove(id);}
                    }
                    view=v;page=v.page;movement();
                    touched=false;
                    extending=false;
                    readPage();
                });
            }catch(Exception error){deliver(token,()->{extending=false;note("Couldn’t load the next messages.");});}
        });
    }
    private void renderPage(Threads.View v,String highlight,boolean prepend){
        LinearLayout holder=ui.box(null,false);timeline.addView(holder,prepend?0:timeline.getChildCount(),new LinearLayout.LayoutParams(-1,-2));
        windows.put(v.page,holder);List<String> ids=new ArrayList<>();segments.put(v.page,ids);
        String previous="";
        for(int i=v.items.size()-1;i>=0;i--){
            Threads.Item item=v.items.get(i);
            String date=date(item.ms,"EEE, MMM d, yyyy");
            if(!previous.equals(date)){ui.space(holder,16);ui.center(holder,date,14,MUTED,520);ui.space(holder,10);previous=date;}
            boolean sent=item.detail.startsWith("Sent");
            LinearLayout outer=ui.box(holder,false);ui.pad(outer,sent?28:0,2,sent?0:28,10);
            String who=sent?"You":item.detail.startsWith("Received")?(v.row.group&&!item.address.isEmpty()?(item.title.isEmpty()?item.address:item.title):"Received"):"Saved";
            String info=who+("SMS".equals(item.kind)?"":"   ·   "+History.caption(item))+"   ·   "+date(item.ms,"h:mm a");
            TextView meta=label(outer,info,13,MUTED,false);if(sent)meta.setGravity(Gravity.END);
            LinearLayout bubble=ui.box(outer,false);bubble.setBackground(bg(sent?PALE:CANVAS,16));ui.pad(bubble,14,12,14,9);
            if(item.older)label(outer,"Older message · group unknown",13,MUTED,false);
            ids.add(item.id);slots.put(item.id,bubble);links.put(item.id,item);
            if(autoText(item))label(bubble,"Loading text…",15,MUTED,false);
            else mediaRow(item,bubble);
            if(item.id.equals(highlight)){
                label(outer,"Selected message",13,TEAL,true);

            }
        }
    }
    private void mediaRow(Threads.Item item,LinearLayout bubble){
        bubble.removeAllViews();
        if((item.bits&History.PHOTO)!=0){
            ImageView image=new ImageView(this);
            pictures.put(item.id,image);
            image.setBackground(bg(ui.day(0xffe4e9f2,0xff262d3d),12));image.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER);image.setImageDrawable(ui.icon("photo",TEAL,30));
            image.setContentDescription("Open photo");image.setFocusable(true);
            image.setOnClickListener(v->originalPhoto(item));
            bubble.addView(image,new LinearLayout.LayoutParams(-1,px(158)));
        }
        if((item.bits&History.VIDEO)!=0)ui.row(bubble,"Play video","play",()->movie(email,item,null,false));
        ui.row(bubble,"Open message","message",()->one(item));
    }
    private void originalPhoto(Threads.Item item){
        if(!active||!same())return;
        media.loading();final int token=ticket;LetterReader client=session();
        PreviewCache cache=thumbnails(email);
        io.execute(()->{
            if(!live(token))return;
            try{
                Letter.File file=client.photo(item);
                Bitmap image=AttachmentViewer.decode(file);
                if(image==null)throw new IllegalStateException();
                Bitmap small=MediaThumb.reduce(image);
                deliver(token,()->{
                    if(cache.current())photoMemory.put(cache.generation()+"/"+item.id,small);
                    ImageView box=pictures.get(item.id);
                    if(box!=null){box.setScaleType(ImageView.ScaleType.CENTER_CROP);box.setImageBitmap(small);box.setTag(item.id);}
                    media.show(file,image);
                });
                if(live(token))cache.put(item.id,History.PHOTO,small);
            }catch(Exception e){
                deliver(token,()->{media.dismiss();note("Couldn’t load this photo. Try Open message.");});
            }
        });
    }
    Map<String,MediaInfo> identify(LetterReader client,List<String> ids)throws Exception{return client.identifyPhotos(ids);}
    private void preparePhotos(){
        final int token=ticket;
        final boolean automatic=PreviewCache.automatic(this);
        PreviewCache cache=thumbnails(email);
        final Map<String,Threads.Item> unknown=new LinkedHashMap<>();
        final Map<Threads.Item,ImageView> targets=new LinkedHashMap<>();
        for(Threads.Item row:links.values()){
            if(loaded.contains(row.id)||requested.contains(row.id)||!scanned.add(row.id))continue;
            ImageView image=pictures.get(row.id);
            if(image!=null&&image.getTag()==null){
                Bitmap hit=photoMemory.get(cache.generation()+"/"+row.id);
                if(hit==null||hit.isRecycled())targets.put(row,image);
                else{image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setImageBitmap(hit);image.setTag(row.id);}
            }
            else if(automatic&&row.bits==0&&("MMS".equals(row.kind)||"RCS".equals(row.kind)))unknown.put(row.id,row);
        }
        if(unknown.isEmpty()&&targets.isEmpty())return;
        if(pictureReader==null)pictureReader=new LetterReader(this,email);
        final LetterReader client=pictureReader;
        photos.execute(()->{
            PhotoBatch budget=new PhotoBatch();
            for(int pass=0;pass<(automatic?2:1);pass++){
                if(pass==1)client.hint(targets.keySet());
                for(Iterator<Map.Entry<Threads.Item,ImageView>> it=targets.entrySet().iterator();it.hasNext();){
                    if(!live(token))return;
                    Map.Entry<Threads.Item,ImageView> pair=it.next();
                    Threads.Item item=pair.getKey();ImageView image=pair.getValue();
                    try{
                        if(pass==1&&!PreviewCache.automatic(this))return;
                        Bitmap frame=pass==0?cache.get(item.id,History.PHOTO):photo(client,item,budget);
                        if(frame==null||!live(token))continue;
                        it.remove();
                        deliver(token,()->{
                            if(pictures.get(item.id)!=image||!cache.current())return;
                            photoMemory.put(cache.generation()+"/"+item.id,frame);
                            image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setImageBitmap(frame);image.setTag(item.id);
                        });
                        if(pass>0)cache.put(item.id,History.PHOTO,frame);
                    }catch(Exception unavailable){ /* Tap to open the original. */ }
                }
                if(pass==0&&!unknown.isEmpty()&&live(token)){
                    List<String> ids=new ArrayList<>(unknown.keySet());
                    for(int start=0;start<ids.size()&&live(token);start+=HistoryMail.BATCH){
                        try{
                            Map<String,MediaInfo> info=identify(client,ids.subList(start,Math.min(start+HistoryMail.BATCH,ids.size())));
                            if(!live(token))return;
                            threads.save(info);
                            deliver(token,()->{
                                for(Map.Entry<String,MediaInfo> e:info.entrySet()){
                                    String id=e.getKey();Threads.Item row=unknown.get(id);
                                    if(row==null||links.get(id)!=row||requested.contains(id)||loaded.contains(id))continue;
                                    row.bits=e.getValue().bits;scanned.remove(id);
                                    if(!autoText(row))mediaRow(row,slots.get(id));
                                }
                                readPage();
                            });
                        }catch(Exception unavailable){ /* Keep the Open message action for unclassified MMS. */ }
                    }
                }
            }
        });
    }
    private static boolean autoText(Threads.Item item){return "SMS".equals(item.kind)||item.bits==History.TEXT;}
    private LinearLayout panel;
    private boolean checking;
    private CancellationSignal signal;
    private long published,stamp;
    private Button previewButton(Threads.View v,LinearLayout parent){
        return ui.row(parent,"Preview restore","history",()->{
            if(!same()||!active)return;
            AlertDialog.Builder prompt=new AlertDialog.Builder(this).setTitle("Preview restore")
                .setMessage("Compare Gmail messages and files with this phone. Nothing will be restored or changed.\n\n"+
                    (year==0?"All years":period(year))+"  ·  "+num(v.total)+(v.total==1?" message":" messages")+
                    (v.total>v.items.size()?"\nThis page uses less data.":""))
                .setNegativeButton("Cancel",null);
            if(v.total>v.items.size()){
                prompt.setPositiveButton("This page",(d,i)->preview(false));
                prompt.setNeutralButton("All "+num(v.total),(d,i)->preview(true));
            }else prompt.setPositiveButton("Check messages",(d,i)->preview(false));
            dialog=prompt.create();secure(dialog);dialog.show();
        });
    }
    private void leavePreview(){
        cancel();checking=false;top.setVisibility(View.VISIBLE);
        if(panel!=null){root.removeView(panel);panel=null;}
        body.setVisibility(View.VISIBLE);scroll.scrollTo(0,0);if(active&&same())readPage();
    }
    private void pausedPreview(){
        checking=false;panel.removeAllViews();
        label(panel,"Preview stopped",21,NAVY,true);
        label(panel,"Keep the chat open during the check.",15,MUTED,false);
        action(panel,"Back to conversation",false,this::leavePreview);
    }
    private boolean snapshot(long gen,long date){
        return gen==db.number("active")&&date==db.number("date");
    }
    private void preview(boolean all){
        if(!same()||!active||view==null||panel!=null)return;
        cancel();media.dismiss();
        final int token=ticket,y=year;final Threads.View selected=view;
        final String thread=selected.row.key;final long gen=published,date=stamp;
        final int total=all?selected.total:selected.items.size();
        final CancellationSignal stop=new CancellationSignal();signal=stop;
        final LetterReader session=session();
        checking=true;top.setVisibility(View.GONE);body.setVisibility(View.GONE);panel=ui.box(root,false);scroll.scrollTo(0,0);
        ui.text(panel,"Checking messages",22,NAVY,610);
        TextView count=label(panel,"Opening Gmail…",16,MUTED,false);
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(total);panel.addView(progress,new LinearLayout.LayoutParams(-1,px(20)));
        action(panel,"Stop preview",false,this::leavePreview);
        // All catalog reads use the local serial worker. An open preview is
        // cancellable, owns its own read-only Gmail connection and checks
        // publication before each page and at completion.
        loader.execute(()->{
            RecoveryCheck.Report report=new RecoveryCheck.Report(total);
            String unfinished="";
            try{
                int failures=0;
                pages:for(int p=0;report.checked<total;p++){
                    if(!live(token)||stop.isCanceled())return;
                    if(!snapshot(gen,date))throw new IllegalStateException();
                    Threads.View block=all?threads.read(thread,y,p,""):selected;
                    if(block.items.isEmpty()||block.total!=selected.total||!snapshot(gen,date))
                        throw new IllegalStateException();
                    for(Threads.Item row:block.items){
                        if(!live(token)||stop.isCanceled())return;
                        Letter m=null;
                        try{m=fetch(session,row.id);failures=0;}
                        catch(Exception unavailable){failures++;}
                        if(!live(token)||stop.isCanceled())return;
                        RecoveryCheck.Presence present=RecoveryCheck.Presence.UNKNOWN;
                        if(m!=null&&row.ms>0&&corresponds(row,m))present=phone(row,m,stop);
                        RecoveryCheck.Result result=RecoveryCheck.decide(row,m,present);
                        report.add(result,m,period(row.year)+"  ·  "+date(row.ms,"MMM d, h:mm a"));
                        int done=report.checked;
                        deliver(token,()->{
                            progress.setProgress(done);String label=num(done)+" of "+num(total)+" checked";count.setText(label);
                        });
                        if(failures>=3&&report.checked<total){unfinished="Gmail stopped returning messages. Try the remaining pages later.";break pages;}
                    }
                    if(!all||!block.more)break;
                }
                if(!snapshot(gen,date)||report.checked<total&&unfinished.isEmpty())throw new IllegalStateException();
            }catch(RuntimeException e){
                deliver(token,()->{checking=false;panel.removeAllViews();
                    label(panel,"Your backups changed. Reopen this conversation.",16,NAVY,true);
                    action(panel,"Reopen conversation",false,()->{leavePreview();load();});});
                return;
            }finally{session.close();}
            String note=unfinished;
            deliver(token,()->{checking=false;reader=null;signal=null;showReport(report,note);});
        });
    }
    RecoveryCheck.Presence phone(Threads.Item row,Letter m,CancellationSignal stop){
        return RecoveryCheck.probe(this,row,m,stop);
    }
    private String reason(String s){
        return s.replace("Readable, no original checksum","Older backup, content unverified")
            .replace("MMS participants or order incomplete","Missing MMS details")
            .replace("Message differs from the index","Backup details changed")
            .replace("Original format uncertain","Unknown format");
    }
    private void showReport(RecoveryCheck.Report r,String note){
        panel.removeAllViews();
        label(panel,"Restore preview",25,NAVY,true);
        label(panel,title(view.row)+"   ·   "+period(year),16,MUTED,false);
        ui.space(panel,12);
        LinearLayout card=ui.box(panel,false);card.setBackground(bg(ui.day(0xff102847,0xff152c49),18));ui.pad(card,17,17,17,18);
        label(card,num(r.checked)+" of "+num(r.total)+" checked",20,Color.WHITE,true);
        int ok=r.n(RecoveryCheck.Result.CANDIDATE),skip=r.n(RecoveryCheck.Result.PRESENT),held=r.review();
        if(r.checked>0){
            LinearLayout bar=ui.box(card,true);bar.setWeightSum(r.checked);
            int[] sizes={ok,skip,held},colors={0xff64e6c5,0xff93b6ff,0xffffca80};
            for(int i=0;i<3;i++)if(sizes[i]>0){
                View section=new View(this);section.setBackgroundColor(colors[i]);
                bar.addView(section,new LinearLayout.LayoutParams(0,px(7),sizes[i]));
            }
            ui.space(card,18);
            metric(card,ok,"Likely recoverable",colors[0]);metric(card,skip,"Already on phone",colors[1]);
            metric(card,held,"Needs review",colors[2]);
        }
        ui.space(panel,14);
        label(panel,"Nothing was restored or changed.",15,NAVY,true);
        if(!note.isEmpty())label(panel,note,15,MUTED,false);
        if(r.parts>0)label(panel,num(r.filesOk)+" of "+num(r.parts)+" files passed the content check  ·  "+
            android.text.format.Formatter.formatShortFileSize(this,r.bytes),15,MUTED,false);
        if(held>0){
            Button toggle=ui.row(panel,"Why some need review","help",()->{});
            LinearLayout details=ui.box(panel,false);details.setVisibility(View.GONE);
            toggle.setTextColor(TEAL);
            toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("help",TEAL,21),null,ui.icon("down",TEAL,18),null);
            toggle.setOnClickListener(v->{
                boolean open=details.getVisibility()!=View.VISIBLE;
                details.setVisibility(open?View.VISIBLE:View.GONE);
                String text=open?"Hide details":"Why some need review";
                toggle.setText(text);
                toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("help",TEAL,21),null,ui.icon(open?"up":"down",TEAL,18),null);
            });
            for(RecoveryCheck.Result result:RecoveryCheck.Result.values()){
                if(result==RecoveryCheck.Result.CANDIDATE||result==RecoveryCheck.Result.PRESENT||r.n(result)==0)continue;
                ui.line(details);ui.space(details,10);metric(details,r.n(result),reason(result.label),NAVY);
            }
            if(!r.examples.isEmpty()){
                ui.section(details,"Examples");
                for(String example:r.examples){
                    ui.line(details);ui.space(details,10);label(details,reason(example),14,MUTED,false);
                }
            }
        }
        label(panel,"This check can only see messages Android shares.",14,MUTED,false);
        action(panel,"Back to conversation",false,this::leavePreview);
        scroll.scrollTo(0,0);
    }
    private void metric(LinearLayout parent,int number,String caption,int color){
        LinearLayout row=ui.box(parent,true);
        TextView title=label(row,caption,15,color,false);ui.weight(title);
        TextView count=label(row,num(number),17,color,true);count.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        ui.pad(count,10,0,0,6);
    }

    private LetterReader session(){
        if(reader==null)reader=new LetterReader(this,email);
        return reader;
    }
    Letter fetch(LetterReader connection,String id)throws Exception{return connection.read(id);}
    static boolean corresponds(Threads.Item row,Letter m){
        ArchiveHeader h=m.header;
        return m.id.equals(row.id)&&h.ms==row.ms&&h.kind.equals(row.kind)&&
            h.key.equals(row.key)&&h.address.equals(row.address)&&
            (!row.detail.startsWith("Sent")||m.directionKnown&&m.sent)&&
            (!row.detail.startsWith("Received")||m.directionKnown&&!m.sent);
    }
    private void readPage(){
        if(connectionHint!=null&&offline!=ticket)connectionHint.removeAllViews();
        Map<Threads.Item,LinearLayout> page=new LinkedHashMap<>();
        for(Threads.Item item:links.values()){
            if(!autoText(item)||loaded.contains(item.id)||!requested.add(item.id))continue;
            String found=textMemory.get(item.id);
            if(found!=null){draw(item,found,"","");continue;}
            LinearLayout slot=slots.get(item.id);
            ((View)slot.getParent()).setVisibility(View.VISIBLE);
            slot.removeAllViews();label(slot,"Loading…",15,MUTED,false);
            page.put(item,slot);
        }
        if(!page.isEmpty())readRows(page);
        preparePhotos();
    }
    private void one(Threads.Item item){
        if(!active||!same()||slots.get(item.id)==null)return;
        requested.add(item.id);pictures.remove(item.id);
        LinearLayout section=slots.get(item.id);
        section.removeAllViews();label(section,"Loading…",15,MUTED,false);
        readRows(Collections.singletonMap(item,section));
    }
    private void readRows(Map<Threads.Item,LinearLayout> page){
        int token=ticket;LetterReader connection=session();
        io.execute(()->{
            List<Threads.Item> missing=new ArrayList<>();
            for(Map.Entry<Threads.Item,LinearLayout> row:page.entrySet()){
                if(!live(token))return;
                Threads.Item item=row.getKey();
                String local=autoText(item)?savedText.get(item.id):null;
                if(local==null)missing.add(item);
                else deliver(token,()->{if(slots.get(item.id)==row.getValue())drawText(item,local);});
            }
            connection.messages(missing);
            for(Threads.Item item:missing){
                if(!live(token))return;
                readRemote(item,page.get(item),token,connection);
            }
        });
    }
    private void readRemote(Threads.Item item,LinearLayout section,int token,LetterReader connection){
            try{
                if(offline==token&&autoText(item))throw new LetterReader.ConnectionIssue();
                Letter result=fetch(connection,item.id);
                if(!corresponds(item,result))throw new Match.Stop("This backup changed. Check again.");
                if(!live(token))return;
                try{
                    if(!item.kind.equals("SMS"))threads.save(Collections.singletonMap(item.id,MediaInfo.from(result)));
                    if(result.complete&&result.files.isEmpty()&&result.subject.isEmpty())savedText.put(item.id,result.text);
                }catch(Exception ignored){ /* The viewer works even when the optional cache is unavailable. */ }
                // Keep text only. Attachments live with the open viewer, never the list or a file cache.
                String text=result.text,issue=result.issue,subject=result.subject;
                boolean files=!result.files.isEmpty();
                if(files){
                    String[] captions=media.names(result);
                    deliver(token,()->{
                        if(slots.get(item.id)!=section)return;
                        draw(item,text,subject,issue);
                        LinearLayout bubble=slots.get(item.id);
                        for(int i=0;i<captions.length;i++){
                            final int n=i;ui.row(bubble,captions[i],"sources",()->attachment(item,n));
                        }
                        media.hold(result);
                    });
                }else deliver(token,()->{
                    if(slots.get(item.id)!=section)return;
                    if(autoText(item)&&result.complete&&issue.isEmpty()&&subject.isEmpty())drawText(item,text);
                    else draw(item,text,subject,issue);
                });
            }catch(Exception error){
                if(!live(token))return;
                if(error instanceof LetterReader.ConnectionIssue&&autoText(item)){
                    // One retry control for the page rather than a stack of failed requests.
                    offline=token;
                    deliver(token,()->{
                        for(Threads.Item row:links.values())if(autoText(row)&&!loaded.contains(row.id)){
                            LinearLayout slot=slots.get(row.id);slot.removeAllViews();label(slot,"Text unavailable",15,MUTED,false);
                        }
                        if(connectionHint==null)return;
                        connectionHint.removeAllViews();
                        label(connectionHint,"Can’t load some texts right now.",15,MUTED,false);
                        action(connectionHint,"Retry loading texts",false,()->{cancel();readPage();});
                    });
                    return;
                }
                String why=error instanceof Match.Stop?error.getMessage():"Couldn’t open this message.";
                deliver(token,()->{
                    if(slots.get(item.id)!=section)return;
                    section.removeAllViews();label(section,why,14,MUTED,false);
                    action(section,"Try again",false,()->one(item));
                });
            }
    }
    private void drawText(Threads.Item item,String text){
        if(!text.isEmpty()&&text.length()<=8192)textMemory.put(item.id,text);
        draw(item,text,"","");
    }
    private void draw(Threads.Item item,String text,String subject,String issue){
        LinearLayout slot=slots.get(item.id);((View)slot.getParent()).setVisibility(View.VISIBLE);slot.removeAllViews();loaded.add(item.id);
        if(!subject.isEmpty())label(slot,subject,15,NAVY,true);
        if(!text.isEmpty()){
            TextView message=label(slot,text,17,NAVY,false);
            if(text.length()>1800){
                message.setMaxLines(18);message.setEllipsize(TextUtils.TruncateAt.END);
                action(slot,"Show full text",false,()->{message.setMaxLines(Integer.MAX_VALUE);message.setEllipsize(null);});
            }
        }
        if(!issue.isEmpty())label(slot,issue,14,MUTED,false);
    }
    private void attachment(Threads.Item item,int n){
        if(!active||!same())return;
        int token=ticket;LetterReader source=session();
        media.loading();
        io.execute(()->{
            if(!live(token))return;
            try{
                Letter l=media.get(item.id);
                if(l!=null&&!corresponds(item,l))throw new IllegalStateException();
                Letter.File f=l==null?source.attachment(item,n):l.files.get(n);
                android.graphics.Bitmap image=AttachmentViewer.decode(f);
                deliver(token,()->media.show(f,image,MediaInfo.kind(f.type)==History.VIDEO?()->movie(email,item,f.bytes,false):null));
            }catch(Exception e){deliver(token,()->{media.dismiss();note("Couldn’t open this attachment.");});}
        });
    }
    @Override public void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==EXPLORE&&same()){
            if(result==RESULT_OK){view=null;page=0;anchor="";if(active)load();}
            return;
        }
        if(media!=null&&same())media.save(request,result,data);
    }
}
