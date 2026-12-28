// Private 3.1. A user-selected file through the Android document picker.
package sms.backup.plus.service;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class IndexActivity extends LocalScreen {
    private TextView info,prompt;
    private Button export,restore;
    private EditText pass,again;
    private String account;
    private boolean working;
    private static final int SAVE=81,LOAD=82;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        banner("Backup index","Move your Gmail scan progress to another phone or installation.");
        account=Vault.prefs(this).getString("account","");
        LinearLayout main=card(WHITE);
        if(account.isEmpty()){
            label(main,"Connect the same Gmail account first. Restore before your first scan.",16,NAVY,true);return;
        }
        label(main,account,16,NAVY,true);
        info=label(main,"Checking progress…",15,TEAL,false);
        ui.row(main,"What’s in the file?","help",()->new android.app.AlertDialog.Builder(this)
            .setTitle("Backup index")
            .setMessage("Includes scan progress, duplicate checks, pending backup records and saved names.\n\nMessages, Gmail passwords, settings, coverage data and backup approvals stay out of this file.")
            .setPositiveButton("Done",null).show());
        LinearLayout auth=card(WHITE);
        label(auth,"File password",18,NAVY,true);
        prompt=label(auth,"Use at least 12 characters.",14,MUTED,false);
        pass=password(auth,"File password");again=password(auth,"Repeat password");
        export=action(auth,"Save encrypted file",true,()->pick(SAVE));
        restore=action(auth,"Restore from file",false,()->pick(LOAD));

        export.setEnabled(false);restore.setEnabled(false);root.requestFocus();
        report("");
    }
    private EditText password(LinearLayout b,String title){
        EditText t=new EditText(this);
        t.setHint(title);t.setContentDescription(title);t.setSaveEnabled(false);
        t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);t.setTextColor(NAVY);t.setHintTextColor(MUTED);
        t.setSingleLine();t.setTextSize(16);t.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        t.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        t.setMinHeight(px(52));b.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private void report(String state){
        loader.execute(()->{
            try(Index idx=new Index(this,account)){
                long count=idx.total("seen"),folders=idx.total("checkpoint");
                boolean empty=folders==0&&count==0&&idx.total("legacy")==0&&idx.total("display_name")==0&&idx.total("plan")==0;
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    String status=empty?"No saved progress":String.format(Locale.US,"%,d backup timestamps   ·   %,d folders",count,folders);
                    info.setText(getString(sms.backup.plus.R.string.index_status, state, status));
                    prompt.setText(folders>0?"Choose a separate password with at least 12 characters. Store it apart from the file. You’ll need it to restore.":
                        empty?"Use your own file for this account before scanning. Enter the password you used to save it.":
                        "Finish the scan first. Your saved progress cannot be overwritten.");
                    pass.setVisibility(folders>0||empty?View.VISIBLE:View.GONE);
                    export.setVisibility(folders>0?View.VISIBLE:View.GONE);
                    restore.setVisibility(empty?View.VISIBLE:View.GONE);
                    export.setEnabled(folders>0);restore.setEnabled(empty);again.setVisibility(folders>0?View.VISIBLE:View.GONE);
                });
            }catch(Exception ex){runOnUiThread(()->info.setText(sms.backup.plus.R.string.index_unreadable));}
        });
    }
    private char[] chars(EditText field){
        char[] raw=new char[field.length()];field.getText().getChars(0,raw.length,raw,0);return raw;
    }
    private void pick(int code){
        if(working||Engine.running.get()||Backfill.exists(Vault.prefs(this))){note("Wait for other backups to finish.");return;}
        if(pass.length()<12){pass.setError("Enter at least 12 characters.");return;}
        if(code==SAVE){
            char[] one=chars(pass),two=chars(again);
            boolean same=Arrays.equals(one,two);Arrays.fill(one,'\0');Arrays.fill(two,'\0');
            if(!same){again.setError("Passwords must match.");return;}
        }
        Intent picker=new Intent(code==SAVE?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(code==SAVE?"application/octet-stream":"*/*");
        if(code==SAVE)picker.putExtra(Intent.EXTRA_TITLE,"SMS-Archive-"+java.time.LocalDate.now()+".sai");
        try{startActivityForResult(picker,code);}catch(ActivityNotFoundException e){note("No system file picker is available.");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if((code!=SAVE&&code!=LOAD)||result!=RESULT_OK||data==null||data.getData()==null||account.isEmpty())return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())||pass.length()<12){note("Enter the file password and try again.");return;}
        if(Backfill.exists(Vault.prefs(this))||!account.equals(Vault.prefs(this).getString("account",""))||!Engine.running.compareAndSet(false,true)){
            note("Wait for the current job to finish.");return;
        }
        working=true;Engine.stop=false;
        char[] pw=chars(pass);pass.setText("");again.setText("");
        export.setEnabled(false);restore.setEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        info.setText(sms.backup.plus.R.string.index_keep_open);Engine.status="Working on the local index…";
        loader.execute(()->{
            String status;
            try(Index idx=new Index(this,account)){
                long[] nextUpdate={0};
                IndexCopy.Progress progress=n->{
                    if(Thread.currentThread().isInterrupted()||Engine.stop)throw new InterruptedIOException();
                    long now=android.os.SystemClock.elapsedRealtime();
                    if(now<nextUpdate[0])return;
                    nextUpdate[0]=now+350;
                    runOnUiThread(()->{if(working&&!isDestroyed())
                        info.setText(String.format(Locale.US,"%,d index records processed…",n));});
                };
                if(code==SAVE){
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();IndexCopy.save(idx,account,pw,out,progress);
                    }
                    status="Encrypted file saved. Keep your password. ";
                }else{
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        if(in==null)throw new IOException();IndexCopy.restore(idx,account,pw,in,progress);
                    }
                    Vault.prefs(this).edit().remove("missingCheckpoint").remove("approved").remove("ready")
                        .remove("summary").remove("proposed").putString("last","Progress restored. Check for new items.").commit();
                    status="Progress restored. Check for new items before backup. ";
                }
            }catch(Exception e){
                status=code==SAVE?"Export failed. Discard the incomplete file. ":"Restore failed. Check the account, file and password. ";
            }finally{Arrays.fill(pw,'\0');Engine.running.set(false);}
            final String done=status;
            runOnUiThread(()->{
                if(isDestroyed())return;
                working=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);report(done);
            });
        });
    }
}
