// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.security.keystore.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static sms.backup.plus.service.Catalog.args;

/** Optional recent, viewed text only. No plaintext, tokens or queries persisted.
 * Android Keystore alias and authenticated data are distinct from the Gmail login. */
final class SavedText {
    private final History h;
    private final String prefix;
    private SecretKey key;
    private static String alias(String account){return "viewed.313."+Match.sha(account);}
    static boolean enabled(SharedPreferences prefs,String account){
        return !account.isEmpty()&&prefs.getBoolean(alias(account),false);
    }
    SavedText(History index){h=index;prefix=alias(h.c.email);}
    SavedText(History index,SecretKey test){this(index);key=test;}
    boolean enabled(){return Vault.prefs(h.c.ctx).getBoolean(prefix,false);}
    private SecretKey key(boolean create)throws Exception{
        if(key!=null)return key;
        synchronized(SavedText.class){
            KeyStore ks=Vault.store();
            key=(SecretKey)ks.getKey(prefix,null);
            if(key==null&&create){
                KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
                g.init(new KeyGenParameterSpec.Builder(prefix,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build());key=g.generateKey();
            }
        }
        if(key==null)throw new GeneralSecurityException();return key;
    }
    void enable()throws Exception{
        key(true);
        if(!Vault.prefs(h.c.ctx).edit().putBoolean(prefix,true).commit())throw new GeneralSecurityException();
    }
    void erase(){
        synchronized(SavedText.class){
            Vault.prefs(h.c.ctx).edit().remove(prefix).commit();
            h.db.delete("offline",null,null);
            key=null;
            try{Vault.store().deleteEntry(prefix);}catch(Exception ignored){}
        }
    }
    private byte[] aad(String id){return (prefix+"/"+id).getBytes(StandardCharsets.UTF_8);}
    void put(String id,String value)throws Exception{
        if(!enabled()||value.isEmpty()||value.length()>8192)return;
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(aad(id));
        byte[] nonce=cipher.getIV(),data=cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        if(nonce.length!=12)throw new GeneralSecurityException();
        byte[] storage=Arrays.copyOf(nonce,data.length+12);System.arraycopy(data,0,storage,12,data.length);
        synchronized(SavedText.class){
            if(!enabled())return;
            h.check();
            h.db.execSQL("INSERT OR REPLACE INTO offline VALUES(?,?,?)",new Object[]{id,storage,System.currentTimeMillis()});
            h.db.execSQL("DELETE FROM offline WHERE rowid IN (SELECT rowid FROM offline ORDER BY whenRead DESC,rowid DESC LIMIT -1 OFFSET 2000)");
        }
    }
    String get(String id){
        if(!enabled())return null;
        try(Cursor r=h.db.rawQuery("SELECT encoded FROM offline WHERE id=?",args(id))){
            if(r.moveToFirst())return decode(id,r.getBlob(0));
        }catch(Exception ignored){}
        return null;
    }
    private String decode(String id,byte[] storage)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,storage,0,12));cipher.updateAAD(aad(id));
        return new String(cipher.doFinal(storage,12,storage.length-12),StandardCharsets.UTF_8);
    }
    List<String> find(String term,String who,int year,Mailbox.Guard guard)throws Exception{
        return find(term,who,year,guard,Integer.MAX_VALUE);
    }
    List<String> find(String term,String who,int year,Mailbox.Guard guard,int limit)throws Exception{
        List<String> list=new ArrayList<>();
        String q=term.trim().toLowerCase(Locale.ROOT);
        if(q.isEmpty()||!enabled())return list;
        try(Cursor r=h.db.rawQuery("SELECT a.id,o.encoded FROM offline o CROSS JOIN routes a ON o.id=a.id WHERE (?='' OR a.who=?) AND (CAST(? AS INTEGER)=0 OR a.y=?) ORDER BY a.ms DESC",args(who,h.code(who),year,year))){
            while(list.size()<limit&&r.moveToNext()){
                guard.check();if(!enabled())break;
                String id=r.getString(0);
                try{if(decode(id,r.getBlob(1)).toLowerCase(Locale.ROOT).contains(q))list.add(id);}
                catch(javax.crypto.AEADBadTagException invalid){ /* Skip a damaged entry. */ }
            }
        }
        return list;
    }
}
