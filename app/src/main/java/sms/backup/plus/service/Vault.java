// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import android.content.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Vault {
    private static final String ALIAS="sms-backup-plus.imap.private";
    private static final String PROVIDER="AndroidKeyStore";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("private_archive",Context.MODE_PRIVATE);}
    static String encode(byte[] v){return Base64.encodeToString(v,Base64.NO_WRAP);}
    static byte[] decode(String v){return Base64.decode(v,Base64.NO_WRAP);}
    static KeyStore store()throws Exception{
        KeyStore ks=KeyStore.getInstance(PROVIDER);
        ks.load(null);
        return ks;
    }
    static void save(Context c,String account,String password)throws Exception{
        if(!Privacy315.canDisconnect(c)||!prefs(c).getString("account",account).equals(account))
            throw new Match.Stop("Finish the backup and disconnect before changing accounts.");
        SecretKey key=(SecretKey)store().getKey(ALIAS,null);
        if(key==null){
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,PROVIDER);
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key=g.generateKey();
        }
        Cipher enc=Cipher.getInstance("AES/GCM/NoPadding");
        enc.init(Cipher.ENCRYPT_MODE,key);
        enc.updateAAD(account.getBytes(StandardCharsets.UTF_8));
        String sealed=encode(enc.doFinal(password.getBytes(StandardCharsets.UTF_8)));
        if(!prefs(c).edit().putString("account",account).putString("sealed",sealed)
            .putString("nonce",encode(enc.getIV())).remove("approved").remove("ready").remove("summary")
            .putLong("auto",0).commit())throw new Match.Stop("Could not save sign-in.");
    }
    static String open(Context c,String account)throws Exception{
        SharedPreferences s=prefs(c);
        Cipher dec=Cipher.getInstance("AES/GCM/NoPadding");
        dec.init(Cipher.DECRYPT_MODE,store().getKey(ALIAS,null),new GCMParameterSpec(128,decode(s.getString("nonce",""))));
        dec.updateAAD(account.getBytes(StandardCharsets.UTF_8));
        return new String(dec.doFinal(decode(s.getString("sealed",""))),StandardCharsets.UTF_8);
    }
    static void forget(Context c)throws Exception{
        synchronized(Backfill.class){
            if(!Privacy315.canDisconnect(c)||!prefs(c).edit().clear().commit())
                throw new Match.Stop("Could not disconnect. Check your backup and storage.");
        }
        GroupWorker.cancel(c);WarmWorker.cancel(c);
        store().deleteEntry(ALIAS);
    }
}
