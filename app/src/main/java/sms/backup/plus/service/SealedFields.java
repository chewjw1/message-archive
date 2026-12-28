// SMS Backup+ Private 3.15. Apache-2.0.
package sms.backup.plus.service;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.security.keystore.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Device-bound data key. No dependency on the Gmail login or filter revision.
 * Encrypt distinct local names, addresses and search strings before SQLite sees them.
 * Reusing an already sealed field saves space and preserves equality within a cache.
 * Never reuse a nonce for a new encryption. Never fall back to plaintext on failure. */
final class SealedFields {
    interface Source{SecretKey localKey();}
    private static final String MASTER="archive-metadata-315", PREFIX="~SB315~";
    private static final String TRANSFORM="AES/GCM/NoPadding";
    private final Context app;
    private final String context;
    private final Map<String,String> encoded=cache(),decoded=cache();
    private static Map<String,String> cache(){
        return new LinkedHashMap<String,String>(256,.75f,true){
            protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>4096;}
        };
    }
    private SecretKey key;
    SealedFields(Context c,String account,String db){
        app=c.getApplicationContext();context=MASTER+"/"+Match.sha(account)+"/"+db+"/";
    }
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static byte[] seal(SecretKey key,String purpose,byte[] text)throws Exception{
        Cipher c=Cipher.getInstance(TRANSFORM);
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(bytes(purpose));
        byte[] iv=c.getIV(),value=c.doFinal(text);
        if(iv.length!=12)throw new GeneralSecurityException();
        byte[] all=Arrays.copyOf(iv,iv.length+value.length);
        System.arraycopy(value,0,all,iv.length,value.length);return all;
    }
    private static byte[] open(SecretKey key,String purpose,byte[] data)throws Exception{
        if(data.length<28)throw new GeneralSecurityException();
        Cipher c=Cipher.getInstance(TRANSFORM);
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,data,0,12));c.updateAAD(bytes(purpose));
        return c.doFinal(data,12,data.length-12);
    }
    private static synchronized SecretKey unlock(Context app)throws Exception{
        if(app instanceof Source)return ((Source)app).localKey();
        SharedPreferences p=app.getSharedPreferences(MASTER,Context.MODE_PRIVATE);
        String saved=p.getString("wrapped",null);
        KeyStore store=Vault.store();
        SecretKey wrapping=(SecretKey)store.getKey(MASTER,null);
        if(saved==null&&wrapping==null){
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(MASTER,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                 .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                 .setKeySize(256).build());
            wrapping=generator.generateKey();
        }
        if(wrapping==null)throw new GeneralSecurityException();
        byte[] clear;
        if(saved==null){
            clear=new byte[32];new SecureRandom().nextBytes(clear);
            byte[] box=seal(wrapping,MASTER,clear);
            if(!Arrays.equals(clear,open(wrapping,MASTER,box))||!p.edit().putString("wrapped",Vault.encode(box)).commit())
                throw new GeneralSecurityException();
        }else clear=open(wrapping,MASTER,Vault.decode(saved));
        try{if(clear.length!=32)throw new GeneralSecurityException();return new SecretKeySpec(clear,"AES");}
        finally{Arrays.fill(clear,(byte)0);}
    }
    private SecretKey key()throws Exception{if(key==null)key=unlock(app);return key;}
    static boolean protectedValue(String s){return s!=null&&s.startsWith(PREFIX);}
    synchronized String put(String type,String text){
        if(text==null||text.isEmpty())return text;
        String k=type+'\0'+text;
        String old=encoded.get(k);if(old!=null)return old;
        try{
            String result=PREFIX+Vault.encode(seal(key(),context+type,bytes(text)));
            if(text.length()<2048)encoded.put(k,result);
            return result;
        }catch(Exception e){throw new IllegalStateException("Local privacy key unavailable.");}
    }
    synchronized String get(String type,String value){
        if(!protectedValue(value))return value;
        String k=type+'\0'+value;
        String old=decoded.get(k);if(old!=null)return old;
        try{
            String plain=new String(open(key(),context+type,Vault.decode(value.substring(PREFIX.length()))),StandardCharsets.UTF_8);
            if(plain.length()<2048)decoded.put(k,plain);
            return plain;
        }catch(Exception e){throw new IllegalStateException("Local metadata could not be opened.");}
    }
    // Values are taken only from local columns. Never interpolate the user's query.
    String matching(SQLiteDatabase db,String table,String col,String term){
        StringBuilder matches=new StringBuilder("(NULL");
        try(Cursor rows=db.rawQuery("SELECT DISTINCT "+col+" FROM "+table,null)){
            while(rows.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new IllegalStateException();
                String token=rows.getString(0);
                if(token!=null&&get(col,token).contains(term))matches.append(',').append(DatabaseUtils.sqlEscapeString(token));
            }
        }
        return matches.append(')').toString();
    }
    static void migrate(SQLiteDatabase d,Runnable job){
        if(DatabaseUtils.longForQuery(d,"SELECT count(*) FROM sqlite_master WHERE name='protected315' AND type='table'",null)>0)return;
        DatabaseUtils.longForQuery(d,"PRAGMA secure_delete=ON",null);
        d.beginTransaction();
        try{
            if(DatabaseUtils.longForQuery(d,"SELECT count(*) FROM sqlite_master WHERE name='protected315' AND type='table'",null)==0){
                job.run();
                d.execSQL("CREATE TABLE protected315(v INTEGER PRIMARY KEY)");
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        if(d.isWriteAheadLoggingEnabled())try(Cursor x=d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null)){x.moveToFirst();}
        catch(SQLiteException busy){/* Normal checkpointing will catch up. */}
    }
    void convert(SQLiteDatabase d,String table,String id,String... columns){
        StringBuilder update=new StringBuilder();
        for(String col:columns){if(update.length()>0)update.append(',');update.append(col).append("=?");}
        String last=id.equals("rowid")?"0":"";
        try(SQLiteStatement sql=d.compileStatement("UPDATE "+table+" SET "+update+" WHERE "+id+"=?")){
            while(true){
                List<String[]> page=new ArrayList<>();
                try(Cursor rows=d.rawQuery("SELECT "+id+","+String.join(",",columns)+" FROM "+table+
                        " WHERE "+id+">? ORDER BY "+id+" LIMIT 512",new String[]{last})){
                    while(rows.moveToNext()){
                        String[] row=new String[columns.length+1];
                        for(int j=0;j<row.length;j++)row[j]=rows.getString(j);
                        page.add(row);
                    }
                }
                if(page.isEmpty())return;
                for(String[] row:page){
                    last=row[0];boolean changed=false;
                    for(int j=0;j<columns.length;j++){
                        String value=row[j+1];
                        if(value==null)sql.bindNull(j+1);
                        else{
                            String box=put(columns[j],value);
                            sql.bindString(j+1,box);changed|=!box.equals(value);
                            if(!value.equals(get(columns[j],box)))throw new IllegalStateException("Privacy migration failed.");
                        }
                    }
                    if(changed){
                        sql.bindString(row.length,last);
                        if(sql.executeUpdateDelete()!=1)throw new IllegalStateException("Privacy migration interrupted.");
                    }
                }
                if(page.size()<512)return;
            }
        }
    }
}
