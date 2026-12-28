// SMS Backup+ Private 2. Apache 2.0.
package sms.backup.plus.service;
import sms.backup.plus.R;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.*;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static sms.backup.plus.service.RcsInspector.*;

/** Owner-initiated, local checks. This screen has no mail client and no ADB execution path. */
public final class RcsActivity extends Activity {
    private ArchiveUi ui;
    private int NAVY,MUTED,GREEN,PALE,WHITE,CANVAS;
    private final ExecutorService jobs=Executors.newSingleThreadExecutor();
    private SharedPreferences data;
    private ScrollView scroll;
    private LinearLayout page,results,details,baseline;
    private Button detailsToggle;
    private TextView access,restricted,info,progress,comparison,baseText,range,sms,mms,markers,media,answer;
    private Button scan,cancel,guide,dayButton,check,clear,copy,settings;
    private ProgressBar bar;
    private EditText phrase;
    private LocalDate day=LocalDate.now();
    private CancellationSignal active;
    private boolean afterPermission;
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable fill(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private LinearLayout card(LinearLayout parent,int bg){
        LinearLayout box=ui.box(parent,false);ui.line(box);ui.space(box,16);ui.pad(box,0,0,0,17);return box;
    }
    private TextView label(LinearLayout box,String s,int size,int color,boolean bold){
        TextView t=ui.text(box,s,size,color,bold?570:420);ui.pad(t,0,0,0,6);return t;
    }
    private void tag(LinearLayout box,String s){label(box,s,15,MUTED,true);}
    private Button button(LinearLayout box,String s,int bg,int fg,Runnable r){
        return ui.button(box,s,bg==GREEN,r);
    }
    private void visible(View v,boolean on){v.setVisibility(on?View.VISIBLE:View.GONE);}
    @Override public void onCreate(Bundle state){
        ui=new ArchiveUi(this);if(ui.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);
        NAVY=ui.ink;MUTED=ui.soft;GREEN=ui.blue;PALE=ui.tint;WHITE=ui.paper;CANVAS=ui.surface;
        data=getSharedPreferences("visibility_only",MODE_PRIVATE);
        if(state!=null)day=LocalDate.ofEpochDay(state.getLong("day",day.toEpochDay()));
        ui.systemBars();scroll=new ScrollView(this);scroll.setBackgroundColor(ui.paper);scroll.setFillViewport(true);ui.insets(scroll);
        page=ui.box(null,false);ui.pad(page,22,8,22,20);page.setFocusableInTouchMode(true);scroll.addView(page);setContentView(scroll);
        page.setBackgroundColor(WHITE);
        ui.subhead(page,"RCS diagnostics",this::finish);
        LinearLayout top=ui.box(page,false);ui.pad(top,0,6,0,16);
        label(top,"Checks stay on this phone. Scheduled backups run separately.",14,MUTED,false);
        access=label(top,"",16,NAVY,true);restricted=label(top,"",16,NAVY,true);
        info=label(top,"",14,MUTED,false);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setIndeterminate(true);
        bar.setIndeterminateTintList(ColorStateList.valueOf(GREEN));top.addView(bar,new LinearLayout.LayoutParams(-1,dp(8)));
        progress=label(top,"",14,NAVY,false);progress.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        scan=button(top,"Scan phone",GREEN,WHITE,()->request(false));
        cancel=button(top,"Cancel check",PALE,GREEN,()->{
            if(active!=null){active.cancel();progress.setText(R.string.cancel_check);}
        });
        settings=ui.row(top,"App permissions","gear",()->startActivity(new Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
        guide=ui.row(top,"Set up with Termux","help",this::termux);
        results=card(page,WHITE);
        tag(results,"Visible messages");
        range=label(results,"",14,MUTED,false);
        sms=label(results,"",16,NAVY,true);mms=label(results,"",16,NAVY,true);
        detailsToggle=ui.row(results,"Scan details","report",()->expand(details.getVisibility()!=View.VISIBLE));
        details=ui.box(results,false);expand(false);
        markers=label(details,"",15,MUTED,false);
        ui.section(details,"Media sample");media=label(details,"",15,NAVY,false);
        label(details,"This checks the first byte of each file only.",14,MUTED,false);
        baseline=ui.box(details,false);
        ui.section(baseline,"Change since first scan");
        comparison=label(baseline,"",16,NAVY,true);
        baseText=label(baseline,"",14,MUTED,false);
        copy=ui.row(details,"Copy scan results","report",()->copyText(data.getString("report","")));
        clear=ui.row(details,"Clear comparison","exclude",this::reset);
        LinearLayout search=card(page,WHITE);
        label(search,"Find a message",20,NAVY,true);
        label(search,"Choose a date and enter a few words from an RCS chat.",15,MUTED,false);
        dayButton=button(search,DAY.format(day),PALE,GREEN,this::choose);
        phrase=new EditText(this);phrase.setSingleLine(true);phrase.setSaveEnabled(false);
        phrase.setHint("Words from the message");phrase.setContentDescription("Known message phrase");
        phrase.setTextColor(NAVY);phrase.setHintTextColor(MUTED);phrase.setTextSize(16);
        phrase.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        phrase.setTypeface(Typeface.DEFAULT);phrase.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        phrase.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        phrase.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        phrase.setBackground(fill(CANVAS,10));phrase.setPadding(dp(12),dp(12),dp(12),dp(12));
        LinearLayout.LayoutParams input=new LinearLayout.LayoutParams(-1,-2);input.topMargin=dp(10);search.addView(phrase,input);
        phrase.setOnFocusChangeListener((v,on)->{if(on)getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);});
        phrase.setOnEditorActionListener((v,id,event)->{if(id==EditorInfo.IME_ACTION_SEARCH){request(true);return true;}return false;});
        check=button(search,"Find on this phone",GREEN,WHITE,()->request(true));
        answer=label(search,"",15,NAVY,true);answer.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label(search,"\nThe search clears after each check. Finding a message doesn’t confirm RCS.",14,MUTED,false);

        page.requestFocus();
        render();
    }
    @Override protected void onSaveInstanceState(Bundle state){state.putLong("day",day.toEpochDay());super.onSaveInstanceState(state);}
    @Override public void onResume(){super.onResume();render();}
    @Override protected void onDestroy(){
        if(active!=null)active.cancel();jobs.shutdownNow();super.onDestroy();
    }
    private void expand(boolean open){
        visible(details,open);
        detailsToggle.setCompoundDrawablesRelativeWithIntrinsicBounds(ui.icon("report",MUTED,22),null,ui.icon(open?"up":"down",MUTED,18),null);
        detailsToggle.setContentDescription(open?"Scan details, expanded":"Scan details, collapsed");
    }
    private void render(){
        boolean reading=active!=null,granted=hasSms(this),has=data.contains("report");
        Access mode=permission(this);
        access.setText(getString(R.string.sms_access_state, getString(granted?R.string.access_yes:R.string.access_no)));
        restricted.setText(getString(R.string.restricted_access_state, mode.label));
        boolean changed=has&&!mode.name().equals(data.getString("mode",""));
        info.setText(!granted?"Allow SMS to count messages Android can show.":
            changed?"Access changed. Scan again to compare.":
            "Android may hide some chats or list RCS as MMS.");
        scan.setText(!granted?"Allow SMS and scan":has?"Scan again":"Scan phone");
        visible(settings,!granted&&data.getBoolean("requested",false));visible(scan,!reading);
        visible(cancel,reading);visible(bar,reading);visible(progress,reading||progress.length()!=0);
        guide.setText(mode==Access.ALLOWED?"Manage restricted access":"Set up with Termux");
        visible(guide,!reading&&mode!=Access.UNSUPPORTED&&mode!=Access.UNKNOWN&&(granted||mode==Access.ALLOWED));
        for(View v:new View[]{check,phrase,dayButton,clear,copy}){
            v.setEnabled(!reading);v.setAlpha(reading?.56f:1f);
        }
        Baseline b=Baseline.load(data);
        visible(baseline,b!=null);
        if(b!=null){
            comparison.setText(data.getString("delta","Starting counts saved"));
            baseText.setText(getString(R.string.check_baseline, b.summary()));
        }
        visible(clear,b!=null||has);visible(results,has);
        if(has){
            range.setText(getString(R.string.check_range, data.getString("range",""),changed||!granted?getString(R.string.previous_access):""));
            sms.setText(data.getString("sms",""));mms.setText(data.getString("mms",""));
            markers.setText(data.getString("markers",""));
            media.setText(data.getString("media",""));
        }
    }
    private void choose(){
        DatePickerDialog d=new DatePickerDialog(this,(v,y,m,n)->{
            day=LocalDate.of(y,m+1,n);dayButton.setText(DAY.format(day));answer.setText("");
        },day.getYear(),day.getMonthValue()-1,day.getDayOfMonth());
        d.getDatePicker().setMaxDate(System.currentTimeMillis());d.getDatePicker().setMinDate(Match.FIRST);d.show();
    }
    private void request(boolean find){
        if(active!=null)return;
        if(find&&phrase.getText().toString().trim().isEmpty()){phrase.setError("Enter a phrase first");return;}
        if(!hasSms(this)){
            afterPermission=find;data.edit().putBoolean("requested",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.READ_SMS},31);return;
        }
        runLocal(find);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants){
        super.onRequestPermissionsResult(code,names,grants);
        if(code==31&&hasSms(this)&&(!afterPermission||phrase.length()!=0))request(afterPermission);
        else render();
    }
    private void runLocal(boolean find){
        final CancellationSignal work=new CancellationSignal();active=work;
        final String term=find?phrase.getText().toString().trim():"";
        final LocalDate date=day;
        final ZoneId zone=ZoneId.systemDefault();
        final Baseline b=Baseline.load(data);
        final Access before=permission(this);
        // Exclude the partial current second. MMS timestamps have second precision.
        final long now=(System.currentTimeMillis()/1000L)*1000L-1L;
        if(find){phrase.setText("");answer.setText("");}
        else answer.setText("");
        progress.setText(R.string.checking_now);
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(),0);
        page.requestFocus();scroll.scrollTo(0,0);render();
        jobs.execute(()->{
            try{
                RcsInspector reader=new RcsInspector(getApplicationContext(),work,
                    s->runOnUiThread(()->{if(active==work&&!work.isCanceled()&&!isDestroyed())progress.setText(s);}));
                if(find){
                    String result=reader.find(date,zone,term).summary();
                    runOnUiThread(()->finishRun(work,()->{
                        answer.setText(getString(R.string.diagnostic_answer, DAY.format(date),result));
                        scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
                    }));
                }else{
                    Report report=reader.inspect(now,b,before);
                    runOnUiThread(()->finishRun(work,()->record(report,b)));
                }
            }catch(Exception e){
                runOnUiThread(()->finishRun(work,()->progress.setText(R.string.check_interrupted)));
            }
        });
    }
    private void finishRun(CancellationSignal work,Runnable update){
        if(isDestroyed()||isFinishing()||active!=work)return;
        active=null;
        progress.setText("");
        if(work.isCanceled())progress.setText(R.string.check_cancelled);
        else if(!hasSms(this))progress.setText(R.string.sms_permission_changed);
        else update.run();
        render();
    }
    private void record(Report r,Baseline b){
        if(r.access!=permission(this)){progress.setText(R.string.check_access_changed);return;}
        String delta="Comparison unavailable";
        if(b==null&&r.complete()){
            Baseline.save(data,r);
            delta="Starting counts saved";
        }else if(b!=null)delta=b.delta(r);
        String smsLabel="SMS   ·   "+(r.sms.ok()?number(r.sms.total()):"Unavailable")+"\n"+r.sms.summary();
        String mmsLabel="\nMMS including possible RCS   ·   "+(r.mms.ok()?number(r.mms.total()):"Unavailable")+"\n"+r.mms.summary();
        data.edit().putString("range","Scanned "+format(r.at,WHEN)+"\nRestricted access  ·  "+r.access.label)
            .putString("mode",r.access.name()).putString("sms",smsLabel).putString("mms",mmsLabel)
            .putString("markers",r.labels()).putString("media",r.media.summary()).putString("delta",delta)
            .putString("report","Android "+Build.VERSION.RELEASE+"\n"+r.text()+"\n\n"+delta+(b==null?"":"\nBaseline  ·  "+b.summary())).apply();
        progress.setText(r.complete()?"Scan complete":"Only some messages were visible. See scan details.");
    }
    private void reset(){
        new AlertDialog.Builder(this).setTitle("Clear scan results?")
            .setMessage("The next scan starts a new comparison. Your backups stay intact.")
            .setPositiveButton("Clear",(d,i)->{data.edit().clear().apply();progress.setText("");answer.setText("");render();})
            .setNegativeButton("Cancel",null).show();
    }
    private void copyText(String s){
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("SMS Archive",s));
        if(Build.VERSION.SDK_INT<33)Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();
    }
    private void command(LinearLayout box,String text,String title){
        TextView code=label(box,text,13,NAVY,false);
        code.setTypeface(Typeface.MONOSPACE);code.setTextIsSelectable(true);
        if(title!=null)button(box,title,PALE,GREEN,()->copyText(text));
    }
    void termux(){termux(0);}
    private void termux(int step){
        ScrollView view=new ScrollView(this);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setBackgroundColor(WHITE);
        box.setPadding(dp(22),dp(16),dp(22),dp(18));view.addView(box);
        String op="adb shell appops ";
        String target=getPackageName()+" READ_RESTRICTED_MESSAGES";
        String verify=op+"get "+target;
        String[] titles={"Set up Termux","Pair this phone","Connect to your phone","Allow restricted messages","Finish setup","Remove access"};
        AlertDialog.Builder prompt=new AlertDialog.Builder(this).setTitle(titles[step]).setView(view)
                .setNegativeButton("Close",null);
        if(step<5)label(box,"Step "+(step+1)+" of 5",14,MUTED,true);
        switch(step){
            case 0:
                label(box,"Optional on Android 17. This can expose sensitive texts to the app and, if backed up, to anyone with access to your Gmail.",15,NAVY,true);
                label(box,"Scan first. On trusted Wi-Fi, turn on Wireless debugging in Developer options. Open Termux and Settings side by side.",15,MUTED,false);
                command(box,"pkg install android-tools","Copy install command");
                prompt.setNeutralButton("Remove access",(d,i)->termux(5));
                break;
            case 1:
                label(box,"In Wireless debugging, tap Pair device with pairing code. Replace PAIR_PORT with the port in that window. Enter the code only when Termux asks.",15,NAVY,false);
                command(box,"adb pair 127.0.0.1:PAIR_PORT",null);break;
            case 2:
                label(box,"Return to Wireless debugging. Use the port next to IP address & port for CONNECT_PORT. If needed, replace 127.0.0.1 with the Wi-Fi IP shown there.",15,NAVY,false);
                command(box,"adb connect 127.0.0.1:CONNECT_PORT\nadb devices",null);
                label(box,"Continue only if this phone is the only connected device.",15,NAVY,true);break;
            case 3:
                label(box,"With SMS permission enabled, run this in Termux for SMS Archive. Look for allow. An unknown operation means your phone may not support it.",15,NAVY,false);
                command(box,op+"set "+target+" allow && "+verify,"Copy allow and verify");break;
            case 4:
                command(box,"adb disconnect","Copy disconnect command");
                label(box,"Forget the Termux pairing and turn off Wireless debugging. Access stays enabled until you remove it. Scan again to compare.",15,NAVY,false);break;
            default:
                label(box,"Reconnect to your own phone. Run this to restore the default setting, then disconnect and turn off Wireless debugging.",15,NAVY,false);
                command(box,op+"set "+target+" default && "+verify,"Copy revoke and verify");
        }
        if(step>0)prompt.setNeutralButton("Back",(d,i)->termux(step==5?0:step-1));
        if(step<4)prompt.setPositiveButton("Next",(d,i)->termux(step+1));
        prompt.show();
    }
}
